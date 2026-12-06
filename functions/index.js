const { onCall, onRequest, HttpsError } = require("firebase-functions/v2/https");
const { onSchedule } = require("firebase-functions/v2/scheduler");
const { defineSecret } = require("firebase-functions/params");
const admin = require("firebase-admin");
const { getFirestore, FieldValue } = require("firebase-admin/firestore");
const crypto = require("crypto");
const nodemailer = require("nodemailer");

admin.initializeApp();

const SMTP_HOST = defineSecret("SMTP_HOST");
const SMTP_USER = defineSecret("SMTP_USER");
const SMTP_PASS = defineSecret("SMTP_PASS");
const PHONE_HMAC_SECRET = defineSecret("PHONE_HMAC_SECRET");
const SMS_GATEWAY_WEBHOOK_URL = defineSecret("SMS_GATEWAY_WEBHOOK_URL");
const SMS_GATEWAY_AUTH_TOKEN = defineSecret("SMS_GATEWAY_AUTH_TOKEN");
const INBOUND_WEBHOOK_SECRET = defineSecret("INBOUND_WEBHOOK_SECRET");

const DEFAULT_DATABASE_ID = "ai-studio-android-neonvaul-ac413528-6658-462b-a090-6a9eaf2152b1";

function getDb(databaseId) {
  return getFirestore(admin.app(), databaseId || DEFAULT_DATABASE_ID);
}

function buildTransporter() {
  return nodemailer.createTransport({
    host: SMTP_HOST.value(),
    port: 465,
    secure: true,
    auth: {
      user: SMTP_USER.value(),
      pass: SMTP_PASS.value(),
    },
  });
}

async function computeAndSendReportForUser(db, uid, recipientEmail) {
  const userRef = db.collection("users").doc(uid);
  const startOfDay = new Date();
  startOfDay.setUTCHours(0, 0, 0, 0);
  const startMillis = startOfDay.getTime();

  const [txSnap, accSnap] = await Promise.all([
    userRef.collection("transactions").where("dateMillis", ">=", startMillis).get(),
    userRef.collection("accounts").get(),
  ]);

  let totalDeposits = 0;
  let totalWithdrawals = 0;
  let userProfit = 0;
  let userLoss = 0;

  txSnap.forEach((doc) => {
    const d = doc.data();
    const amt = Number(d.amount || 0);
    if (d.type === "DEPOSIT") totalDeposits += amt;
    if (d.type === "WITHDRAWAL") totalWithdrawals += amt;
    if (d.type === "PROFIT_ENTRY") userProfit += amt;
    if (d.type === "LOSS_ENTRY") userLoss += amt;
  });

  const netUserPnl = userProfit - userLoss;
  const activeAccounts = accSnap.docs.filter((d) => d.data().status === "ACTIVE").length;

  const textBody = [
    "NEON VAULT — Daily Financial Report",
    "====================================",
    `Date (UTC): ${startOfDay.toISOString().slice(0, 10)}`,
    `Total Deposits: $${totalDeposits.toFixed(2)}`,
    `Total Withdrawals: $${totalWithdrawals.toFixed(2)}`,
    `User-Entered Daily Profit/Loss: $${netUserPnl.toFixed(2)}`,
    `Total Transactions Today: ${txSnap.size}`,
    `Account Summary: ${accSnap.size} total accounts (${activeAccounts} ACTIVE)`,
    "",
    "Note: Recorded cash flow is tracked separately from user-entered Profit/Loss.",
  ].join("\n");

  const transporter = buildTransporter();
  await transporter.sendMail({
    from: `"NEON VAULT" <${SMTP_USER.value()}>`,
    to: recipientEmail,
    subject: `NEON VAULT Daily Financial Report (${startOfDay.toISOString().slice(0, 10)})`,
    text: textBody,
  });

  await userRef.collection("audit_logs").add({
    eventType: "DAILY_EMAIL_SENT",
    summary: `Server-side daily report sent to ${recipientEmail}`,
    severity: "INFO",
    createdAt: FieldValue.serverTimestamp(),
  });
}

/**
 * Callable function invoked from Android app to dispatch an immediate daily financial report email.
 */
