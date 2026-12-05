# BusyShield

**BusyShield** is a native Android application built with **Kotlin**, **Jetpack Compose**, **`CallScreeningService`**, **`SmsManager`**, and **Firebase AI Logic (Gemini)**.

When **Busy Mode** is active, BusyShield automatically declines incoming calls from non-VIP numbers and sends a short, polite, AI-generated SMS auto-reply explaining why you're busy, when you'll be free, and asking what the call is about.

---

## Features

- **One-Tap Busy Mode Toggle**: Enable or disable call screening instantly from the main dashboard.
- **Automatic Call Screening (`CallScreeningService`)**:
  - Declines incoming calls from non-VIP numbers when Busy Mode is enabled.
  - Lets calls from your **VIP Allowlist** ring through normally (with normalized phone number matching across formatting and country codes).
- **Gemini AI SMS Auto-Replies**:
  - Uses **Firebase AI Logic** (`gemini-3.8-flash`) with **Firebase App Check** to draft concise, polite SMS replies (< 160 chars) tailored to your current busy reason and free time.
  - Includes an offline fallback template so callers still receive a clear reply if the device has no network connection during a call.
- **Gemini Auto-Reply Studio**: Test and preview live Gemini-generated SMS messages directly inside the app before activating Busy Mode.
- **VIP Allowlist**: Add VIP contacts manually or via the zero-permission system Contact Picker (`ACTION_PICK`).
- **Screened Call Log & Alerts**: View recently declined calls, VIP pass-throughs, and the exact SMS reply sent, with optional call-screened notifications.
- **Durable Local Persistence**: Busy state, reason, free time, VIP list, and call logs are persisted via **Jetpack DataStore Preferences**.

---

## Architecture & Key Files

```text
app/src/main/java/com/example/
├── MainActivity.kt                      # Entry point; initializes App Check & Compose UI
├── ai/
│   ├── AppCheckInit.kt                  # Firebase App Check setup (Debug + Release reCAPTCHA)
│   └── GeminiAutoReplyClient.kt         # Lazy Gemini 3.8 Flash client & offline fallback
├── data/
│   └── BusyModeManager.kt               # DataStore persistence, VIP matching & call logs
├── service/
│   ├── BusyCallScreeningService.kt      # Android CallScreeningService implementation
│   └── SmsSender.kt                     # SmsManager wrapper (single & multipart SMS)
└── ui/
    ├── BusyShieldViewModel.kt           # StateFlow management & permission status checks
    ├── BusyShieldScreen.kt              # Adaptive Material 3 screen & permission launchers
    ├── BusyShieldCards.kt               # Modular Compose UI cards
    └── theme/                           # Material 3 theme, colors, and bundled typography
```

---

## Permissions & System Roles

Declared in `app/src/main/AndroidManifest.xml`:

- `android.permission.INTERNET` & `android.permission.ACCESS_NETWORK_STATE` — Required for Firebase AI Logic requests.
- `android.permission.SEND_SMS` — Runtime permission used by `SmsSender` (`SmsManager`) to send auto-reply texts.
- `android.permission.POST_NOTIFICATIONS` — Optional runtime permission (Android 13+) for local alerts when a call is screened.
- `android.permission.BIND_SCREENING_SERVICE` — Binds `BusyCallScreeningService` to the Android Telecom framework (`RoleManager.ROLE_CALL_SCREENING` on Android 10+).

---

## Tech Stack

- **Language**: Kotlin
- **UI**: Jetpack Compose + Material Design 3 + Window Size adaptive layout
- **AI**: Firebase AI Logic (`com.google.firebase:firebase-ai`) + Firebase App Check
- **Persistence**: Jetpack DataStore Preferences
- **Concurrency**: Kotlin Coroutines & Flow
- **Testing**: JUnit 4, Kotlinx Coroutines Test, Robolectric

---

## Getting Started

### Prerequisites
- Android Studio (Ladybug or newer) / Android SDK 36 (`minSdk = 24`, `targetSdk = 36`)
- JDK 11+
- A Firebase project with **Firebase AI Logic** and **App Check** configured (`app/google-services.json` and `recaptcha_site_key` in `app/src/main/res/values/`)

### Build & Run
1. Open the project in Android Studio or build from the command line:
   ```bash
   ./gradlew assembleDebug
   ```
2. Install on a physical Android device (recommended for testing live cellular calls and SMS) or emulator.
3. On first launch, tap the **System Permissions** cards in the app to:
   - Grant the **Call Screening Role** (sets BusyShield as your Call Screening app)
   - Allow **SMS Auto-Reply** (`SEND_SMS`)
   - Optionally enable **Call Alerts** (`POST_NOTIFICATIONS`)

### Run Unit Tests
```bash
./gradlew :app:testDebugUnitTest
```
