package com.example.ui.components

import android.annotation.SuppressLint
import android.view.MotionEvent
import android.view.ViewGroup
import android.webkit.GeolocationPermissions
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.data.model.RoutePoint
import com.example.ui.theme.BlazeOrange
import org.json.JSONArray
import org.json.JSONObject

private class LeafletBridge(
    private val onMapTappedCallback: (Double, Double) -> Unit,
    private val onRouteClickedCallback: (String) -> Unit,
    private val onGeoCallback: (Double, Double, Float) -> Unit
) {
    @JavascriptInterface
    fun onMapTapped(lat: Double, lng: Double) {
        onMapTappedCallback(lat, lng)
    }

    @JavascriptInterface
    fun onRouteClicked(id: String) {
        onRouteClickedCallback(id)
    }

    @JavascriptInterface
    fun onGeolocationUpdate(lat: Double, lng: Double, accuracy: Double) {
        onGeoCallback(lat, lng, accuracy.toFloat())
    }
}

private fun Color.toCssHex(): String {
    val argb = toArgb()
    return String.format("#%06X", argb and 0xFFFFFF)
}

private fun pointsToJson(points: List<RoutePoint>): String {
    val array = JSONArray()
    points.forEach { pt ->
        array.put(
            JSONObject().apply {
                put("lat", pt.lat)
                put("lng", pt.lng)
            }
        )
    }
    return array.toString()
}

private fun routesToJson(routes: List<Pair<String, List<RoutePoint>>>): String {
    val array = JSONArray()
    routes.forEach { (id, pts) ->
        val ptsArray = JSONArray()
        pts.forEach { pt ->
            ptsArray.put(
                JSONObject().apply {
                    put("lat", pt.lat)
                    put("lng", pt.lng)
                }
            )
        }
        array.put(
            JSONObject().apply {
                put("id", id)
                put("points", ptsArray)
            }
        )
    }
    return array.toString()
}

@SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
@Composable
private fun rememberLeafletWebView(
    interactive: Boolean,
    isDrawingMode: Boolean,
    initialLat: Double,
    initialLng: Double,
    initialZoom: Int,
    onMapTapped: (Double, Double) -> Unit = { _, _ -> },
    onRouteClicked: (String) -> Unit = {},
    onGeoUpdate: (Double, Double, Float) -> Unit = { _, _, _ -> }
): Pair<WebView, Boolean> {
    val context = LocalContext.current
    val latestOnTap by rememberUpdatedState(onMapTapped)
    val latestOnRoute by rememberUpdatedState(onRouteClicked)
    val latestOnGeo by rememberUpdatedState(onGeoUpdate)
    var isPageReady by remember { mutableStateOf(false) }

    val webView = remember {
        WebView(context).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setBackgroundColor(android.graphics.Color.parseColor("#0E1014"))
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                databaseEnabled = true
                setGeolocationEnabled(true)
                allowFileAccess = true
                @Suppress("DEPRECATION")
                allowFileAccessFromFileURLs = true
                @Suppress("DEPRECATION")
                allowUniversalAccessFromFileURLs = true
                cacheMode = WebSettings.LOAD_DEFAULT
                userAgentString = "PaceLineAndroid/1.0 (OpenStreetMap Leaflet App)"
            }
            addJavascriptInterface(
                LeafletBridge(
                    onMapTappedCallback = { lat, lng -> post { latestOnTap(lat, lng) } },
                    onRouteClickedCallback = { id -> post { latestOnRoute(id) } },
                    onGeoCallback = { lat, lng, acc -> post { latestOnGeo(lat, lng, acc) } }
                ),
                "AndroidBridge"
            )
            webChromeClient = object : WebChromeClient() {
                override fun onGeolocationPermissionsShowPrompt(
                    origin: String?,
                    callback: GeolocationPermissions.Callback?
                ) {
                    callback?.invoke(origin, true, false)
                }
            }
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    evaluateJavascript(
                        "window.PaceLineMap && window.PaceLineMap.init($interactive, $isDrawingMode, $initialLat, $initialLng, $initialZoom);",
                        null
                    )
                    isPageReady = true
                }
            }
            if (!interactive) {
                setOnTouchListener { _, _ -> true }
                isClickable = false
                isFocusable = false
            } else {
                setOnTouchListener { v, event ->
                    when (event.action) {
                        MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE ->
                            v.parent?.requestDisallowInterceptTouchEvent(true)
                        MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                            v.parent?.requestDisallowInterceptTouchEvent(false)
                    }
                    false
                }
            }
            loadUrl("file:///android_asset/leaflet/map.html")
        }
    }

    DisposableEffect(webView) {
        onDispose {
            webView.stopLoading()
            webView.removeJavascriptInterface("AndroidBridge")
            webView.destroy()
        }
    }

    return webView to isPageReady
}

