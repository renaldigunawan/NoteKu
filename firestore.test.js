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

function validNotePayload(uid, overrides = {}) {
  const now = new Date(Date.now() - 2000);
  return {
    userId: uid,
    title: "Catatan Harian",
    content: "Daftar ide proyek akhir pekan dan belanja dapur.",
    pinned: false,
    archived: false,
    locked: false,
    encryptedContent: "",
    colorKey: "default",
    tags: ["Pribadi"],
    createdAt: now,
    updatedAt: now,
    ...overrides,
  };
}

function validLockConfigPayload(uid, overrides = {}) {
  const now = new Date(Date.now() - 2000);
  return {
    userId: uid,
    pinSalt: "YWJjZGVmZ2hpamtsbW5vcA==",
    pinHash: "MTIzNDU2Nzg5MDEyMzQ1Njc4OTAxMjM0NTY3ODkwMTI=",
    keySalt: "cXFxcXFxcXFxcXFxcXFxcQ==",
    wrappedVaultKey: "djE6YWJjZGVmZ2hpamtsbW5vcHFyc3R1dnd4eXoxMjM0NTY=",
    biometricEnabled: true,
    authMethod: "biometric_and_pin",
    createdAt: now,
    updatedAt: now,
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

test("Unauthenticated user cannot read or write notes or lockConfig", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const noteRef = unauthDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("notes")
    .doc("note_1");
  const lockRef = unauthDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("security")
    .doc("lockConfig");

  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("notes").get()
  );
  await assertFails(noteRef.get());
  await assertFails(noteRef.set(validNotePayload(ALICE_UID)));
  await assertFails(lockRef.get());
  await assertFails(lockRef.set(validLockConfigPayload(ALICE_UID)));
});

test("Authenticated owner can create, list, read, lock, edit locked, unlock, and delete notes", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const notesCol = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("notes");
  const noteRef = notesCol.doc("note_1");

  await assertSucceeds(notesCol.get());
  await assertSucceeds(noteRef.set(validNotePayload(ALICE_UID)));
  await assertSucceeds(notesCol.orderBy("updatedAt", "desc").get());
  await assertSucceeds(noteRef.get());

  // Lock note: plaintext content cleared and encryptedContent populated
  await assertSucceeds(
    noteRef.update({
      locked: true,
      content: "",
      encryptedContent: "v1:ZW5jcnlwdGVkX3BheWxvYWRfZGF0YQ==",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Reject locked note with non-empty plaintext content
  await assertFails(
    noteRef.update({
      locked: true,
      content: "Plaintext leak",
      encryptedContent: "v1:ZW5jcnlwdGVkX3BheWxvYWRfZGF0YQ==",
      updatedAt: new Date(Date.now() - 900),
    })
  );

  // Edit locked note (updates title and encryptedContent, keeps content empty)
  await assertSucceeds(
    noteRef.update({
      title: "Catatan Rahasia",
      content: "",
      encryptedContent: "v1:dXBkYXRlZF9lbmNyeXB0ZWRfZGF0YQ==",
      locked: true,
      colorKey: "sage",
      tags: ["Rahasia"],
      pinned: true,
      archived: false,
      updatedAt: new Date(Date.now() - 800),
    })
  );

  // Unlock note: restores plaintext content and clears encryptedContent
  await assertSucceeds(
    noteRef.update({
      locked: false,
      content: "Isi catatan yang sudah dibuka kuncinya",
      encryptedContent: "",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Quick archive toggle
  await assertSucceeds(
    noteRef.update({
      archived: true,
      pinned: false,
      updatedAt: new Date(Date.now() - 200),
    })
  );

  await assertSucceeds(noteRef.delete());
});

test("Legacy notes without locked/encryptedContent fields can still be locked and updated", async () => {
  const legacyTimestamp = new Date(Date.now() - 10000);
  await testEnv.withSecurityRulesDisabled(async (context) => {
    await context
      .firestore()
      .collection("users")
      .doc(ALICE_UID)
      .collection("notes")
      .doc("legacy_note")
      .set({
        userId: ALICE_UID,
        title: "Catatan Lama",
        content: "Makanan 10k",
        pinned: false,
        archived: false,
        colorKey: "default",
        tags: [],
        createdAt: legacyTimestamp,
        updatedAt: legacyTimestamp,
      });
  });

  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const legacyRef = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("notes")
    .doc("legacy_note");

  await assertSucceeds(
    legacyRef.update({
      locked: true,
      content: "",
      encryptedContent: "v1:ZW5jcnlwdGVkX2xlZ2FjeQ==",
      updatedAt: new Date(Date.now() - 500),
    })
  );
});

test("LockConfig allows owner CRUD on lockConfig only, rejects cross-user and invalid payloads", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const aliceLockRef = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("security")
    .doc("lockConfig");

  // Create valid lockConfig
  await assertSucceeds(aliceLockRef.set(validLockConfigPayload(ALICE_UID)));
  await assertSucceeds(aliceLockRef.get());

  // Update PIN / authMethod
  await assertSucceeds(
    aliceLockRef.update({
      pinSalt: "bmV3X3NhbHRfMTIzNDU2Nzg=",
      pinHash: "bmV3X2hhc2hfMTIzNDU2Nzg5MDEyMzQ1Njc4OTAxMjM=",
      biometricEnabled: false,
      authMethod: "pin_only",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reject invalid authMethod
  await assertFails(
    aliceLockRef.update({
      authMethod: "none",
      updatedAt: new Date(Date.now() - 400),
    })
  );

  // Reject ghost field (e.g., plaintext pin!)
  await assertFails(
    aliceLockRef.update({
      pin: "1234",
      updatedAt: new Date(Date.now() - 300),
    })
  );

  // Reject other doc IDs under security subcollection
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("security")
      .doc("otherDoc")
      .set(validLockConfigPayload(ALICE_UID))
  );

  // Reject cross-user read/write
  const bobRefToAlice = bobDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("security")
    .doc("lockConfig");
  await assertFails(bobRefToAlice.get());
  await assertFails(
    bobRefToAlice.update({
      biometricEnabled: false,
      updatedAt: new Date(Date.now() - 200),
    })
  );
});

test("Cross-user access to notes is strictly denied", async () => {
  await testEnv.withSecurityRulesDisabled(async (context) => {
    await context
      .firestore()
      .collection("users")
      .doc(BOB_UID)
      .collection("notes")
      .doc("bob_note")
      .set(validNotePayload(BOB_UID));
  });

  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobNotesCol = aliceDb
    .collection("users")
    .doc(BOB_UID)
    .collection("notes");
  const bobNoteRef = bobNotesCol.doc("bob_note");

  await assertFails(bobNotesCol.get());
  await assertFails(bobNoteRef.get());
  await assertFails(
    bobNoteRef.update({
      title: "Hijacked",
      updatedAt: new Date(Date.now() - 500),
    })
  );
  await assertFails(bobNoteRef.delete());
});
