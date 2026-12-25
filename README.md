# Close

**Stay close. Stay safe.**

**Hackathon track** · Call Family More

## Why Close

A family check-in can be as simple as hearing “Have you eaten?” Yet typing a Telugu message, finding the right contact, or deciding what to do with a suspicious request can add friction. Close gives families one place to speak a message, reach a trusted person, and keep a voice worth hearing again.

## What Close does

| Feature | In the Android app |
| --- | --- |
| Voice Assistant | Record a short Telugu clip and review the transcript beside a suggested cleanup in gateway mode. Play Telugu text aloud and stop playback at any point. |
| Mosam Check | Paste a suspicious message or describe it aloud. Get a cautious warning and shortcuts to the trusted family contact and India's 1930 cyber fraud helpline. [National Cyber Crime Reporting Portal](https://cybercrime.gov.in/). |
| Voice Jar | Record or import a memory, play it back, rename it, share a selected file, or delete it. In gateway mode, request a title for a short in-app recording from the rename dialog. |

The app starts in preview mode. Local recording, Voice Jar, and the Android dialer work in that mode. Voice Assistant processing and Mosam Check analysis use simulations. Settings → Voice services switches to an authenticated gateway for the current app session.

## Sarvam integration status

| Product | Model and REST endpoint | Status |
| --- | --- | --- |
| Saaras STT | `saaras:v4` · `POST /speech-to-text` | Android AAC/M4A recording → Telugu (`te-IN`) transcription. Format, size and duration checked on device and gateway. Mock HTTP tested. |
| Bulbul TTS | `bulbul:v3` · `POST /text-to-speech` | Telugu WAV synthesis, base64 decoding on the gateway and cancellable playback in Android. Mock HTTP tested. |
| Sarvam LLM | `sarvam-105b` · `POST /v2/chat/completions` | Telugu message cleanup, warning-sign categories, and transcript-based title suggestions. Mock HTTP tested. |

Live provider verification and gateway deployment are pending. Development and regression testing consumed **0 Sarvam credits**.