@Composable
fun ActivityRouteMap(
    points: List<RoutePoint>,
    routeColor: Color = BlazeOrange,
    interactive: Boolean = false,
    modifier: Modifier = Modifier
) {
    val first = points.firstOrNull()
    val (webView, isReady) = rememberLeafletWebView(
        interactive = interactive,
        isDrawingMode = false,
        initialLat = first?.lat ?: 37.7749,
        initialLng = first?.lng ?: -122.4194,
        initialZoom = 14
    )

    val pointsJson = remember(points) { pointsToJson(points) }
    val colorHex = remember(routeColor) { routeColor.toCssHex() }

    LaunchedEffect(isReady, pointsJson, colorHex) {
        if (isReady) {
            val escaped = JSONObject.quote(pointsJson)
            webView.evaluateJavascript(
                "window.PaceLineMap && window.PaceLineMap.setActivityRoute($escaped, '$colorHex', true);",
                null
            )
        }
    }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
    ) {
        AndroidView(
            factory = { webView },
            modifier = Modifier.fillMaxSize()
        )
    }
}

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
    val startLat = currentLatLng?.first ?: points.lastOrNull()?.lat ?: 37.7749
    val startLng = currentLatLng?.second ?: points.lastOrNull()?.lng ?: -122.4194

    val (webView, isReady) = rememberLeafletWebView(
        interactive = true,
        isDrawingMode = false,
        initialLat = startLat,
        initialLng = startLng,
        initialZoom = 16,
        onGeoUpdate = onWebGeolocationUpdate
    )

    val pointsJson = remember(points) { pointsToJson(points) }
    val colorHex = remember(accentColor) { accentColor.toCssHex() }

    LaunchedEffect(isReady, hasLocationPermission) {
        if (isReady && hasLocationPermission && currentLatLng == null) {
            webView.evaluateJavascript(
                "window.PaceLineMap && window.PaceLineMap.requestGeolocation();",
                null
            )
        }
    }

    LaunchedEffect(isReady, pointsJson, currentLatLng, accuracyMeters, colorHex) {
        if (isReady) {
            val escaped = JSONObject.quote(pointsJson)
            val latArg = currentLatLng?.first?.toString() ?: "null"
            val lngArg = currentLatLng?.second?.toString() ?: "null"
            webView.evaluateJavascript(
                "window.PaceLineMap && window.PaceLineMap.updateLiveTrack($escaped, $latArg, $lngArg, $accuracyMeters, '$colorHex', true);",
                null
            )
        }
    }

    Box(modifier = modifier.background(MaterialTheme.colorScheme.surfaceVariant)) {
        AndroidView(
            factory = { webView },
            modifier = Modifier.fillMaxSize()
        )
    }
}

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
    val (webView, isReady) = rememberLeafletWebView(
        interactive = true,
        isDrawingMode = isDrawingMode,
        initialLat = focusCenter?.first ?: 37.7749,
        initialLng = focusCenter?.second ?: -122.4194,
        initialZoom = 13,
        onMapTapped = { lat, lng -> onMapTap(lat to lng) },
        onRouteClicked = onRouteSelected,
        onGeoUpdate = onWebGeolocationUpdate
    )

    LaunchedEffect(isReady, isDrawingMode) {
        if (isReady) {
            webView.evaluateJavascript(
                "window.PaceLineMap && window.PaceLineMap.setDrawingMode($isDrawingMode);",
                null
            )
        }
    }

    LaunchedEffect(isReady, hasLocationPermission) {
        if (isReady && hasLocationPermission && focusCenter == null) {
            webView.evaluateJavascript(
                "window.PaceLineMap && window.PaceLineMap.requestGeolocation();",
                null
            )
        }
    }

    val routesJson = remember(displayedPolylines) { routesToJson(displayedPolylines) }
    val draftJson = remember(draftWaypoints) { pointsToJson(draftWaypoints) }

    LaunchedEffect(isReady, isDrawingMode, routesJson, selectedPolylineId, focusCenter) {
        if (isReady && !isDrawingMode) {
            val escapedRoutes = JSONObject.quote(routesJson)
            val selArg = selectedPolylineId?.let { JSONObject.quote(it) } ?: "null"
            val fLat = focusCenter?.first?.toString() ?: "null"
            val fLng = focusCenter?.second?.toString() ?: "null"
            webView.evaluateJavascript(
                "window.PaceLineMap && window.PaceLineMap.setExploreRoutes($escapedRoutes, $selArg, $fLat, $fLng);",
                null
            )
        }
    }

    LaunchedEffect(isReady, isDrawingMode, draftJson) {
        if (isReady && isDrawingMode) {
            val escapedDraft = JSONObject.quote(draftJson)
            webView.evaluateJavascript(
                "window.PaceLineMap && window.PaceLineMap.setDraftWaypoints($escapedDraft);",
                null
            )
        }
    }

    Box(modifier = modifier.background(MaterialTheme.colorScheme.surfaceVariant)) {
        AndroidView(
            factory = { webView },
            modifier = Modifier.fillMaxSize()
        )
    }
}
