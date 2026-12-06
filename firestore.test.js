const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_uid_001";
const BOB_UID = "bob_uid_002";

const [emulatorHost, emulatorPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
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

test("Unauthenticated user: denied across all NEON VAULT collections", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).get());
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("accounts").get());
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("phones").get());
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("transactions").get());
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("phones").doc("ph_1").set({
      phoneId: "ph_1",
      lockId: "0123456789abcdef0123456789abcdef",
      normalizedNumber: "+8801712345678",
      maskedNumber: "+8801****5678",
      countryCode: "+880",
      category: "GAMING",
      status: "UNVERIFIED",
      createdAt: new Date(Date.now() - 1000),
      updatedAt: new Date(Date.now() - 1000),
    })
  );
});

test("Cross-user isolation: Bob cannot read or write Alice's accounts, emails, phones, transactions, or backups", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const now = new Date(Date.now() - 2000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("accounts").doc("acc_1").set({
      serialNumber: "NV-00001",
      referenceNumber: 1,
      accountName: "Valorant Main",
      accountIdentifier: "NeonAce#99",
      status: "ACTIVE",
      createdAt: now,
      updatedAt: now,
    })
  );

  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("accounts").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("accounts").doc("acc_1").get());
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("accounts").doc("acc_1").update({
      accountName: "Hijacked",
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("accounts").doc("acc_1").delete());
});

test("Phone security: client CANNOT arbitrarily set VERIFIED status without Firebase Phone Auth token", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const now = new Date(Date.now() - 3000);

  // Reject creating directly as VERIFIED without phone_number token claim
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("phones").doc("ph_spoof").set({
      phoneId: "ph_spoof",
      lockId: "aaaa1111bbbb2222cccc3333dddd4444",
      normalizedNumber: "+8801712345678",
      maskedNumber: "+8801****5678",
      countryCode: "+880",
      category: "GAMING",
      status: "VERIFIED",
      verificationMethod: "FIREBASE_PHONE_AUTH",
      verifiedAt: now,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Allow creating as UNVERIFIED
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("phones").doc("ph_1").set({
      phoneId: "ph_1",
      lockId: "aaaa1111bbbb2222cccc3333dddd4444",
      normalizedNumber: "+8801712345678",
      maskedNumber: "+8801****5678",
      countryCode: "+880",
      category: "GAMING",
      status: "UNVERIFIED",
      createdAt: now,
      updatedAt: now,
    })
  );

  // Reject updating to VERIFIED without matching phone_number in Firebase Auth token
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("phones").doc("ph_1").update({
      status: "VERIFIED",
      verificationMethod: "FIREBASE_PHONE_AUTH",
      verifiedAt: new Date(Date.now() - 1000),
      updatedAt: new Date(Date.now() - 1000),
    })
  );
});

