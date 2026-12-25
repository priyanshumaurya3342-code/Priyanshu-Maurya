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

function convPayload(uid, overrides = {}) {
  const past = new Date(Date.now() - 5000);
  return {
    userId: uid,
    title: "Quantum Computing Basics",
    lastMessagePreview: "Explain quantum computing simply",
    languagePreference: "auto",
    messageCount: 1,
    createdAt: past,
    updatedAt: past,
    ...overrides,
  };
}

function msgPayload(uid, overrides = {}) {
  const past = new Date(Date.now() - 4000);
  return {
    userId: uid,
    role: "user",
    text: "Explain quantum computing simply",
    inputSource: "text",
    createdAt: past,
    ...overrides,
  };
}

test("Unauthenticated user cannot read or write conversations or messages", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("conversations").get()
  );
  await assertFails(
    unauthDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("conversations")
      .doc("conv_1")
      .set(convPayload(ALICE_UID))
  );
  await assertFails(
    unauthDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("conversations")
      .doc("conv_1")
      .collection("messages")
      .doc("msg_1")
      .set(msgPayload(ALICE_UID))
  );
});

test("Owner can atomically create conversation + first message, update conversation, and list both", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const convRef = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("conversations")
    .doc("conv_1");
  const msgRef = convRef.collection("messages").doc("msg_1");

  const batch = aliceDb.batch();
  batch.set(convRef, convPayload(ALICE_UID));
  batch.set(msgRef, msgPayload(ALICE_UID));
  await assertSucceeds(batch.commit());

  // Append Hindi assistant response via voice/text semantics
  await assertSucceeds(
    convRef.collection("messages").doc("msg_2").set(
      msgPayload(ALICE_UID, {
        role: "model",
        text: "क्वांटम कंप्यूटिंग एक आधुनिक तकनीक है जो क्यूबिट्स का उपयोग करती है।",
        inputSource: "text",
      })
    )
  );

  // Partial conversation update preserving userId & createdAt
  await assertSucceeds(
    convRef.update({
      lastMessagePreview: "क्वांटम कंप्यूटिंग एक आधुनिक तकनीक है",
      messageCount: 2,
      languagePreference: "hi",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Exact Kotlin queries: orderBy updatedAt desc on conversations, orderBy createdAt asc on messages
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("conversations")
      .orderBy("updatedAt", "desc")
      .get()
  );
  await assertSucceeds(
    convRef.collection("messages").orderBy("createdAt", "asc").get()
  );
});

test("Cross-user access to conversations and messages is denied", async () => {
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const convRef = ctx
      .firestore()
      .collection("users")
      .doc(BOB_UID)
      .collection("conversations")
      .doc("bob_conv");
    await convRef.set(convPayload(BOB_UID));
    await convRef.collection("messages").doc("bob_msg").set(msgPayload(BOB_UID));
  });

  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobConv = aliceDb
    .collection("users")
    .doc(BOB_UID)
    .collection("conversations")
    .doc("bob_conv");

  await assertFails(bobConv.get());
  await assertFails(
    aliceDb.collection("users").doc(BOB_UID).collection("conversations").get()
  );
  await assertFails(bobConv.update({ title: "Hijacked" }));
  await assertFails(bobConv.delete());
  await assertFails(bobConv.collection("messages").get());
  await assertFails(
    bobConv.collection("messages").doc("evil").set(msgPayload(ALICE_UID))
  );
});

test("Validation blocks orphan messages, ghost fields, extra id key, invalid enums, future timestamps, and message updates", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const convRef = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("conversations")
    .doc("conv_val");

  // Orphan message without parent conversation must fail
  await assertFails(
    convRef.collection("messages").doc("orphan").set(msgPayload(ALICE_UID))
  );

  // Ghost field & extra `id` field must fail
  await assertFails(
    convRef.set(convPayload(ALICE_UID, { isAdmin: true }))
  );
  await assertFails(
    convRef.set(convPayload(ALICE_UID, { id: "conv_val" }))
  );

  // Invalid language enum & future timestamp must fail
  await assertFails(
    convRef.set(convPayload(ALICE_UID, { languagePreference: "fr" }))
  );
  await assertFails(
    convRef.set(
      convPayload(ALICE_UID, { updatedAt: new Date(Date.now() + 120000) })
    )
  );

  // Create valid conversation + message
  const batch = aliceDb.batch();
  batch.set(convRef, convPayload(ALICE_UID));
  batch.set(convRef.collection("messages").doc("m1"), msgPayload(ALICE_UID));
  await assertSucceeds(batch.commit());

  // Messages are immutable (update denied)
  await assertFails(
    convRef.collection("messages").doc("m1").update({ text: "Tampered" })
  );

  // Immutable createdAt & userId cannot change on conversation update
  await assertFails(
    convRef.update({ createdAt: new Date(Date.now() - 500) })
  );
  await assertFails(convRef.update({ userId: BOB_UID }));

  // Owner can delete messages and conversation
  await assertSucceeds(convRef.collection("messages").doc("m1").delete());
  await assertSucceeds(convRef.delete());
});
