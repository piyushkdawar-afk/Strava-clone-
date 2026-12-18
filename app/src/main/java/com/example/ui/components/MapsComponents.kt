package com.example.ui.components

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.PointF
import android.graphics.RectF
import android.view.MotionEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.data.model.RoutePoint
import com.example.ui.theme.BlazeOrange
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.FillLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point
import org.maplibre.geojson.Polygon
import kotlin.math.cos
import kotlin.math.sin

private const val OPENFREEMAP_DARK_STYLE_URL = "https://tiles.openfreemap.org/styles/dark"

private val FALLBACK_OSM_RASTER_STYLE_JSON = """
{
  "version": 8,
  "name": "PaceLine OSM Fallback",
  "sources": {
    "osm-tiles": {
      "type": "raster",
      "tiles": ["https://tile.openstreetmap.org/{z}/{x}/{y}.png"],
      "tileSize": 256,
      "attribution": "© OpenStreetMap contributors"
    }
  },
  "layers": [
    {
      "id": "background",
      "type": "background",
      "paint": { "background-color": "#0E1014" }
    },
    {
      "id": "osm-raster-layer",
      "type": "raster",
      "source": "osm-tiles",
      "minzoom": 0,
      "maxzoom": 19,
      "paint": {
        "raster-brightness-max": 0.72,
        "raster-contrast": 0.2,
        "raster-saturation": -0.35
      }
    }
  ]
}
""".trimIndent()

private fun Color.toCssHex(): String {
    val argb = toArgb()
    return String.format("#%06X", argb and 0xFFFFFF)
}

private fun ensureMapLibreInitialized(context: Context): Boolean =
    runCatching {
        MapLibre.getInstance(context.applicationContext)
        true
    }.getOrDefault(false)

private fun RoutePoint.toGeoPoint(): Point = Point.fromLngLat(lng, lat)

private fun RoutePoint.toLatLng(): LatLng = LatLng(lat, lng)

private fun buildAccuracyPolygon(
    centerLat: Double,
    centerLng: Double,
    radiusMeters: Double,
    segments: Int = 36
): Polygon {
    val safeRadius = radiusMeters.coerceIn(4.0, 120.0)
    val latRadiusDeg = safeRadius / 111_320.0
    val cosLat = cos(Math.toRadians(centerLat)).coerceAtLeast(0.01)
    val lngRadiusDeg = safeRadius / (111_320.0 * cosLat)

    val ring = ArrayList<Point>(segments + 1)
    for (i in 0..segments) {
        val theta = 2.0 * Math.PI * (i.toDouble() / segments.toDouble())
        val lat = centerLat + latRadiusDeg * sin(theta)
        val lng = centerLng + lngRadiusDeg * cos(theta)
        ring.add(Point.fromLngLat(lng, lat))
    }
    return Polygon.fromLngLats(listOf(ring))
}

private fun fitBoundsSafely(
    map: MapLibreMap,
    points: List<RoutePoint>,
    paddingPx: Int = 72,
    animate: Boolean = false
) {
    if (points.isEmpty()) return
    if (points.size == 1) {
        val target = points.first().toLatLng()
        val update = CameraUpdateFactory.newLatLngZoom(target, 15.0)
        if (animate) map.easeCamera(update, 400) else map.moveCamera(update)
        return
    }
    var minLat = Double.POSITIVE_INFINITY
    var maxLat = Double.NEGATIVE_INFINITY
    var minLng = Double.POSITIVE_INFINITY
    var maxLng = Double.NEGATIVE_INFINITY
    points.forEach { p ->
        if (p.lat < minLat) minLat = p.lat
        if (p.lat > maxLat) maxLat = p.lat
        if (p.lng < minLng) minLng = p.lng
        if (p.lng > maxLng) maxLng = p.lng
    }
    // MapLibre LatLngBounds requires strictly distinct north/south or east/west coordinates
    if (maxLat - minLat < 0.00015 && maxLng - minLng < 0.00015) {
        val update = CameraUpdateFactory.newLatLngZoom(LatLng(minLat, minLng), 15.5)
        if (animate) map.easeCamera(update, 400) else map.moveCamera(update)
        return
    }
    runCatching {
        val bounds = LatLngBounds.Builder()
            .include(LatLng(minLat, minLng))
            .include(LatLng(maxLat, maxLng))
            .build()
        val update = CameraUpdateFactory.newLatLngBounds(bounds, paddingPx)
        if (animate) map.easeCamera(update, 450) else map.moveCamera(update)
    }
}