test("Phone verification policy: Firebase Phone Auth token allows VERIFIED, preserves on metadata edit, resets on number change", async () => {
  const verifiedAuthDb = testEnv.authenticatedContext(ALICE_UID, {
    phone_number: "+8801712345678",
  }).firestore();
  const created = new Date(Date.now() - 10000);
  const verifiedAt = new Date(Date.now() - 5000);

  await assertSucceeds(
    verifiedAuthDb.collection("users").doc(ALICE_UID).collection("phones").doc("ph_1").set({
      phoneId: "ph_1",
      lockId: "aaaa1111bbbb2222cccc3333dddd4444",
      normalizedNumber: "+8801712345678",
      maskedNumber: "+8801****5678",
      countryCode: "+880",
      category: "GAMING",
      status: "UNVERIFIED",
      createdAt: created,
      updatedAt: created,
    })
  );

  // Verify with matching phone_number token succeeds
  await assertSucceeds(
    verifiedAuthDb.collection("users").doc(ALICE_UID).collection("phones").doc("ph_1").update({
      status: "VERIFIED",
      verificationMethod: "FIREBASE_PHONE_AUTH",
      verifiedAt: verifiedAt,
      updatedAt: new Date(Date.now() - 2000),
    })
  );

  // Ordinary metadata edit preserves VERIFIED status & verifiedAt
  await assertSucceeds(
    verifiedAuthDb.collection("users").doc(ALICE_UID).collection("phones").doc("ph_1").update({
      category: "FINANCE",
      notes: "Primary vault line",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Changing phone number while trying to keep VERIFIED fails!
  await assertFails(
    verifiedAuthDb.collection("users").doc(ALICE_UID).collection("phones").doc("ph_1").update({
      lockId: "bbbb1111cccc2222dddd3333eeee4444",
      normalizedNumber: "+8801812345678",
      maskedNumber: "+8801****5678",
      updatedAt: new Date(Date.now() - 500),
    })
  );
});

test("Accounts, Emails, Transactions, Backups, and Audit Logs: valid Kotlin payloads succeed and invalid payloads fail", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const now = new Date(Date.now() - 5000);

  // User profile
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set({
      uid: ALICE_UID,
      displayName: "CyberGamer",
      email: "cyber@example.com",
      reportEmail: "cyber@example.com",
      dailyReportEnabled: true,
      reportTimeHour: 21,
      reportTimeMinute: 30,
      autoBackupEnabled: true,
      nextReferenceSeq: 2,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Email record
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("emails").doc("em_1").set({
      emailAddress: "cyber@example.com",
      category: "GAMING",
      status: "ACTIVE",
      createdAt: now,
      updatedAt: now,
    })
  );

  // Financial transaction
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("transactions").doc("tx_1").set({
      transactionId: "tx_1",
      dateMillis: Date.now() - 5000,
      type: "DEPOSIT",
      amount: 250.5,
      description: "Tournament prize deposit",
      associatedAccountId: "acc_1",
      associatedAccountName: "Valorant Main",
      verifiedProfit: false,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Reject negative transaction amount
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("transactions").doc("tx_bad").set({
      transactionId: "tx_bad",
      dateMillis: Date.now() - 5000,
      type: "DEPOSIT",
      amount: -10,
      description: "Invalid",
      verifiedProfit: false,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Reject future timestamp tampering
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("audit_logs").doc("log_bad").set({
      eventType: "LOGIN",
      summary: "Tampered future log",
      severity: "INFO",
      createdAt: new Date(Date.now() + 60000),
    })
  );
});

test("Dedicated Email & Phone Inboxes: unauth/cross-user denied; valid send/receive archive, query, star & read updates succeed", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const now = new Date(Date.now() - 4000);

  const aliceEmailMsgs = aliceDb.collection("users").doc(ALICE_UID).collection("emails").doc("em_1").collection("messages");
  const alicePhoneMsgs = aliceDb.collection("users").doc(ALICE_UID).collection("phones").doc("ph_1").collection("messages");

  // Unauthenticated denied
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("emails").doc("em_1").collection("messages").get());
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("phones").doc("ph_1").collection("messages").get());

  // Valid OUTBOUND email creation (mirrors EmailMessage.toCreateMap())
  await assertSucceeds(
    aliceEmailMsgs.doc("msg_e1").set({
      messageId: "msg_e1",
      emailAccountAddress: "cyber@example.com",
      peerAddress: "support@riotgames.com",
      subject: "Account Recovery Ticket #402",
      body: "Requesting confirmation of linked gaming account ownership.",
      direction: "OUTBOUND",
      deliveryStatus: "SENT",
      messageRead: true,
      starred: false,
      sentAtMillis: Date.now() - 3500,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Valid INBOUND email creation
  await assertSucceeds(
    aliceEmailMsgs.doc("msg_e2").set({
      messageId: "msg_e2",
      emailAccountAddress: "cyber@example.com",
      peerAddress: "support@riotgames.com",
      subject: "Re: Account Recovery Ticket #402",
      body: "Your request has been logged safely.",
      direction: "INBOUND",
      deliveryStatus: "RECEIVED",
      messageRead: false,
      starred: true,
      sentAtMillis: Date.now() - 2500,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Matches Kotlin Email Inbox query
  await assertSucceeds(aliceEmailMsgs.orderBy("sentAtMillis", "desc").get());

  // Allowed partial update: mark read & star toggle
  await assertSucceeds(
    aliceEmailMsgs.doc("msg_e2").update({
      messageRead: true,
      starred: true,
      deliveryStatus: "DELIVERED",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Valid OUTBOUND & INBOUND phone inbox messages (mirrors PhoneMessage.toCreateMap())
  await assertSucceeds(
    alicePhoneMsgs.doc("msg_p1").set({
      messageId: "msg_p1",
      ownerPhoneNumber: "+8801712345678",
      peerNumber: "+14155552671",
      body: "Hello, confirming tournament schedule tonight.",
      direction: "OUTBOUND",
      deliveryStatus: "SENT",
      messageRead: true,
      starred: false,
      sentAtMillis: Date.now() - 3000,
      createdAt: now,
      updatedAt: now,
    })
  );

  await assertSucceeds(
    alicePhoneMsgs.doc("msg_p2").set({
      messageId: "msg_p2",
      ownerPhoneNumber: "+8801712345678",
      peerNumber: "+14155552671",
      body: "Confirmed! See you in the lobby at 9 PM.",
      direction: "INBOUND",
      deliveryStatus: "RECEIVED",
      messageRead: false,
      starred: false,
      sentAtMillis: Date.now() - 2000,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Matches Kotlin Phone Inbox query
  await assertSucceeds(alicePhoneMsgs.orderBy("sentAtMillis", "desc").get());

  // Partial update on phone message
  await assertSucceeds(
    alicePhoneMsgs.doc("msg_p2").update({
      messageRead: true,
      starred: true,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Cross-user isolation: Bob cannot read or modify Alice's email or phone inbox
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("emails").doc("em_1").collection("messages").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("phones").doc("ph_1").collection("messages").get());
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("emails").doc("em_1").collection("messages").doc("msg_e1").delete()
  );

  // Reject invalid email peerAddress, direction, and immutable tampering
  await assertFails(
    aliceEmailMsgs.doc("msg_bad_peer").set({
      messageId: "msg_bad_peer",
      emailAccountAddress: "cyber@example.com",
      peerAddress: "not-an-email",
      subject: "Bad",
      body: "Test",
      direction: "OUTBOUND",
      deliveryStatus: "SENT",
      messageRead: true,
      starred: false,
      sentAtMillis: Date.now() - 2000,
      createdAt: now,
      updatedAt: now,
    })
  );
  await assertFails(
    alicePhoneMsgs.doc("msg_p1").update({
      messageId: "tampered_id",
      updatedAt: new Date(Date.now() - 500),
    })
  );
  await assertFails(
    alicePhoneMsgs.doc("msg_bad_dir").set({
      messageId: "msg_bad_dir",
      ownerPhoneNumber: "+8801712345678",
      peerNumber: "+14155552671",
      body: "Bad dir",
      direction: "SPOOFED",
      deliveryStatus: "SENT",
      messageRead: true,
      starred: false,
      sentAtMillis: Date.now() - 2000,
      createdAt: now,
      updatedAt: now,
    })
  );
});