exports.sendDailyFinancialReport = onCall(
  { secrets: [SMTP_HOST, SMTP_USER, SMTP_PASS] },
  async (request) => {
    if (!request.auth) {
      throw new HttpsError("unauthenticated", "Google Sign-In required.");
    }
    const uid = request.auth.uid;
    const recipientEmail = String(request.data?.recipientEmail || "").trim();
    const databaseId = String(request.data?.databaseId || DEFAULT_DATABASE_ID);

    if (!/^[^@\s]+@[^@\s]+\.[^@\s]+$/.test(recipientEmail)) {
      throw new HttpsError("invalid-argument", "Valid recipient email required.");
    }

    const db = getDb(databaseId);
    await computeAndSendReportForUser(db, uid, recipientEmail);
    return { message: `Daily financial report emailed to ${recipientEmail}.` };
  }
);

/**
 * Scheduled dispatcher checking opted-in users once per day.
 */
exports.scheduledDailyEmailReports = onSchedule(
  {
    schedule: "every 24 hours",
    secrets: [SMTP_HOST, SMTP_USER, SMTP_PASS],
  },
  async () => {
    const db = getDb(DEFAULT_DATABASE_ID);
    const snap = await db.collection("users").where("dailyReportEnabled", "==", true).get();
    for (const doc of snap.docs) {
      const data = doc.data();
      const email = data.reportEmail || data.email;
      if (email) {
        try {
          await computeAndSendReportForUser(db, doc.id, email);
        } catch (err) {
          console.error(`Failed report for ${doc.id}:`, err);
        }
      }
    }
  }
);

/**
 * Authoritative server-side phone verification confirmation using HMAC-SHA256 duplicate lock
 * and Firebase Auth verified phone_number validation.
 */
exports.verifyAndConfirmPhone = onCall(
  { secrets: [PHONE_HMAC_SECRET] },
  async (request) => {
    if (!request.auth) {
      throw new HttpsError("unauthenticated", "Authentication required.");
    }
    const uid = request.auth.uid;
    const phoneId = String(request.data?.phoneId || "");
    const normalizedNumber = String(request.data?.normalizedNumber || "");
    const databaseId = String(request.data?.databaseId || DEFAULT_DATABASE_ID);

    if (!/^[a-zA-Z0-9_\-]+$/.test(phoneId) || !/^\+[1-9][0-9]{6,14}$/.test(normalizedNumber)) {
      throw new HttpsError("invalid-argument", "Invalid phoneId or E.164 phone number.");
    }

    const userRecord = await admin.auth().getUser(uid);
    if (userRecord.phoneNumber !== normalizedNumber) {
      throw new HttpsError(
        "failed-precondition",
        "Firebase Auth phone ownership does not match this number."
      );
    }

    const hmacLockId = crypto
      .createHmac("sha256", PHONE_HMAC_SECRET.value())
      .update(`${uid}:${normalizedNumber}`)
      .digest("hex")
      .slice(0, 40);

    const db = getDb(databaseId);
    const userRef = db.collection("users").doc(uid);
    const phoneRef = userRef.collection("phones").doc(phoneId);
    const lockRef = userRef.collection("phone_locks").doc(hmacLockId);

    await db.runTransaction(async (tx) => {
      const lockSnap = await tx.get(lockRef);
      if (lockSnap.exists && lockSnap.data().phoneId !== phoneId) {
        throw new HttpsError("already-exists", "This phone number has already been added.");
      }
      tx.set(lockRef, { phoneId, createdAt: FieldValue.serverTimestamp() }, { merge: true });
      tx.update(phoneRef, {
        status: "VERIFIED",
        verificationMethod: "FIREBASE_PHONE_AUTH",
        verifiedAt: FieldValue.serverTimestamp(),
        updatedAt: FieldValue.serverTimestamp(),
      });
    });

    return { status: "VERIFIED", lockId: hmacLockId };
  }
);

function verifyWebhookSecret(req, expected) {
  const provided = req.get("x-vault-webhook-secret") || req.query?.secret;
  if (!provided || !expected) return false;
  const a = Buffer.from(String(provided), "utf8");
  const b = Buffer.from(String(expected), "utf8");
  return a.length === b.length && crypto.timingSafeEqual(a, b);
}

function normalizeE164Candidate(raw) {
  const trimmed = String(raw || "").trim();
  if (!trimmed) return "";
  const digits = trimmed.replace(/[^0-9]/g, "");
  if (digits.length < 7 || digits.length > 15) return trimmed;
  return `+${digits}`;
}

