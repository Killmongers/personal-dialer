# Personal Dialer (Phone)

A standalone, lightweight Android dialer and calling app (`com.swastik.dialer`) built with **Kotlin** and **Material 3 Views**, styled after Google Phone with full system `InCallService` support for placing, receiving, and ringing calls.

> Completely offline and standalone — no backend servers, analytics, or external network permissions required.

## Features

- **Swipeable Tabs (`ViewPager2` + `BottomNavigationView`)**
  - **Favorites**: Starred contacts grid, falling back automatically to your most frequently contacted / recently called contacts.
  - **Recents**: Call history with `All` and `Missed` filter chips, call direction icons, SIM slot labels, durations, and quick call/action triggers.
  - **Contacts**: Searchable contacts list with one-tap favorite toggle and `Create new contact` shortcut.
- **Google Phone-style Search**
  - Live T9 and text search across saved contacts and unsaved recent call numbers (`DialerUiLogic`, `T9DialMatcher`).
  - Dimmed backdrop scrim when active, hidden bottom bar/FAB to maximize keyboard space, and single-press Back dismissal (`SearchEditText`).
- **Slide-up Dialpad**
  - Live T9 matching list above the keypad, DTMF keypad tones, long-press `0` for `+`, dual-SIM switcher badge, and caller action bottom sheet (Call, SIM 1/SIM 2, SMS, View/Add Contact, Copy number, Delete recent entry).
- **Full Telecom & In-Call Screen (`InCallService`)**
  - Registers for `RoleManager.ROLE_DIALER` (`android.telecom.InCallService` with `IN_CALL_SERVICE_UI` and `IN_CALL_SERVICE_RINGING`).
  - Custom incoming & active call UI (`InCallActivity`) with lock-screen wake, Answer/Decline, Silence Ringer (on-screen button and hardware volume keys), Mute, Audio Route switching (Earpiece / Speaker / Bluetooth), Hold, Swap, and in-call DTMF keypad.
  - Respects Android ringer modes (`Normal`, `Vibrate`, `Silent` via `CallAlertPolicy`), custom ringtone selection, vibration toggle, and full-screen intent setup in `DialerSettingsActivity`.
  - Rich `CallStyle` incoming notifications, ongoing call chronometer notifications, and missed call notifications with **Call back**.

## Project Structure

```text
app/src/
├── main/
│   ├── AndroidManifest.xml
│   ├── java/com/swastik/dialer/
│   │   ├── PhoneDialerApp.kt
│   │   ├── core/        # Pure JVM formatting, T9 matcher, call models, alert policy & UI logic
│   │   ├── data/        # Device contacts, call log & SIM accounts repository
│   │   ├── telecom/     # InCallService, PersonalCallController, CallRinger, notifications, prefs
│   │   └── ui/          # MainActivity, fragments, adapters, dialpad, InCallActivity, settings
│   └── res/             # Material 3 DayNight themes, layouts, vector drawables
└── test/java/com/swastik/dialer/core/
    ├── CallAlertPolicyTest.kt
    ├── DialerUiLogicTest.kt
    ├── PhoneFormatterTest.kt
    └── T9DialMatcherTest.kt
```

## Tech Stack

- **Language:** Kotlin (`2.2.21`)
- **UI:** Material Components (`1.13.0`), ViewBinding, `ViewPager2`, `FragmentStateAdapter`
- **Build:** Android Gradle Plugin `9.2.1`, Gradle `9.4.1`, `minSdk 24`, `compileSdk 36`, `targetSdk 36`
- **Release Optimization:** R8 code & resource shrinking enabled (`~1.8 MB` release APK)

## Building & Testing

1. Ensure `ANDROID_HOME` is configured (or create a local `local.properties` with `sdk.dir=/path/to/Android/Sdk`).
2. Run unit tests:
   ```bash
   ./gradlew testDebugUnitTest
   ```
3. Build APKs:
   ```bash
   ./gradlew assembleDebug
   ./gradlew assembleRelease
   ```
4. Install on a connected Android device via ADB:
   ```bash
   adb install -r app/build/outputs/apk/release/app-release.apk
   ```

> **Note:** Release builds in [app/build.gradle.kts](app/build.gradle.kts) currently use the `debug` signing config for convenient sideloading. Configure your own release keystore before publishing to Play Store.