private data class NativeMapHandle(
    val mapView: MapView?,
    val map: MapLibreMap?,
    val style: Style?,
    val isNativeAvailable: Boolean
)

@SuppressLint("ClickableViewAccessibility")
@Composable
private fun rememberNativeMapLibreView(
    interactive: Boolean,
    initialLat: Double,
    initialLng: Double,
    initialZoom: Double,
    onUserGesture: () -> Unit = {},
    onStyleReady: (Style) -> Unit = {}
): NativeMapHandle {
    val context = LocalContext.current
    val isInPreview = LocalInspectionMode.current
    val isNativeAvailable = remember(context, isInPreview) {
        !isInPreview && ensureMapLibreInitialized(context)
    }

    if (!isNativeAvailable) {
        return NativeMapHandle(
            mapView = null,
            map = null,
            style = null,
            isNativeAvailable = false
        )
    }

    val latestOnGesture by rememberUpdatedState(onUserGesture)
    val latestOnStyleReady by rememberUpdatedState(onStyleReady)
    var mapInstance by remember { mutableStateOf<MapLibreMap?>(null) }
    var activeStyle by remember { mutableStateOf<Style?>(null) }

    val mapView = remember {
        val options = MapLibreMapOptions.createFromAttributes(context)
            .textureMode(true)
            .compassEnabled(interactive)
            .rotateGesturesEnabled(interactive)
            .scrollGesturesEnabled(interactive)
            .tiltGesturesEnabled(false)
            .zoomGesturesEnabled(interactive)
            .doubleTapGesturesEnabled(interactive)
            .logoEnabled(false)
            .attributionEnabled(interactive)
            .camera(
                CameraPosition.Builder()
                    .target(LatLng(initialLat, initialLng))
                    .zoom(initialZoom)
                    .build()
            )

        MapView(context, options).apply {
            onCreate(null)
            var fallbackApplied = false

            addOnDidFailLoadingMapListener {
                val map = mapInstance ?: return@addOnDidFailLoadingMapListener
                if (!fallbackApplied) {
                    fallbackApplied = true
                    map.setStyle(Style.Builder().fromJson(FALLBACK_OSM_RASTER_STYLE_JSON)) { fallbackStyle ->
                        latestOnStyleReady(fallbackStyle)
                        activeStyle = fallbackStyle
                    }
                }
            }

            getMapAsync { map ->
                mapInstance = map
                map.uiSettings.apply {
                    isCompassEnabled = interactive
                    isRotateGesturesEnabled = interactive
                    isScrollGesturesEnabled = interactive
                    isZoomGesturesEnabled = interactive
                    isDoubleTapGesturesEnabled = interactive
                    isTiltGesturesEnabled = false
                    isLogoEnabled = false
                    isAttributionEnabled = interactive
                }
                if (interactive) {
                    map.addOnCameraMoveStartedListener { reason ->
                        if (reason == MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE) {
                            latestOnGesture()
                        }
                    }
                }
                map.setStyle(Style.Builder().fromUri(OPENFREEMAP_DARK_STYLE_URL)) { loadedStyle ->
                    latestOnStyleReady(loadedStyle)
                    activeStyle = loadedStyle
                }
            }

            if (!interactive) {
                setOnTouchListener { _, _ -> false }
                isClickable = false
                isFocusable = false
            } else {
                setOnTouchListener { v, event ->
                    when (event.actionMasked) {
                        MotionEvent.ACTION_DOWN,
                        MotionEvent.ACTION_MOVE,
                        MotionEvent.ACTION_POINTER_DOWN ->
                            v.parent?.requestDisallowInterceptTouchEvent(true)
                        MotionEvent.ACTION_UP,
                        MotionEvent.ACTION_CANCEL ->
                            v.parent?.requestDisallowInterceptTouchEvent(false)
                    }
                    false
                }
            }
        }
    }

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, mapView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> mapView.onStart()
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                Lifecycle.Event.ON_STOP -> mapView.onStop()
                Lifecycle.Event.ON_DESTROY -> {
                    activeStyle = null
                    mapInstance = null
                }
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            mapView.onStart()
        }
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            mapView.onResume()
        }

        onDispose {
            lifecycle.removeObserver(observer)
            activeStyle = null
            mapInstance = null
            runCatching {
                mapView.onPause()
                mapView.onStop()
                mapView.onDestroy()
            }
        }
    }

    return NativeMapHandle(
        mapView = mapView,
        map = mapInstance,
        style = activeStyle,
        isNativeAvailable = true
    )
}