async function resolvePhoneRoute(db, uidInput, phoneIdInput, ownerPhoneInput) {
  let uid = String(uidInput || "").trim();
  let phoneId = String(phoneIdInput || "").trim();
  let ownerPhoneNumber = normalizeE164Candidate(ownerPhoneInput);

  if (/^[a-zA-Z0-9_\-]+$/.test(uid) && /^[a-zA-Z0-9_\-]+$/.test(phoneId)) {
    return { uid, phoneId, ownerPhoneNumber };
  }
  if (!/^\+[1-9][0-9]{6,14}$/.test(ownerPhoneNumber)) {
    return null;
  }

  if (/^[a-zA-Z0-9_\-]+$/.test(uid)) {
    const snap = await db
      .collection("users")
      .doc(uid)
      .collection("phones")
      .where("normalizedNumber", "==", ownerPhoneNumber)
      .limit(1)
      .get();
    if (!snap.empty) {
      return { uid, phoneId: snap.docs[0].id, ownerPhoneNumber };
    }
    return null;
  }

  try {
    const cgSnap = await db
      .collectionGroup("phones")
      .where("normalizedNumber", "==", ownerPhoneNumber)
      .limit(1)
      .get();
    if (!cgSnap.empty) {
      const doc = cgSnap.docs[0];
      const parentUser = doc.ref.parent.parent;
      if (parentUser) {
        return { uid: parentUser.id, phoneId: doc.id, ownerPhoneNumber };
      }
    }
  } catch (err) {
    // Fallback if COLLECTION_GROUP single-field index hasn't finished building yet
    const usersSnap = await db.collection("users").select().get();
    for (const userDoc of usersSnap.docs) {
      const snap = await userDoc.ref
        .collection("phones")
        .where("normalizedNumber", "==", ownerPhoneNumber)
        .limit(1)
        .get();
      if (!snap.empty) {
        return { uid: userDoc.id, phoneId: snap.docs[0].id, ownerPhoneNumber };
      }
    }
  }
  return null;
}

async function resolveEmailRoute(db, uidInput, emailIdInput, accountEmailInput) {
  const uid = String(uidInput || "").trim();
  const emailId = String(emailIdInput || "").trim();
  const emailAccountAddress = String(accountEmailInput || "").trim().toLowerCase();

  if (/^[a-zA-Z0-9_\-]+$/.test(uid) && /^[a-zA-Z0-9_\-]+$/.test(emailId)) {
    return { uid, emailId, emailAccountAddress };
  }
  if (!/^[^@\s]+@[^@\s]+\.[^@\s]+$/.test(emailAccountAddress)) {
    return null;
  }

  if (/^[a-zA-Z0-9_\-]+$/.test(uid)) {
    const snap = await db
      .collection("users")
      .doc(uid)
      .collection("emails")
      .where("emailAddress", "==", emailAccountAddress)
      .limit(1)
      .get();
    if (!snap.empty) {
      return { uid, emailId: snap.docs[0].id, emailAccountAddress };
    }
    return null;
  }

  try {
    const cgSnap = await db
      .collectionGroup("emails")
      .where("emailAddress", "==", emailAccountAddress)
      .limit(1)
      .get();
    if (!cgSnap.empty) {
      const doc = cgSnap.docs[0];
      const parentUser = doc.ref.parent.parent;
      if (parentUser) {
        return { uid: parentUser.id, emailId: doc.id, emailAccountAddress };
      }
    }
  } catch (err) {
    const usersSnap = await db.collection("users").select().get();
    for (const userDoc of usersSnap.docs) {
      const snap = await userDoc.ref
        .collection("emails")
        .where("emailAddress", "==", emailAccountAddress)
        .limit(1)
        .get();
      if (!snap.empty) {
        return { uid: userDoc.id, emailId: snap.docs[0].id, emailAccountAddress };
      }
    }
  }
  return null;
}

/**
 * Outbound Email Dispatcher + Inbox Delivery Confirmation.
 */
