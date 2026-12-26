# Sideby

**Sarvam Year-End Hackathon · Call Family More · Day 2 · 26 December 2026**

Sideby helps families find a moment to talk. Save a trusted contact, try a conversation starter and keep favourite voice notes on your phone. Sign in only if you want to connect with another Sideby user.

## Android app

| Screen | What you can do |
| --- | --- |
| Home | Open the dialer for a saved contact, confirm whether you spoke, review local call history and weekly streaks, and set optional reminders after three days without a confirmed call. |
| Family | Connect with an invitation, share availability with a specific person, request a call or respond to one. |
| Voice Jar | Play recordings with progress feedback, filter favourites, rename, share or delete a recording. Home prioritizes favourites among recent memories. |
| Account and Settings | Use the Home menu to manage sign-in, profile, phone sharing, language, reminders, floating mic and recording history. |

Family replaces Mosam Check in the middle tab. The Mosam source remains for future use. The Android app includes an animated tour, tab transitions, press feedback and recording indicators. The browser prototype and older screenshots still show earlier navigation.

### Conversation and voice

- **Today's conversation** uses bundled English and Telugu prompts. Choose **Another** for a different question. **Listen** needs a compatible offline Android voice.
- **Floating Assistant** requires Android 13+, microphone permission and explicit accessibility access. It sits above the regular keyboard in supported text fields. Drag it to reposition it. The service checks editor type and sensitive field hints before inserting a sample draft. Review the draft yourself. Sideby does not send it.
- **Voice history** is on by default. A successful floating draft can save the actual recording locally even though the draft text is simulated. Turn history off in Settings to stop future saves. Existing recordings stay on the device. Practice and cancelled clips stay out of Voice Jar.
- **Sarvam is in preview mode.** Speech processing uses samples. Gateway adapters for transcription, text processing and speech synthesis remain in the repository. This build has no live gateway switch.

### Optional accounts and Family

Guest features work without signing in. Supabase handles email verification and sign-in. The app encrypts saved session tokens using Android Keystore. Create a display name after signing in. Phone sharing is off by default and applies to all your linked family members when enabled. Saving with sharing turned off clears the shared number.

An invitation lasts 24 hours, works once and can be revoked. Creating another replaces it. Availability is voluntary for 15, 30, 60 or 120 minutes. Stop sharing at any time. Family refreshes on entry, resume and manual refresh. After a minute without fresh data, on expiry or offline, availability is unknown. There are no background updates or push alerts for requests.

Call requests expire after 24 hours. The recipient can accept or decline and the sender can cancel. There is a five-minute cooldown after responding or cancelling. A separate tap opens the Android dialer. Only confirming that you spoke adds a call to local history. Disconnecting removes that pair's cloud requests and availability while preserving local history.

Local contacts, call history and recordings stay on this device across sign-outs. Account switching does not separate local data. Only share an invitation with its intended recipient. Sharing a recording uses Android's share sheet.

## Build

Use Android Studio, SDK 36, JDK 17+ and Android 8.0 or newer. The application ID remains `com.ammaclose.app`.

1. Copy `sideby-public.properties.example` to `sideby-public.properties` at the repository root.
2. Set `SUPABASE_PUBLISHABLE_KEY` to the SARVAM HACK project's publishable key. This local file is ignored. The client needs this configuration at build time, including for guest testing. Never put an administrative key, database password or Sarvam key in the client.
3. Both [Supabase migrations](supabase/migrations) are already deployed to SARVAM HACK. Do not reapply them. See the [backend contract](supabase/README.md) for the RPCs, access rules and test fixtures.
4. Run the following from PowerShell. Use `./gradlew` on macOS or Linux.

```powershell
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest :core:testDebugUnitTest
adb devices -l
adb -s <authorized-device-serial> install -r app/build/outputs/apk/debug/app-debug.apk
```

Use a matching signing key for an in-place update. Preserve app data if Android rejects an update.

The gateway tests use Node.js 22, FFmpeg and ffprobe. They use fake provider responses and synthetic audio.

```powershell
node --test gateway/sarvam.test.mjs gateway/audit.test.mjs
node preview/server.cjs
```

The [browser prototype](http://127.0.0.1:4189/) simulates device actions. Use the Android build for Family testing.

## Verification on 26 December 2026

| Check | Result |
| --- | --- |
| Android debug APK | Built and installed as an in-place USB update. Installation alone does not verify the UI. |
| Android and core JVM tests | 32 passed, including session-independent Family rules, expiry, call confirmation, voice policy and recording metadata. |
| Gateway tests | 15 passed with mocked providers. |
| Supabase SQL tests | 14 linking and 15 availability/request scenarios passed with simulated identities, including outsider isolation. Fixtures rolled back. |
| **Live two-account verification** | **Pending.** Email confirmation, session restoration and the complete Android linking flow still need real accounts. |
| **Live Sarvam API testing** | **Pending.** No live provider accuracy, playback or billing checks in this phase. |
| Device regression checks | Pending for keyboard compatibility, permissions, offline voices, reminders, recording playback and animation behaviour. |

### Two-account test on one phone

1. Check guest features. Create and email-confirm two accounts separately. Save a profile for each. Restart the app to check session restoration.
2. With account A, create and copy an invitation. Sign out, sign in as B and paste it in Family. Check both member lists and confirm the code cannot be reused.
3. Share availability from B. Refresh as A. Check clearing, expiry and offline behaviour. Verify that the phone number appears only after opting in.
4. Send a request, accept it from the other account and check that history stays unchanged. Test decline and cancellation with separate requests, allowing for cooldowns. Return from the dialer without calling and choose **No**.
5. Disconnect. Check that both accounts lose the link and local recordings, favourites and call history remain.

## Acknowledgements

DM Sans, Lora and Noto Sans Telugu are bundled under SIL Open Font License 1.1. See [font notices](app/src/main/assets/licenses). Application source copyright remains with its authors. Contact the repository owner for reuse permissions.
