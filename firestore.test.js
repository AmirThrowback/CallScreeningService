const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_uid_123";
const BOB_UID = "bob_uid_456";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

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

test("Unauthenticated users cannot read or write user settings, VIPs, or callLogs", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const now = new Date(Date.now() - 1000);

  await assertFails(unauthDb.collection("users").doc(ALICE_UID).get());
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "Alice",
      busyEnabled: true,
      busyReason: "In meeting",
      freeTime: "at 5 PM",
      createdAt: now,
      updatedAt: now,
    })
  );
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("vips").get()
  );
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("callLogs").get()
  );
});

test("Owner can create, partial-update, and read own UserSettings; shadow fields and cross-user writes fail", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = new Date(Date.now() - 10000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "Alice",
      email: "alice@example.com",
      busyEnabled: false,
      busyReason: "In a focused meeting",
      freeTime: "in 45 minutes",
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      busyEnabled: true,
      busyReason: "Driving home",
      freeTime: "at 6:00 PM",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Immutable createdAt cannot be overwritten
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      createdAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Shadow field rejected
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      isAdmin: true,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Cross-user read & write rejected
  await assertFails(bobDb.collection("users").doc(ALICE_UID).get());
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).update({
      busyEnabled: false,
      updatedAt: new Date(Date.now() - 500),
    })
  );
});

test("Owner can manage VIP contacts; @DocumentId extra 'id' field and cross-user access fail", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const now = new Date(Date.now() - 2000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("vips").doc("vip_mom").set({
      userId: ALICE_UID,
      name: "Mom",
      phoneNumber: "+1 555 234 5678",
      normalizedDigits: "15552345678",
      createdAt: now,
      updatedAt: now,
    })
  );

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("vips").get()
  );

  // Writing explicit 'id' field violates keys().hasOnly(...)
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("vips").doc("vip_bad").set({
      id: "vip_bad",
      userId: ALICE_UID,
      name: "Bad",
      phoneNumber: "5551234",
      normalizedDigits: "5551234",
      createdAt: now,
      updatedAt: now,
    })
  );

  // Cross-user access denied
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("vips").get()
  );
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("vips").doc("vip_mom").delete()
  );
});

test("Owner can create, list, and delete callLogs; updates are immutable; tampered timestamps fail", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const now = new Date(Date.now() - 1000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("callLogs").doc("log_1").set({
      userId: ALICE_UID,
      phoneNumber: "+15559876543",
      action: "DECLINED_AUTO_REPLIED",
      replyMessage: "I'm in a meeting, free at 5 PM. What is this about?",
      usedFallback: false,
      createdAt: now,
    })
  );

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("callLogs").get()
  );

  // Immutable logs cannot be updated
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("callLogs").doc("log_1").update({
      replyMessage: "Tampered",
    })
  );

  // Future timestamp rejected
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("callLogs").doc("log_2").set({
      userId: ALICE_UID,
      phoneNumber: "+15559876543",
      action: "ALLOWED_VIP",
      usedFallback: false,
      createdAt: new Date(Date.now() + 60000),
    })
  );

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("callLogs").doc("log_1").delete()
  );
});
