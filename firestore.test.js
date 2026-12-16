const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_123";
const BOB_UID = "bob_456";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function pastDate(msOffset = 2000) {
  return new Date(Date.now() - msOffset);
}

function validProfilePayload(uid, overrides = {}) {
  const ts = pastDate(5000);
  return {
    userId: uid,
    displayName: "Alice Runner",
    primarySport: "RUN",
    weeklyGoalKm: 30.0,
    totalDistanceMeters: 0.0,
    totalActivities: 0,
    totalElevationGainMeters: 0.0,
    createdAt: ts,
    updatedAt: ts,
    ...overrides,
  };
}

function validActivityPayload(uid, overrides = {}) {
  const ts = pastDate(5000);
  return {
    userId: uid,
    athleteName: "Alice Runner",
    title: "Morning Tempo Run",
    sportType: "RUN",
    visibility: "PUBLIC",
    distanceMeters: 5400.0,
    durationSeconds: 1500,
    movingSeconds: 1480,
    elevationGainMeters: 62.0,
    calories: 380,
    avgPaceSecPerKm: 277.7,
    maxSpeedKmh: 15.2,
    kudosCount: 0,
    commentCount: 0,
    routePoints: [
      { lat: 37.7749, lng: -122.4194, alt: 12.0, elapsedSec: 0 },
      { lat: 37.778, lng: -122.415, alt: 24.0, elapsedSec: 300 },
    ],
    splits: [{ kmIndex: 1, paceSecPerKm: 275, elevationDeltaMeters: 12.0 }],
    startLat: 37.7749,
    startLng: -122.4194,
    effortScore: 88,
    createdAt: ts,
    updatedAt: ts,
    ...overrides,
  };
}

before(async () => {
  const rules = fs.readFileSync("./firestore.rules", "utf8");
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      rules,
      host: emulatorHost,
      port: emulatorPort,
    },
  });
});

after(async () => {
  if (testEnv) {
    await testEnv.cleanup();
  }
});

beforeEach(async () => {
  if (testEnv) {
    await testEnv.clearFirestore();
  }
});

test("Unauthenticated users are denied all reads and writes", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).get());
  await assertFails(unauthDb.collection("activities").where("visibility", "==", "PUBLIC").get());
  await assertFails(unauthDb.collection("routes").where("visibility", "==", "PUBLIC").get());
  await assertFails(
    unauthDb.collection("activities").doc("act_unauth").set(validActivityPayload(ALICE_UID))
  );
});

test("Athlete profile enforces strict owner isolation and rejects ghost/future fields", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set(validProfilePayload(ALICE_UID))
  );

  // Partial update by owner succeeds
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      displayName: "Alice PaceLine",
      city: "San Francisco",
      weeklyGoalKm: 45.0,
      updatedAt: pastDate(1000),
    })
  );

  // Cross-user read/write fails
  await assertFails(bobDb.collection("users").doc(ALICE_UID).get());
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).update({ displayName: "Hacked", updatedAt: pastDate(1000) })
  );

  // Ghost field & future timestamp fail
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({ isAdmin: true, updatedAt: pastDate(1000) })
  );
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      displayName: "Future",
      updatedAt: new Date(Date.now() + 60000),
    })
  );
});

test("Activities enforce Kotlin create/update parity, visibility queries, and reject @DocumentId field", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();

  // Create public & private activities
  await assertSucceeds(
    aliceDb.collection("activities").doc("act_pub").set(validActivityPayload(ALICE_UID))
  );
  await assertSucceeds(
    aliceDb
      .collection("activities")
      .doc("act_priv")
      .set(validActivityPayload(ALICE_UID, { visibility: "PRIVATE", title: "Secret Interval" }))
  );

  // Reject document body containing @DocumentId 'id'
  await assertFails(
    aliceDb
      .collection("activities")
      .doc("act_bad_id")
      .set(validActivityPayload(ALICE_UID, { id: "act_bad_id" }))
  );

  // Filtered Kotlin queries succeed; unfiltered list query fails
  await assertSucceeds(aliceDb.collection("activities").where("userId", "==", ALICE_UID).get());
  await assertSucceeds(bobDb.collection("activities").where("visibility", "==", "PUBLIC").get());
  await assertFails(bobDb.collection("activities").get());

  // Bob cannot read Alice's private activity or edit Alice's public activity metadata
  await assertFails(bobDb.collection("activities").doc("act_priv").get());
  await assertFails(
    bobDb.collection("activities").doc("act_pub").update({
      title: "Hijacked",
      updatedAt: pastDate(1000),
    })
  );

  // Alice can update her title/notes/visibility/sportType
  await assertSucceeds(
    aliceDb.collection("activities").doc("act_pub").update({
      title: "Morning Tempo Run (PR!)",
      visibility: "PUBLIC",
      sportType: "RUN",
      updatedAt: pastDate(1000),
    })
  );

  // Alice cannot mutate createdAt or spoof userId
  await assertFails(
    aliceDb.collection("activities").doc("act_pub").update({
      createdAt: pastDate(500),
      updatedAt: pastDate(500),
    })
  );
});

