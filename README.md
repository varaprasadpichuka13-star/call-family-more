# Close — Phase 1

Stay close. Stay safe.

Native Android app for the Sarvam Year-End Hackathon **Call Family More** track. No account, backend, Sarvam API, API key, or API credit is used.

## Run locally

1. Install Android Studio with Android SDK 36 and JDK 17 or newer.
2. Open this folder as an Android Studio project. Let Gradle sync.
3. Select an Android device or emulator running Android 8.0 (API 26) or newer.
4. Run the `app` configuration. On Windows, alternatively run `.\gradlew.bat :app:assembleDebug` and install `app/build/outputs/apk/debug/app-debug.apk`.

The first launch starts onboarding. The only runtime permission is the microphone, requested when recording or during guided setup. Contact selection uses Android's picker. Call buttons open the phone dialer and do not place a call automatically.

## Interactive browser preview

Run `node preview/server.cjs` from the project root and open [Close](http://127.0.0.1:4189/) in Codex. If it is already running, open the link directly. Use Restart to reset the preview and replay the splash. Escape goes back during setup or returns to Home from another tab.

The preview mirrors the Android screens in a responsive mobile viewport. Permissions, contacts, calls, recording, import, playback and sharing are simulated. Preview data lasts only until reload. Use the Android APK to test device features.

## Structure

- `app/ui/Design.kt`: reusable dark palette, type, panels, buttons, and text fields.
- `core/data/LocalStore.kt`: private device storage for preferences and Voice Jar files.
- `core/data/MosamService.kt`: separate analysis interface and explicitly simulated implementation.
- `core/media/AudioController.kt`: platform audio record and playback lifecycle.
- `app/MainActivity.kt`: Compose onboarding, navigation, screens, and interaction state.

DM Sans, Lora and Noto Sans Telugu are bundled under SIL OFL 1.1. See [mobile design decisions](MOBILE_DESIGN.md).

## Phase 1 boundaries

Mosam Check always shows a cautious simulated warning; it never verifies safety. Voice input records a temporary sample and then discards it. The voice assistant is an in-app interaction preview. Speech recognition, Telugu speech playback, text insertion, and a system-wide floating control across compatible apps are for later phases. The floating button setting saves a preference only. The language setting saves a preference; complete screen translation is pending.

Voice Jar records and imports audio into private local storage. Share exports one chosen recording through Android's share sheet. Uninstalling or clearing app data removes private recordings.