// ============================================================================
// 1. ActivityRouteMap (Feed workout cards & ActivityDetailScreen)
// ============================================================================

private const val ACT_ROUTE_SOURCE = "paceline-activity-route-src"
private const val ACT_MARKERS_SOURCE = "paceline-activity-markers-src"
private const val ACT_GLOW_LAYER = "paceline-activity-glow-layer"
private const val ACT_LINE_LAYER = "paceline-activity-line-layer"
private const val ACT_MARKER_LAYER = "paceline-activity-marker-layer"

private fun ensureActivityRouteLayers(style: Style, colorHex: String) {
    if (style.getSource(ACT_ROUTE_SOURCE) == null) {
        style.addSource(GeoJsonSource(ACT_ROUTE_SOURCE, FeatureCollection.fromFeatures(emptyArray())))
    }
    if (style.getSource(ACT_MARKERS_SOURCE) == null) {
        style.addSource(GeoJsonSource(ACT_MARKERS_SOURCE, FeatureCollection.fromFeatures(emptyArray())))
    }
    if (style.getLayer(ACT_GLOW_LAYER) == null) {
        style.addLayer(
            LineLayer(ACT_GLOW_LAYER, ACT_ROUTE_SOURCE).withProperties(
                PropertyFactory.lineColor(colorHex),
                PropertyFactory.lineWidth(9f),
                PropertyFactory.lineOpacity(0.28f),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)
            )
        )
    }
    if (style.getLayer(ACT_LINE_LAYER) == null) {
        style.addLayer(
            LineLayer(ACT_LINE_LAYER, ACT_ROUTE_SOURCE).withProperties(
                PropertyFactory.lineColor(colorHex),
                PropertyFactory.lineWidth(4.5f),
                PropertyFactory.lineOpacity(0.96f),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)
            )
        )
    }
    if (style.getLayer(ACT_MARKER_LAYER) == null) {
        style.addLayer(
            CircleLayer(ACT_MARKER_LAYER, ACT_MARKERS_SOURCE).withProperties(
                PropertyFactory.circleRadius(6.5f),
                PropertyFactory.circleColor(Expression.get("color")),
                PropertyFactory.circleStrokeColor("#FFFFFF"),
                PropertyFactory.circleStrokeWidth(2f)
            )
        )
    }
}