exports.sendVaultEmail = onCall(
  { secrets: [SMTP_HOST, SMTP_USER, SMTP_PASS] },
  async (request) => {
    if (!request.auth) {
      throw new HttpsError("unauthenticated", "Google Sign-In required.");
    }
    const uid = request.auth.uid;
    const emailId = String(request.data?.emailId || "").trim();
    const messageId = String(request.data?.messageId || "").trim();
    const senderEmail = String(request.data?.senderEmail || "").trim().toLowerCase();
    const recipientEmail = String(request.data?.recipientEmail || "").trim().toLowerCase();
    const subject = String(request.data?.subject || "").trim().slice(0, 200);
    const body = String(request.data?.body || "").trim().slice(0, 20000);
    const databaseId = String(request.data?.databaseId || DEFAULT_DATABASE_ID);

    if (!/^[a-zA-Z0-9_\-]+$/.test(emailId) || !/^[a-zA-Z0-9_\-]+$/.test(messageId)) {
      throw new HttpsError("invalid-argument", "Invalid emailId or messageId.");
    }
    if (!/^[^@\s]+@[^@\s]+\.[^@\s]+$/.test(recipientEmail) || !body) {
      throw new HttpsError("invalid-argument", "Valid recipient and body required.");
    }

    const db = getDb(databaseId);
    const msgRef = db
      .collection("users")
      .doc(uid)
      .collection("emails")
      .doc(emailId)
      .collection("messages")
      .doc(messageId);

    try {
      const transporter = buildTransporter();
      await transporter.sendMail({
        from: `"NEON VAULT" <${SMTP_USER.value()}>`,
        replyTo: /^[^@\s]+@[^@\s]+\.[^@\s]+$/.test(senderEmail) ? senderEmail : undefined,
        to: recipientEmail,
        subject: subject || "(No Subject)",
        text: body,
      });

      await msgRef.set(
        {
          deliveryStatus: "DELIVERED",
          updatedAt: FieldValue.serverTimestamp(),
        },
        { merge: true }
      );
      return { status: "DELIVERED" };
    } catch (err) {
      await msgRef.set(
        {
          deliveryStatus: "FAILED",
          updatedAt: FieldValue.serverTimestamp(),
        },
        { merge: true }
      );
      throw new HttpsError("internal", err?.message || "SMTP send failed.");
    }
  }
);

/**
 * Outbound SMS Dispatcher via configurable HTTPS SMS Gateway + Persistent Archive Status Update.
 */
exports.sendVaultSms = onCall(
  { secrets: [SMS_GATEWAY_WEBHOOK_URL, SMS_GATEWAY_AUTH_TOKEN] },
  async (request) => {
    if (!request.auth) {
      throw new HttpsError("unauthenticated", "Google Sign-In required.");
    }
    const uid = request.auth.uid;
    const phoneId = String(request.data?.phoneId || "").trim();
    const messageId = String(request.data?.messageId || "").trim();
    const fromNumber = String(request.data?.fromNumber || "").trim();
    const toNumber = String(request.data?.toNumber || "").trim();
    const body = String(request.data?.body || "").trim().slice(0, 2000);
    const databaseId = String(request.data?.databaseId || DEFAULT_DATABASE_ID);

    if (!/^[a-zA-Z0-9_\-]+$/.test(phoneId) || !/^[a-zA-Z0-9_\-]+$/.test(messageId)) {
      throw new HttpsError("invalid-argument", "Invalid phoneId or messageId.");
    }
    if (!toNumber || !body) {
      throw new HttpsError("invalid-argument", "Recipient number and body required.");
    }

    const gatewayUrl = SMS_GATEWAY_WEBHOOK_URL.value();
    if (!gatewayUrl) {
      throw new HttpsError("failed-precondition", "SMS_GATEWAY_WEBHOOK_URL is not configured.");
    }

    const db = getDb(databaseId);
    const msgRef = db
      .collection("users")
      .doc(uid)
      .collection("phones")
      .doc(phoneId)
      .collection("messages")
      .doc(messageId);

    const resp = await fetch(gatewayUrl, {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        Authorization: `Bearer ${SMS_GATEWAY_AUTH_TOKEN.value() || ""}`,
      },
      body: JSON.stringify({ uid, phoneId, messageId, from: fromNumber, to: toNumber, body }),
    });

    if (!resp.ok) {
      await msgRef.set(
        { deliveryStatus: "FAILED", updatedAt: FieldValue.serverTimestamp() },
        { merge: true }
      );
      throw new HttpsError("internal", `SMS Gateway returned ${resp.status}`);
    }

    await msgRef.set(
      { deliveryStatus: "DELIVERED", updatedAt: FieldValue.serverTimestamp() },
      { merge: true }
    );
    return { status: "DELIVERED" };
  }
);

/**
 * Inbound Email Webhook (e.g. SendGrid Inbound Parse / Mailgun / Postmark)
 * Persists received emails permanently into users/{uid}/emails/{emailId}/messages.
 */
