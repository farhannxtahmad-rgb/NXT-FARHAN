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

const [emulatorHost, emulatorPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function validProfilePayload(uid, ts = new Date(Date.now() - 2000)) {
  return {
    userId: uid,
    displayName: "Studio User",
    email: "studio@example.com",
    preferredTransport: "WIFI",
    autoReconnect: true,
    autoPairWifi: true,
    autoPairUsb: true,
    autoRunOnInternet: true,
    keepScreenAwake: false,
    batterySaverAudio: false,
    targetBufferMs: 35,
    latencyCalibrationMs: 0,
    adaptiveBuffering: true,
    driftCorrection: true,
    lowLatencyMode: true,
    useTcpAudioFallback: false,
    laptopVolume: 0.85,
    androidVolume: 0.85,
    linkVolumes: false,
    createdAt: ts,
    updatedAt: ts,
  };
}

function validDevicePayload(uid, ts = new Date(Date.now() - 2000)) {
  return {
    userId: uid,
    name: "Studio Windows Laptop",
    host: "192.168.1.42",
    controlPort: 52410,
    udpPort: 52411,
    os: "Windows (WASAPI)",
    lastTransport: "WIFI",
    favorite: false,
    createdAt: ts,
    updatedAt: ts,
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

test("Unauthenticated users cannot read or write profiles or devices", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).get());
  await assertFails(unauthDb.collection("users").get());
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).set(validProfilePayload(ALICE_UID))
  );
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("devices").get()
  );
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("devices").doc("laptop_1").set(
      validDevicePayload(ALICE_UID)
    )
  );
});

test("Owner can create, read, partially update, and delete own UserAudioProfile", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const profileRef = aliceDb.collection("users").doc(ALICE_UID);

  // Create with email omitted (optional field)
  const payload = validProfilePayload(ALICE_UID);
  delete payload.email;
  await assertSucceeds(profileRef.set(payload));
  await assertSucceeds(profileRef.get());

  // Action: update device & auto-run preferences
  await assertSucceeds(
    profileRef.update({
      preferredTransport: "USB_ADB",
      autoRunOnInternet: false,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Action: update sync & latency settings
  await assertSucceeds(
    profileRef.update({
      targetBufferMs: 60,
      latencyCalibrationMs: -15,
      lowLatencyMode: false,
      batterySaverAudio: true,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Action: update saved volume defaults
  await assertSucceeds(
    profileRef.update({
      laptopVolume: 0.72,
      androidVolume: 0.9,
      linkVolumes: true,
      updatedAt: new Date(Date.now() - 200),
    })
  );

  // Action: update profile identity
  await assertSucceeds(
    profileRef.update({
      displayName: "Updated Name",
      email: "updated@example.com",
      updatedAt: new Date(Date.now() - 100),
    })
  );

  await assertSucceeds(profileRef.delete());
});

test("UserAudioProfile rejects ghost fields, invalid bounds, future timestamps, and immutable mutations", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const profileRef = aliceDb.collection("users").doc(ALICE_UID);

  // Shadow/ghost field on create
  await assertFails(
    profileRef.set({ ...validProfilePayload(ALICE_UID), isAdmin: true })
  );

  // Future timestamp tampering
  await assertFails(
    profileRef.set(validProfilePayload(ALICE_UID, new Date(Date.now() + 60000)))
  );

  // Invalid transport enum
  await assertFails(
    profileRef.set({ ...validProfilePayload(ALICE_UID), preferredTransport: "BLUETOOTH" })
  );

  // Valid create, then test invalid updates
  await assertSucceeds(profileRef.set(validProfilePayload(ALICE_UID)));

  // Immutable createdAt change
  await assertFails(
    profileRef.update({
      createdAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Value poisoning: out-of-range buffer & volume
  await assertFails(
    profileRef.update({
      targetBufferMs: 999,
      updatedAt: new Date(Date.now() - 500),
    })
  );
  await assertFails(
    profileRef.update({
      androidVolume: 1.5,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Listing /users collection is always forbidden
  await assertFails(aliceDb.collection("users").get());
});

test("Cross-user access to profiles and devices is strictly denied", async () => {
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db.collection("users").doc(BOB_UID).set(validProfilePayload(BOB_UID));
    await db.collection("users").doc(BOB_UID).collection("devices").doc("bob_laptop").set(
      validDevicePayload(BOB_UID)
    );
  });

  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  await assertFails(aliceDb.collection("users").doc(BOB_UID).get());
  await assertFails(
    aliceDb.collection("users").doc(BOB_UID).update({
      displayName: "Hijacked",
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  await assertFails(
    aliceDb.collection("users").doc(BOB_UID).collection("devices").get()
  );
  await assertFails(
    aliceDb.collection("users").doc(BOB_UID).collection("devices").doc("bob_laptop").get()
  );
  await assertFails(
    aliceDb.collection("users").doc(BOB_UID).collection("devices").doc("bob_laptop").delete()
  );
});

test("Owner can CRUD and list own SavedPairedDevice subcollection with Kotlin-aligned payloads", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const devicesCol = aliceDb.collection("users").doc(ALICE_UID).collection("devices");

  // Empty user-scoped list succeeds
  await assertSucceeds(devicesCol.get());

  // Mirror Kotlin create payload (sanitized device ID, NO @DocumentId `id` field)
  const devRef = devicesCol.doc("192_168_1_42_52410");
  await assertSucceeds(devRef.set(validDevicePayload(ALICE_UID)));

  // Mirror Kotlin list query (ordered by updatedAt desc)
  await assertSucceeds(devicesCol.orderBy("updatedAt", "desc").get());
  await assertSucceeds(devRef.get());

  // Action: Refresh paired device metadata on reconnect
  await assertSucceeds(
    devRef.update({
      name: "Workstation Win11",
      lastTransport: "USB_ADB",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Action: Toggle favorite pin
  await assertSucceeds(
    devRef.update({
      favorite: true,
      updatedAt: new Date(Date.now() - 200),
    })
  );

  // Reject @DocumentId `id` field in create payload
  await assertFails(
    devicesCol.doc("laptop_with_id").set({
      id: "laptop_with_id",
      ...validDevicePayload(ALICE_UID),
    })
  );

  // Reject out-of-range port
  await assertFails(
    devicesCol.doc("bad_port").set({
      ...validDevicePayload(ALICE_UID),
      controlPort: 70000,
    })
  );

  // Reject immutable createdAt mutation
  await assertFails(
    devRef.update({
      createdAt: new Date(Date.now() - 100),
      updatedAt: new Date(Date.now() - 100),
    })
  );

  // Delete succeeds
  await assertSucceeds(devRef.delete());
});