@Composable
fun ActivityRouteMap(
    points: List<RoutePoint>,
    routeColor: Color = BlazeOrange,
    interactive: Boolean = false,
    modifier: Modifier = Modifier
) {
    val first = points.firstOrNull()
    val colorHex = remember(routeColor) { routeColor.toCssHex() }

    val handle = rememberNativeMapLibreView(
        interactive = interactive,
        initialLat = first?.lat ?: 28.6139,
        initialLng = first?.lng ?: 77.2090,
        initialZoom = 14.0,
        onStyleReady = { style -> ensureActivityRouteLayers(style, colorHex) }
    )

    LaunchedEffect(handle.style, handle.map, points, colorHex) {
        val style = handle.style ?: return@LaunchedEffect
        val map = handle.map ?: return@LaunchedEffect
        ensureActivityRouteLayers(style, colorHex)

        (style.getLayer(ACT_GLOW_LAYER) as? LineLayer)?.setProperties(
            PropertyFactory.lineColor(colorHex)
        )
        (style.getLayer(ACT_LINE_LAYER) as? LineLayer)?.setProperties(
            PropertyFactory.lineColor(colorHex)
        )

        val routeSource = style.getSourceAs<GeoJsonSource>(ACT_ROUTE_SOURCE)
        val markersSource = style.getSourceAs<GeoJsonSource>(ACT_MARKERS_SOURCE)

        if (points.size >= 2) {
            val line = LineString.fromLngLats(points.map { it.toGeoPoint() })
            routeSource?.setGeoJson(Feature.fromGeometry(line))

            val startFeature = Feature.fromGeometry(points.first().toGeoPoint()).apply {
                addStringProperty("color", "#00D2A8")
            }
            val endFeature = Feature.fromGeometry(points.last().toGeoPoint()).apply {
                addStringProperty("color", "#FC4C02")
            }
            markersSource?.setGeoJson(FeatureCollection.fromFeatures(arrayOf(startFeature, endFeature)))
            fitBoundsSafely(map, points, paddingPx = 64, animate = false)
        } else if (points.size == 1) {
            routeSource?.setGeoJson(FeatureCollection.fromFeatures(emptyArray()))
            val single = Feature.fromGeometry(points.first().toGeoPoint()).apply {
                addStringProperty("color", colorHex)
            }
            markersSource?.setGeoJson(FeatureCollection.fromFeature(single))
            fitBoundsSafely(map, points, animate = false)
        } else {
            routeSource?.setGeoJson(FeatureCollection.fromFeatures(emptyArray()))
            markersSource?.setGeoJson(FeatureCollection.fromFeatures(emptyArray()))
        }
    }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
    ) {
        val view = handle.mapView
        if (view != null) {
            AndroidView(
                factory = { view },
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

// ============================================================================
// 2. LiveTrackingMap (RecordScreen active & idle workout map)
// ============================================================================

private const val LIVE_ACC_SOURCE = "paceline-live-acc-src"
private const val LIVE_ROUTE_SOURCE = "paceline-live-route-src"
private const val LIVE_START_SOURCE = "paceline-live-start-src"
private const val LIVE_POS_SOURCE = "paceline-live-pos-src"

private const val LIVE_ACC_FILL_LAYER = "paceline-live-acc-fill"
private const val LIVE_ACC_LINE_LAYER = "paceline-live-acc-line"
private const val LIVE_ROUTE_GLOW_LAYER = "paceline-live-route-glow"
private const val LIVE_ROUTE_LINE_LAYER = "paceline-live-route-line"
private const val LIVE_START_LAYER = "paceline-live-start-layer"
private const val LIVE_POS_HALO_LAYER = "paceline-live-pos-halo"
private const val LIVE_POS_DOT_LAYER = "paceline-live-pos-dot"

private fun ensureLiveTrackingLayers(style: Style, colorHex: String) {
    if (style.getSource(LIVE_ACC_SOURCE) == null) {
        style.addSource(GeoJsonSource(LIVE_ACC_SOURCE, FeatureCollection.fromFeatures(emptyArray())))
    }
    if (style.getSource(LIVE_ROUTE_SOURCE) == null) {
        style.addSource(GeoJsonSource(LIVE_ROUTE_SOURCE, FeatureCollection.fromFeatures(emptyArray())))
    }
    if (style.getSource(LIVE_START_SOURCE) == null) {
        style.addSource(GeoJsonSource(LIVE_START_SOURCE, FeatureCollection.fromFeatures(emptyArray())))
    }
    if (style.getSource(LIVE_POS_SOURCE) == null) {
        style.addSource(GeoJsonSource(LIVE_POS_SOURCE, FeatureCollection.fromFeatures(emptyArray())))
    }

    if (style.getLayer(LIVE_ACC_FILL_LAYER) == null) {
        style.addLayer(
            FillLayer(LIVE_ACC_FILL_LAYER, LIVE_ACC_SOURCE).withProperties(
                PropertyFactory.fillColor(colorHex),
                PropertyFactory.fillOpacity(0.14f)
            )
        )
    }
    if (style.getLayer(LIVE_ACC_LINE_LAYER) == null) {
        style.addLayer(
            LineLayer(LIVE_ACC_LINE_LAYER, LIVE_ACC_SOURCE).withProperties(
                PropertyFactory.lineColor(colorHex),
                PropertyFactory.lineWidth(1.5f),
                PropertyFactory.lineOpacity(0.45f)
            )
        )
    }
    if (style.getLayer(LIVE_ROUTE_GLOW_LAYER) == null) {
        style.addLayer(
            LineLayer(LIVE_ROUTE_GLOW_LAYER, LIVE_ROUTE_SOURCE).withProperties(
                PropertyFactory.lineColor(colorHex),
                PropertyFactory.lineWidth(10f),
                PropertyFactory.lineOpacity(0.26f),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)
            )
        )
    }
    if (style.getLayer(LIVE_ROUTE_LINE_LAYER) == null) {
        style.addLayer(
            LineLayer(LIVE_ROUTE_LINE_LAYER, LIVE_ROUTE_SOURCE).withProperties(
                PropertyFactory.lineColor(colorHex),
                PropertyFactory.lineWidth(5f),
                PropertyFactory.lineOpacity(0.96f),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)
            )
        )
    }
    if (style.getLayer(LIVE_START_LAYER) == null) {
        style.addLayer(
            CircleLayer(LIVE_START_LAYER, LIVE_START_SOURCE).withProperties(
                PropertyFactory.circleRadius(6.5f),
                PropertyFactory.circleColor("#00D2A8"),
                PropertyFactory.circleStrokeColor("#FFFFFF"),
                PropertyFactory.circleStrokeWidth(2f)
            )
        )
    }
    if (style.getLayer(LIVE_POS_HALO_LAYER) == null) {
        style.addLayer(
            CircleLayer(LIVE_POS_HALO_LAYER, LIVE_POS_SOURCE).withProperties(
                PropertyFactory.circleRadius(13f),
                PropertyFactory.circleColor(colorHex),
                PropertyFactory.circleOpacity(0.28f)
            )
        )
    }
    if (style.getLayer(LIVE_POS_DOT_LAYER) == null) {
        style.addLayer(
            CircleLayer(LIVE_POS_DOT_LAYER, LIVE_POS_SOURCE).withProperties(
                PropertyFactory.circleRadius(7.5f),
                PropertyFactory.circleColor(colorHex),
                PropertyFactory.circleStrokeColor("#FFFFFF"),
                PropertyFactory.circleStrokeWidth(3f)
            )
        )
    }
}

@Suppress("UNUSED_PARAMETER")
@Composable
fun LiveTrackingMap(
    points: List<RoutePoint>,
    currentLatLng: Pair<Double, Double>?,
    accuracyMeters: Float = 12f,
    hasLocationPermission: Boolean,
    accentColor: Color = BlazeOrange,
    onWebGeolocationUpdate: (Double, Double, Float) -> Unit = { _, _, _ -> },
    modifier: Modifier = Modifier
) {
    val startLat = currentLatLng?.first ?: points.lastOrNull()?.lat ?: 28.6139
    val startLng = currentLatLng?.second ?: points.lastOrNull()?.lng ?: 77.2090
    val colorHex = remember(accentColor) { accentColor.toCssHex() }

    var lastUserGestureAtMs by remember { mutableStateOf(0L) }
    var hasCenteredOnce by remember { mutableStateOf(false) }

    val handle = rememberNativeMapLibreView(
        interactive = true,
        initialLat = startLat,
        initialLng = startLng,
        initialZoom = if (currentLatLng != null) 16.2 else 13.5,
        onUserGesture = { lastUserGestureAtMs = System.currentTimeMillis() },
        onStyleReady = { style -> ensureLiveTrackingLayers(style, colorHex) }
    )

    // Update accent colors only when sport accent changes
    LaunchedEffect(handle.style, colorHex) {
        val style = handle.style ?: return@LaunchedEffect
        ensureLiveTrackingLayers(style, colorHex)
        (style.getLayer(LIVE_ACC_FILL_LAYER) as? FillLayer)?.setProperties(
            PropertyFactory.fillColor(colorHex)
        )
        (style.getLayer(LIVE_ACC_LINE_LAYER) as? LineLayer)?.setProperties(
            PropertyFactory.lineColor(colorHex)
        )
        (style.getLayer(LIVE_ROUTE_GLOW_LAYER) as? LineLayer)?.setProperties(
            PropertyFactory.lineColor(colorHex)
        )
        (style.getLayer(LIVE_ROUTE_LINE_LAYER) as? LineLayer)?.setProperties(
            PropertyFactory.lineColor(colorHex)
        )
        (style.getLayer(LIVE_POS_HALO_LAYER) as? CircleLayer)?.setProperties(
            PropertyFactory.circleColor(colorHex)
        )
        (style.getLayer(LIVE_POS_DOT_LAYER) as? CircleLayer)?.setProperties(
            PropertyFactory.circleColor(colorHex)
        )
    }

    // Update recorded route polyline GeoJSON natively when points list changes
    LaunchedEffect(handle.style, points) {
        val style = handle.style ?: return@LaunchedEffect
        ensureLiveTrackingLayers(style, colorHex)
        val routeSource = style.getSourceAs<GeoJsonSource>(LIVE_ROUTE_SOURCE)
        val startSource = style.getSourceAs<GeoJsonSource>(LIVE_START_SOURCE)
        if (points.size >= 2) {
            val line = LineString.fromLngLats(points.map { it.toGeoPoint() })
            routeSource?.setGeoJson(Feature.fromGeometry(line))
            startSource?.setGeoJson(Feature.fromGeometry(points.first().toGeoPoint()))
        } else {
            routeSource?.setGeoJson(FeatureCollection.fromFeatures(emptyArray()))
            if (points.size == 1) {
                startSource?.setGeoJson(Feature.fromGeometry(points.first().toGeoPoint()))
            } else {
                startSource?.setGeoJson(FeatureCollection.fromFeatures(emptyArray()))
            }
        }
    }

    // Update live blue/orange GPS dot, accuracy ring, and smooth camera follow
    LaunchedEffect(handle.style, handle.map, currentLatLng, accuracyMeters) {
        val style = handle.style ?: return@LaunchedEffect
        val map = handle.map ?: return@LaunchedEffect
        ensureLiveTrackingLayers(style, colorHex)

        val posSource = style.getSourceAs<GeoJsonSource>(LIVE_POS_SOURCE)
        val accSource = style.getSourceAs<GeoJsonSource>(LIVE_ACC_SOURCE)

        val pos = currentLatLng
        if (pos != null && !(pos.first == 0.0 && pos.second == 0.0)) {
            posSource?.setGeoJson(Feature.fromGeometry(Point.fromLngLat(pos.second, pos.first)))
            val accPoly = buildAccuracyPolygon(pos.first, pos.second, accuracyMeters.toDouble())
            accSource?.setGeoJson(Feature.fromGeometry(accPoly))

            val userRecentlyPanned = (System.currentTimeMillis() - lastUserGestureAtMs) < 10_000L
            if (!hasCenteredOnce || !userRecentlyPanned) {
                val targetZoom = maxOf(map.cameraPosition.zoom, 16.0)
                val update = CameraUpdateFactory.newLatLngZoom(LatLng(pos.first, pos.second), targetZoom)
                if (!hasCenteredOnce) {
                    hasCenteredOnce = true
                    map.moveCamera(update)
                } else {
                    map.easeCamera(update, 450)
                }
            }
        } else {
            posSource?.setGeoJson(FeatureCollection.fromFeatures(emptyArray()))
            accSource?.setGeoJson(FeatureCollection.fromFeatures(emptyArray()))
        }
    }

    Box(modifier = modifier.background(MaterialTheme.colorScheme.surfaceVariant)) {
        val view = handle.mapView
        if (view != null) {
            AndroidView(
                factory = { view },
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

// ============================================================================
// 3. ExploreAndRouteMap (ExploreMapScreen route browser & custom route builder)
// ============================================================================

private const val EXP_UNSELECTED_SOURCE = "paceline-explore-unsel-src"
private const val EXP_SELECTED_SOURCE = "paceline-explore-sel-src"
private const val EXP_ENDPOINTS_SOURCE = "paceline-explore-endpoints-src"
private const val EXP_DRAFT_LINE_SOURCE = "paceline-explore-draft-line-src"
private const val EXP_DRAFT_PTS_SOURCE = "paceline-explore-draft-pts-src"

private const val EXP_UNSELECTED_LAYER = "paceline-explore-unsel-layer"
private const val EXP_SELECTED_GLOW_LAYER = "paceline-explore-sel-glow-layer"
private const val EXP_SELECTED_LAYER = "paceline-explore-sel-layer"
private const val EXP_ENDPOINTS_LAYER = "paceline-explore-endpoints-layer"
private const val EXP_DRAFT_LINE_LAYER = "paceline-explore-draft-line-layer"
private const val EXP_DRAFT_PTS_LAYER = "paceline-explore-draft-pts-layer"

private fun ensureExploreLayers(style: Style) {
    listOf(
        EXP_UNSELECTED_SOURCE,
        EXP_SELECTED_SOURCE,
        EXP_ENDPOINTS_SOURCE,
        EXP_DRAFT_LINE_SOURCE,
        EXP_DRAFT_PTS_SOURCE
    ).forEach { id ->
        if (style.getSource(id) == null) {
            style.addSource(GeoJsonSource(id, FeatureCollection.fromFeatures(emptyArray())))
        }
    }

    if (style.getLayer(EXP_UNSELECTED_LAYER) == null) {
        style.addLayer(
            LineLayer(EXP_UNSELECTED_LAYER, EXP_UNSELECTED_SOURCE).withProperties(
                PropertyFactory.lineColor("#00D2A8"),
                PropertyFactory.lineWidth(3.8f),
                PropertyFactory.lineOpacity(0.76f),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)
            )
        )
    }
    if (style.getLayer(EXP_SELECTED_GLOW_LAYER) == null) {
        style.addLayer(
            LineLayer(EXP_SELECTED_GLOW_LAYER, EXP_SELECTED_SOURCE).withProperties(
                PropertyFactory.lineColor("#FC4C02"),
                PropertyFactory.lineWidth(10f),
                PropertyFactory.lineOpacity(0.28f),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)
            )
        )
    }
    if (style.getLayer(EXP_SELECTED_LAYER) == null) {
        style.addLayer(
            LineLayer(EXP_SELECTED_LAYER, EXP_SELECTED_SOURCE).withProperties(
                PropertyFactory.lineColor("#FC4C02"),
                PropertyFactory.lineWidth(5.5f),
                PropertyFactory.lineOpacity(0.98f),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)
            )
        )
    }
    if (style.getLayer(EXP_ENDPOINTS_LAYER) == null) {
        style.addLayer(
            CircleLayer(EXP_ENDPOINTS_LAYER, EXP_ENDPOINTS_SOURCE).withProperties(
                PropertyFactory.circleRadius(6.5f),
                PropertyFactory.circleColor(Expression.get("color")),
                PropertyFactory.circleStrokeColor("#FFFFFF"),
                PropertyFactory.circleStrokeWidth(2f)
            )
        )
    }
    if (style.getLayer(EXP_DRAFT_LINE_LAYER) == null) {
        style.addLayer(
            LineLayer(EXP_DRAFT_LINE_LAYER, EXP_DRAFT_LINE_SOURCE).withProperties(
                PropertyFactory.lineColor("#FC4C02"),
                PropertyFactory.lineWidth(5f),
                PropertyFactory.lineOpacity(0.95f),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)
            )
        )
    }
    if (style.getLayer(EXP_DRAFT_PTS_LAYER) == null) {
        style.addLayer(
            CircleLayer(EXP_DRAFT_PTS_LAYER, EXP_DRAFT_PTS_SOURCE).withProperties(
                PropertyFactory.circleRadius(Expression.get("radius")),
                PropertyFactory.circleColor(Expression.get("color")),
                PropertyFactory.circleStrokeColor("#FFFFFF"),
                PropertyFactory.circleStrokeWidth(2f)
            )
        )
    }
}

@Suppress("UNUSED_PARAMETER")
@Composable
fun ExploreAndRouteMap(
    displayedPolylines: List<Pair<String, List<RoutePoint>>>,
    selectedPolylineId: String?,
    draftWaypoints: List<RoutePoint>,
    isDrawingMode: Boolean,
    hasLocationPermission: Boolean,
    focusCenter: Pair<Double, Double>?,
    onMapTap: (Pair<Double, Double>) -> Unit,
    onRouteSelected: (String) -> Unit,
    onWebGeolocationUpdate: (Double, Double, Float) -> Unit = { _, _, _ -> },
    modifier: Modifier = Modifier
) {
    val latestDrawingMode by rememberUpdatedState(isDrawingMode)
    val latestOnMapTap by rememberUpdatedState(onMapTap)
    val latestOnRouteSelected by rememberUpdatedState(onRouteSelected)

    val handle = rememberNativeMapLibreView(
        interactive = true,
        initialLat = focusCenter?.first ?: 28.6139,
        initialLng = focusCenter?.second ?: 77.2090,
        initialZoom = 13.0,
        onStyleReady = { style -> ensureExploreLayers(style) }
    )

    DisposableEffect(handle.map) {
        val map = handle.map
        val clickListener = MapLibreMap.OnMapClickListener { latLng ->
            if (latestDrawingMode) {
                latestOnMapTap(latLng.latitude to latLng.longitude)
                true
            } else if (map != null) {
                val screenPt: PointF = map.projection.toScreenLocation(latLng)
                val touchSlop = 32f
                val hitBox = RectF(
                    screenPt.x - touchSlop,
                    screenPt.y - touchSlop,
                    screenPt.x + touchSlop,
                    screenPt.y + touchSlop
                )
                val hits = map.queryRenderedFeatures(
                    hitBox,
                    EXP_SELECTED_LAYER,
                    EXP_UNSELECTED_LAYER
                )
                val hitId = hits.firstOrNull()?.getStringProperty("routeId")
                if (!hitId.isNullOrBlank()) {
                    latestOnRouteSelected(hitId)
                    true
                } else {
                    false
                }
            } else {
                false
            }
        }
        map?.addOnMapClickListener(clickListener)
        onDispose {
            map?.removeOnMapClickListener(clickListener)
        }
    }

    LaunchedEffect(handle.map, focusCenter) {
        val map = handle.map ?: return@LaunchedEffect
        val center = focusCenter ?: return@LaunchedEffect
        if (!(center.first == 0.0 && center.second == 0.0)) {
            map.easeCamera(
                CameraUpdateFactory.newLatLngZoom(LatLng(center.first, center.second), 14.0),
                450
            )
        }
    }

    LaunchedEffect(handle.style, isDrawingMode, displayedPolylines, selectedPolylineId) {
        val style = handle.style ?: return@LaunchedEffect
        ensureExploreLayers(style)

        val unselSource = style.getSourceAs<GeoJsonSource>(EXP_UNSELECTED_SOURCE)
        val selSource = style.getSourceAs<GeoJsonSource>(EXP_SELECTED_SOURCE)
        val endpointsSource = style.getSourceAs<GeoJsonSource>(EXP_ENDPOINTS_SOURCE)

        if (isDrawingMode) {
            unselSource?.setGeoJson(FeatureCollection.fromFeatures(emptyArray()))
            selSource?.setGeoJson(FeatureCollection.fromFeatures(emptyArray()))
            endpointsSource?.setGeoJson(FeatureCollection.fromFeatures(emptyArray()))
        } else {
            val unselFeatures = ArrayList<Feature>()
            val selFeatures = ArrayList<Feature>()
            val endpointFeatures = ArrayList<Feature>()

            displayedPolylines.forEach { (id, pts) ->
                if (pts.size < 2) return@forEach
                val lineFeature = Feature.fromGeometry(
                    LineString.fromLngLats(pts.map { it.toGeoPoint() })
                ).apply {
                    addStringProperty("routeId", id)
                }
                if (id == selectedPolylineId) {
                    selFeatures.add(lineFeature)
                    endpointFeatures.add(
                        Feature.fromGeometry(pts.first().toGeoPoint()).apply {
                            addStringProperty("color", "#00D2A8")
                        }
                    )
                    endpointFeatures.add(
                        Feature.fromGeometry(pts.last().toGeoPoint()).apply {
                            addStringProperty("color", "#FC4C02")
                        }
                    )
                } else {
                    unselFeatures.add(lineFeature)
                }
            }
            unselSource?.setGeoJson(FeatureCollection.fromFeatures(unselFeatures))
            selSource?.setGeoJson(FeatureCollection.fromFeatures(selFeatures))
            endpointsSource?.setGeoJson(FeatureCollection.fromFeatures(endpointFeatures))
        }
    }

    LaunchedEffect(handle.style, isDrawingMode, draftWaypoints) {
        val style = handle.style ?: return@LaunchedEffect
        ensureExploreLayers(style)

        val draftLineSource = style.getSourceAs<GeoJsonSource>(EXP_DRAFT_LINE_SOURCE)
        val draftPtsSource = style.getSourceAs<GeoJsonSource>(EXP_DRAFT_PTS_SOURCE)

        if (!isDrawingMode || draftWaypoints.isEmpty()) {
            draftLineSource?.setGeoJson(FeatureCollection.fromFeatures(emptyArray()))
            draftPtsSource?.setGeoJson(FeatureCollection.fromFeatures(emptyArray()))
        } else {
            if (draftWaypoints.size >= 2) {
                val line = LineString.fromLngLats(draftWaypoints.map { it.toGeoPoint() })
                draftLineSource?.setGeoJson(Feature.fromGeometry(line))
            } else {
                draftLineSource?.setGeoJson(FeatureCollection.fromFeatures(emptyArray()))
            }

            val ptFeatures = draftWaypoints.mapIndexed { idx, pt ->
                Feature.fromGeometry(pt.toGeoPoint()).apply {
                    addStringProperty("color", if (idx == 0) "#00D2A8" else "#FC4C02")
                    addNumberProperty("radius", if (idx == 0) 7.0f else 5.5f)
                }
            }
            draftPtsSource?.setGeoJson(FeatureCollection.fromFeatures(ptFeatures))
        }
    }

    Box(modifier = modifier.background(MaterialTheme.colorScheme.surfaceVariant)) {
        val view = handle.mapView
        if (view != null) {
            AndroidView(
                factory = { view },
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}
