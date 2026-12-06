# NEON VAULT — RGB Gaming Account, Phone, Email & Financial Manager

Production Android application built with Kotlin, Jetpack Compose, Material 3, Firebase, Android Keystore AES-256-GCM encryption, Room encrypted local cache, and WorkManager.

## Features Implemented
- **RGB Gaming Neon UI**: Animated RGB borders, dynamic cyan/purple/pink/blue ambient canvas, glassmorphism cards, animated money counter, custom bottom navigation bar (`NavigationRail` on wide tablets/foldables), and bundled `Orbitron`, `Space Grotesk`, and `JetBrains Mono` typography.
- **Security & Auth**:
  - Google Sign-In via Jetpack `CredentialManager` (`GetSignInWithGoogleOption` + startup `GetGoogleIdOption`).
  - 4–8 digit PIN setup/lock with PBKDF2-HMAC-SHA256 hashing, AES-256-GCM encrypted Keystore storage, exponential login attempt throttling, and optional `BiometricPrompt` unlock.
  - Zero third-party OTPs, Google auth codes, or recovery secrets stored anywhere.
- **14 Complete Screens**: Splash, Google Login, Email Login, PIN Setup/Lock, Dashboard, Account Manager, Email Manager, Unlimited Paginated Phone Manager, Financial Tracker, Transaction History, Reports, Cloud Backup, Settings, and Security Center.
- **Unlimited Duplicate-Proof Phone Number Manager**:
  - E.164 normalization, 17+ country dial codes with flags, masked number display, cursor-based Firestore pagination (`limit(25)` + `startAfter`), and `AggregateSource.SERVER` count dashboard stats.
  - Deterministic hashed lock (`users/{uid}/phone_locks/{lockId}`) enforced inside atomic Firestore transactions to reject concurrent duplicate registrations (`"This phone number has already been added."`).
  - Legitimate Firebase Phone Auth OTP workflow with a 60-second (1-minute) delivery/verification window, `ForceResendingToken` fast retry, live countdown timer, and one-time verification policy (metadata edits preserve `VERIFIED`; number changes reset status).
  - Hardened `firestore.rules` preventing any client from setting `VERIFIED` without a matching Firebase Auth `phone_number` token claim.
- **Financial Tracker & Daily Email Reports**:
  - Separates recorded Cash Flow (Deposits, Withdrawals, Income, Expenses) from User-Entered Verified Profit/Loss.
  - Monthly/Yearly reporting, CSV/JSON Storage Access Framework export, and Cloud Function daily email report dispatch.
- **Encrypted Backup & Retention**:
  - AES-256-GCM encrypted local backup files + Firebase Cloud Storage upload + SHA-256 integrity verification + safe restore that never blindly trusts `VERIFIED` phone states.
  - WorkManager periodic background backup & daily report scheduling.

## Firebase Setup & Console Configuration
`app/google-services.json`, `app/src/main/res/values/firebase_applet_config.xml`, and `firestore.rules` are pre-provisioned for Google Sign-In and Cloud Firestore. To enable optional Firebase services in the Firebase Console:
1. **Phone Authentication**: Firebase Console → Authentication → Sign-in method → Enable **Phone** (required for live SMS OTP delivery).
2. **Email/Password Auth (Optional)**: Firebase Console → Authentication → Sign-in method → Enable **Email/Password**.
3. **Firebase Cloud Storage**: Firebase Console → Storage → Create default bucket (required for remote binary upload of `.nvenc` encrypted backup files; local encrypted backups work out-of-the-box).
4. **Firebase Cloud Functions (`/functions`)**:
   ```bash
   cd functions && npm install
   firebase functions:secrets:set SMTP_HOST
   firebase functions:secrets:set SMTP_USER
   firebase functions:secrets:set SMTP_PASS
   firebase functions:secrets:set PHONE_HMAC_SECRET
   firebase functions:secrets:set SMS_GATEWAY_WEBHOOK_URL
   firebase functions:secrets:set SMS_GATEWAY_AUTH_TOKEN
   firebase functions:secrets:set INBOUND_WEBHOOK_SECRET
   firebase deploy --only functions,firestore:rules
   ```
   - `sendVaultEmail` / `receiveVaultEmailWebhook`: Send & permanently archive incoming/outgoing mail per Email ID in `users/{uid}/emails/{emailId}/messages` (with automatic recipient lookup when `To` is passed).
   - `sendVaultSms` / `receiveVaultSmsWebhook`: Send & permanently archive incoming/outgoing SMS per Phone ID in `users/{uid}/phones/{phoneId}/messages` (supports standard `To`/`From`/`Body` gateway forwarding with automatic E.164 lookup for <1m inbox arrival, plus device SMS `ACTION_SENDTO` fallback and no restricted SMS permissions).

## Build & Test Instructions
- **Run Firestore Rules Emulator Tests**:
  ```bash
  FIRESTORE_EMULATOR_HOST="127.0.0.1:8085" node --test firestore.test.js
  ```
- **Run Android Unit & Robolectric Tests**:
  ```bash
  gradle :app:testDebugUnitTest
  ```
- **Build Debug APK**:
  ```bash
  gradle :app:assembleDebug
  ```
- **Build Release APK / App Bundle**:
  Configure upload keystore environment variables (`KEYSTORE_PATH`, `STORE_PASSWORD`, `KEY_PASSWORD`), then run:
  ```bash
  gradle :app:assembleRelease
  gradle :app:bundleRelease
  ```