test("Kudos and comments enforce atomic bounds and activity visibility", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();

  await assertSucceeds(
    aliceDb.collection("activities").doc("act_pub").set(validActivityPayload(ALICE_UID))
  );
  await assertSucceeds(
    aliceDb
      .collection("activities")
      .doc("act_priv")
      .set(validActivityPayload(ALICE_UID, { visibility: "PRIVATE" }))
  );

  // Bob gives kudos to public activity (+1) and tracks in users/bob/kudos
  await assertSucceeds(
    bobDb.collection("users").doc(BOB_UID).collection("kudos").doc("act_pub").set({
      userId: BOB_UID,
      createdAt: pastDate(1000),
    })
  );
  await assertSucceeds(
    bobDb.collection("activities").doc("act_pub").update({
      kudosCount: 1,
      updatedAt: pastDate(1000),
    })
  );

  // Bob cannot jump kudosCount by +5 or kudo private activity
  await assertFails(
    bobDb.collection("activities").doc("act_pub").update({
      kudosCount: 6,
      updatedAt: pastDate(1000),
    })
  );
  await assertFails(
    bobDb.collection("activities").doc("act_priv").update({
      kudosCount: 1,
      updatedAt: pastDate(1000),
    })
  );

  // Bob comments on public activity and queries with activityVisibility filter
  await assertSucceeds(
    bobDb.collection("activities").doc("act_pub").collection("comments").doc("c_1").set({
      activityId: "act_pub",
      activityOwnerId: ALICE_UID,
      activityVisibility: "PUBLIC",
      authorId: BOB_UID,
      authorName: "Bob Cyclist",
      text: "Great pace!",
      createdAt: pastDate(1000),
    })
  );
  await assertSucceeds(
    bobDb
      .collection("activities")
      .doc("act_pub")
      .collection("comments")
      .where("activityVisibility", "==", "PUBLIC")
      .get()
  );
  // Unfiltered comments query fails
  await assertFails(bobDb.collection("activities").doc("act_pub").collection("comments").get());
  // Spoofing visibility on private activity comment fails
  await assertFails(
    bobDb.collection("activities").doc("act_priv").collection("comments").doc("c_spoof").set({
      activityId: "act_priv",
      activityOwnerId: ALICE_UID,
      activityVisibility: "PUBLIC",
      authorId: BOB_UID,
      authorName: "Bob",
      text: "Sneaky",
      createdAt: pastDate(1000),
    })
  );
});

test("Saved routes enforce 2-waypoint minimum and owner-only edits/deletes", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const ts = pastDate(3000);

  await assertSucceeds(
    aliceDb.collection("routes").doc("route_1").set({
      userId: ALICE_UID,
      creatorName: "Alice",
      name: "Embarcadero 5K",
      sportType: "RUN",
      visibility: "PUBLIC",
      distanceMeters: 5000.0,
      elevationGainMeters: 35.0,
      waypoints: [
        { lat: 37.7955, lng: -122.3937, alt: 5.0, elapsedSec: 0 },
        { lat: 37.808, lng: -122.41, alt: 10.0, elapsedSec: 1200 },
      ],
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Fewer than 2 waypoints rejected
  await assertFails(
    aliceDb.collection("routes").doc("route_bad").set({
      userId: ALICE_UID,
      creatorName: "Alice",
      name: "Single Point",
      sportType: "RUN",
      visibility: "PUBLIC",
      distanceMeters: 0.0,
      elevationGainMeters: 0.0,
      waypoints: [{ lat: 37.7955, lng: -122.3937, alt: 5.0, elapsedSec: 0 }],
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Bob can query public routes but cannot delete Alice's route
  await assertSucceeds(bobDb.collection("routes").where("visibility", "==", "PUBLIC").get());
  await assertFails(bobDb.collection("routes").doc("route_1").delete());
  await assertSucceeds(aliceDb.collection("routes").doc("route_1").delete());
});