exports.receiveVaultEmailWebhook = onRequest(
  { secrets: [INBOUND_WEBHOOK_SECRET] },
  async (req, res) => {
    if (req.method !== "POST") {
      res.status(405).json({ error: "Method not allowed" });
      return;
    }
    if (!verifyWebhookSecret(req, INBOUND_WEBHOOK_SECRET.value())) {
      res.status(401).json({ error: "Unauthorized webhook signature" });
      return;
    }

    const payload = req.body || {};
    const emailAccountInput = payload.emailAccountAddress || payload.to || payload.To || "";
    const peerAddress = String(payload.peerAddress || payload.from || payload.From || "").trim().toLowerCase();
    const subject = String(payload.subject || payload.Subject || "(No Subject)").trim().slice(0, 200);
    const body = String(payload.body || payload.text || payload.TextBody || "").trim().slice(0, 20000);
    const databaseId = String(payload.databaseId || req.query?.databaseId || DEFAULT_DATABASE_ID);

    if (!/^[^@\s]+@[^@\s]+\.[^@\s]+$/.test(peerAddress) || !body) {
      res.status(400).json({ error: "Invalid inbound email payload" });
      return;
    }

    const db = getDb(databaseId);
    const route = await resolveEmailRoute(db, payload.uid, payload.emailId, emailAccountInput);
    if (!route) {
      res.status(404).json({ error: "No saved vault email inbox matched recipient" });
      return;
    }

    const col = db.collection("users").doc(route.uid).collection("emails").doc(route.emailId).collection("messages");
    const docRef = col.doc();
    const now = FieldValue.serverTimestamp();

    await docRef.set({
      messageId: docRef.id,
      emailAccountAddress: route.emailAccountAddress,
      peerAddress,
      subject,
      body,
      direction: "INBOUND",
      deliveryStatus: "RECEIVED",
      messageRead: false,
      starred: false,
      sentAtMillis: Number(payload.sentAtMillis || Date.now()),
      createdAt: now,
      updatedAt: now,
    });

    res.status(200).json({ saved: true, messageId: docRef.id, emailId: route.emailId });
  }
);

/**
 * Inbound Phone/SMS Webhook (e.g. Twilio / Vonage / automated gateway forwarding)
 * Supports standard To/From/Body payloads and automatically resolves saved vault numbers in <1s.
 */
exports.receiveVaultSmsWebhook = onRequest(
  { secrets: [INBOUND_WEBHOOK_SECRET] },
  async (req, res) => {
    if (req.method !== "POST") {
      res.status(405).json({ error: "Method not allowed" });
      return;
    }
    if (!verifyWebhookSecret(req, INBOUND_WEBHOOK_SECRET.value())) {
      res.status(401).json({ error: "Unauthorized webhook signature" });
      return;
    }

    const payload = req.body || {};
    const ownerPhoneInput = payload.ownerPhoneNumber || payload.to || payload.To || "";
    const peerNumber = String(payload.peerNumber || payload.from || payload.From || "").trim().slice(0, 24);
    const body = String(payload.body || payload.Body || payload.text || payload.message || "").trim().slice(0, 2000);
    const databaseId = String(payload.databaseId || req.query?.databaseId || DEFAULT_DATABASE_ID);

    if (peerNumber.length < 4 || !body) {
      res.status(400).json({ error: "Invalid inbound SMS payload" });
      return;
    }

    const db = getDb(databaseId);
    const route = await resolvePhoneRoute(db, payload.uid, payload.phoneId, ownerPhoneInput);
    if (!route) {
      res.status(404).json({ error: "No saved vault phone number matched destination" });
      return;
    }

    const col = db.collection("users").doc(route.uid).collection("phones").doc(route.phoneId).collection("messages");
    const docRef = col.doc();
    const now = FieldValue.serverTimestamp();

    await docRef.set({
      messageId: docRef.id,
      ownerPhoneNumber: route.ownerPhoneNumber,
      peerNumber,
      body,
      direction: "INBOUND",
      deliveryStatus: "RECEIVED",
      messageRead: false,
      starred: false,
      sentAtMillis: Number(payload.sentAtMillis || Date.now()),
      createdAt: now,
      updatedAt: now,
    });

    res.status(200).json({ saved: true, messageId: docRef.id, phoneId: route.phoneId });
  }
);