Official contracts · [Saaras REST](https://docs.sarvam.ai/api/api-guides-tutorials/speech-to-text/rest-api) · [Bulbul REST](https://docs.sarvam.ai/api-reference/text-to-speech/convert) · [Chat Completions V2](https://docs.sarvam.ai/api-reference/chat/chat-completions-v2)

## Architecture and data flow

```mermaid
flowchart LR
    App["Close · Android / Jetpack Compose"]
    Local["Private device storage · trusted contact and Voice Jar"]
    Dialer["Android dialer · trusted family or 1930"]
    Mock["Preview mode · local simulations"]
    Gateway["HTTPS gateway · session auth, validation and request limits"]
    STT["Saaras · AAC → Telugu transcript"]
    LLM["Sarvam 105B · cleanup, flags or title"]
    TTS["Bulbul · Telugu text → WAV"]
    App <--> Local
    App --> Dialer
    App <--> Mock
    App <-->|"Selected audio or text / results"| Gateway
    Gateway <--> STT
    Gateway <--> LLM
    Gateway <--> TTS
```

Voice Assistant and voice-based Mosam Check send the clip for transcription, then send the transcript for the selected text operation. The gateway returns only the fields the app needs. Close maps Mosam flags to fixed, cautious Telugu copy. Voice Jar stores the original recording locally and saves a suggested title only after the user taps **Save**.

## Technology stack

- Kotlin and Jetpack Compose with Material 3
- Android MediaRecorder, MediaExtractor, MediaPlayer, FileProvider and system dialer
- Gradle, Android SDK 36 and JDK 17 or newer
- Node.js 22 and ffprobe for the gateway, with Node's built-in HTTP regression tests
- HTML, CSS and JavaScript for the local browser preview

## Screenshots

Native Android screenshots in preview mode.

| Home | Mosam Check | Voice Jar |
| --- | --- | --- |
| ![Home on Android](docs/screenshots/home.png) | ![Mosam Check on Android](docs/screenshots/mosam.png) | ![Voice Jar on Android](docs/screenshots/voice-jar.png) |

## Installation

1. Install Android Studio with Android SDK 36 and JDK 17 or newer.
2. Clone this repository and open it in Android Studio. Let Gradle sync.
3. Select an Android device or emulator running Android 8.0 (API 26) or newer and run the `app` configuration.
4. To install a build yourself, run `adb install -r app/build/outputs/apk/debug/app-debug.apk` with your test device connected.

## Local development

```powershell
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest
node --test gateway/sarvam.test.mjs
node preview/server.cjs
```

On macOS or Linux, use `./gradlew`. The browser preview opens at [localhost:4189](http://127.0.0.1:4189/). It simulates device actions and resets on reload. Use the Android app to test recording, contacts, calls and Voice Jar playback.

## API configuration

Preview mode and the mocked tests run without credentials. For an authorized live test, the gateway operator needs Node.js 22, `ffprobe` on the server path and an HTTPS reverse proxy forwarding to `127.0.0.1:8787`.

1. Inject `SARVAM_API_KEY` through the server's secret manager or private service environment.
2. Generate a separate temporary session for each tester with `crypto.randomBytes(32).toString("hex")`. Set `CLOSE_SESSIONS_JSON` to a JSON array of objects with `token` and `expiresAt`. Use a future Unix time in milliseconds for `expiresAt`.
3. Set `CLOSE_ENABLE_LIVE=true` only when real provider usage is authorized. Start the process with `node gateway/server.mjs`.
4. Configure the HTTPS proxy to keep authorization headers, audio and message bodies out of logs. Share the HTTPS origin and individual session privately. In Android, open **Settings → Voice services → Use gateway** and enter those values.
5. Use **Use preview mode** to disconnect. The app holds the gateway session in memory for the current app session. The Sarvam key stays on the server.

The gateway bounds input size and duration, applies a 25-second provider timeout and limits requests to 12 attempts per minute per session, one in-flight request per session, four in-flight requests overall and 100 provider calls per process. Run a single instance for this pilot. Counters reset on restart. Use shared quotas and an account-based session issuer before scaling to multiple instances.

## Judge testing

1. Launch Close and complete onboarding using a fictional trusted contact. Grant microphone access when prompted.
2. On Home, tap **Speak**, record a short synthetic message, and finish. In preview mode the UI shows a simulated result.
3. Open **Mosam Check**, enter “Send ₹500 in the next five minutes” and tap **Check message**. Verify the caution and the **Call Family** and **Call 1930** actions. To test dialer navigation, open the dialer and return without placing a real call.
4. Open **Voice Jar**, record a short sample, save it, then try playback, rename, and sharing. Share only synthetic test content. Delete the sample when finished.
5. For an authorized live demo with an operator-issued gateway session, record a 2–10 second Telugu message and review the transcript and suggestion. Use **Listen in Telugu** and **Stop speech**. Run Mosam Check on synthetic input, then open **Rename** on an in-app Voice Jar recording and tap **Suggest title**.

## Privacy and scam safeguards

- Onboarding and preview mode keep the trusted contact and recordings on the device. Gateway mode sends the selected audio or text only when the user requests a live action. The gateway application does not persist request content. Sarvam processes the submitted content under its own terms.
- Voice Jar recordings stay in app-private storage. Sharing exports only the selected file through Android's share sheet. Assistant and Mosam recordings are temporary. Android backup is disabled.
- Mosam Check always presents caution. An empty warning-sign list means Close could not verify the message. Model output cannot certify safety, replace the configured family number, or change the 1930 dialer action.
- Message cleanup is a suggestion for review. Check names, amounts, dates and meaning against the transcript before using it.
- Close opens the Android dialer and leaves call placement to the user.

## Limitations and remaining work

- Live Sarvam calls, native playback from a real Bulbul response, and provider accuracy on representative Telugu recordings still need validation.
- Live transcription is limited to AAC/M4A recordings of 0.3–30 seconds and 2 MiB. Voice Jar title suggestions support short in-app recordings. Imported audio retains local playback, sharing and manual rename.
- Text insertion into other apps, a system-wide floating control, and full interface translation are pending. The floating control setting currently saves a preference.
- Cancelling playback stops Android audio. An already submitted request can finish on the server and may consume credits.

## Live preview and demo video

- **Hosted live preview** · Pending
- **Demo video** · Pending

## License and acknowledgements

DM Sans, Lora and Noto Sans Telugu are bundled under SIL Open Font License 1.1. Their notices are in [app/src/main/assets/licenses](app/src/main/assets/licenses). Application source copyright remains with its authors. Contact the repository owner for reuse permissions.

Built for the Sarvam Year-End Hackathon. Thanks to Sarvam for the Telugu speech and language platform and to the font authors for their open typefaces.
