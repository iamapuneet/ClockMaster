# Web Dashboard Implementation Guide (`web_implmnet`)

This folder documents everything required to build the companion **Web Dashboard** for **Clock (`com.digital.clock`)** so it connects seamlessly with the native Android app's Firebase & Google Drive data.

---

## 1. Recommended Web Stack
- **Framework**: Next.js (App Router) or React + Vite + TypeScript
- **UI**: Tailwind CSS + shadcn/ui + Recharts (for 7-day & monthly usage charts)
- **Backend / Realtime**: Firebase Web SDK v11+ (`firebase/app`, `firebase/auth`, `firebase/firestore`)
- **Push / Remote Commands**: Firebase Cloud Functions (Node.js + `firebase-admin`) to send high-priority FCM data messages

---

## 2. Firebase Project & Authentication
1. Use the **same Firebase project** as `app/google-services.json` (`com.digital.clock`).
2. Enable **Anonymous Auth** and **Google Sign-In** in Firebase Console.
3. For device pairing on the web:
   - Either sign in with the same Google account linked on the phone, or
   - Pair via a one-time device link code / QR code that maps the Android `uid` + `deviceId`.

---

## 3. Firestore Data Schema (Match Android App)

### User Document
- `users/{uid}`
  - `fcmToken`: `string`
  - `updatedAt`: `timestamp`

### Device Document
- `users/{uid}/devices/{deviceId}`
  - `deviceId`: `string`
  - `model`: `string`
  - `manufacturer`: `string`
  - `todayKey`: `string` (`yyyy-MM-dd`)
  - `syncedAppsCount`: `number`
  - `lastSyncAtMs`: `number`
  - `lastSyncAt`: `timestamp`
  - `fcmToken`: `string`

### Subcollections to Display on Web
- `users/{uid}/devices/{deviceId}/usage_summaries/{dateKey_pkg}`
  - `dateKey`, `packageName`, `displayName`, `totalUsageSeconds`, `sessionCount`, `isBrowser`, `lastUsedEpochMs`
- `users/{uid}/devices/{deviceId}/browser_visits/{id}`
  - `dateKey`, `browserPackage`, `browserName`, `url`, `domain`, `pageTitle`, `visitedAtMs`
- `users/{uid}/devices/{deviceId}/notifications/{id}`
  - `packageName`, `appName`, `title`, `text`, `postedAtMs`
- `users/{uid}/devices/{deviceId}/shortform_sessions/{id}`
  - `feedType` (`SHORTS` / `REELS`), `durationMs`, `observedScrolls`, `contentTransitions`, `dateKey`
- `users/{uid}/devices/{deviceId}/audit_logs/{id}`
  - `title`, `detail`, `severity`, `category`, `createdAtEpochMs`

### Dynamic Browser Rules Config (Optional Remote Update)
- `app_config/browser_rules`
  ```json
  {
    "viewIds": {
      "com.android.chrome": ["com.android.chrome:id/url_bar"],
      "com.brave.browser": ["com.brave.browser:id/url_bar"]
    },
    "displayNames": {
      "com.android.chrome": "Chrome",
      "com.brave.browser": "Brave"
    }
  }
  ```
  - The Android `BrowserUrlAccessibilityService.saveDynamicRules(...)` can persist this JSON directly so newly released browsers work without an APK update.

---

## 4. Web Pages & Features to Implement

1. **Login / Device Selector (`/login`, `/devices`)**
   - List enrolled devices, online/offline status (`lastSyncAtMs` within 15 min), battery %, and model info.
2. **Overview Dashboard (`/dashboard`)**
   - KPI cards: Today's Screen Time, Apps Recorded, Browser Time, Sync Status.
   - 7-Day Activity Trend bar chart + Top Apps table.
3. **App & Browser Usage (`/usage`, `/browsers`)**
   - Searchable per-app usage table, Browser-only filter, and Visited URLs timeline with domain grouping.
4. **Short-Form Wellbeing (`/wellbeing`)**
   - YouTube Shorts vs Instagram Reels breakdown + remote limit configuration.
5. **Activity History & Notifications (`/history`)**
   - Sessions, Audit Logs, Deletion/Uninstall alerts, and Notification log viewer.
6. **Remote Actions (Cloud Function → FCM)**
   - **"Sync Now"** button → sends FCM `{ data: { command: "sync_now" } }` to `device.fcmToken`.
   - **"Refresh Location"** button → sends FCM `{ data: { command: "capture_location" } }`.
7. **Reports & JSON Export (`/reports`)**
   - Daily / Weekly / Monthly analytics + CSV/JSON download.

---

## 5. Firestore Security Rules Checklist
- Restrict `users/{uid}/**` so `request.auth != null && request.auth.uid == uid`.
- Restrict `app_config/browser_rules` to read-only for authenticated users and admin-only for writes.
