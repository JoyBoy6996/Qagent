# QAgent

Minimal Android live voice assistant. Enable the assistant, approve screen sharing, then speak through the floating overlay. Gemini Live receives microphone audio and sampled screen frames, and calls bounded Android Accessibility actions. No routines, accounts, local LLM, analytics or backend.

## Setup
1. Download the debug APK from the repository Actions tab after a successful build.
2. Create a Gemini API key in Google AI Studio using a free-tier project with billing disabled. The selected model is `gemini-live-1`. Quotas and access depend on the account.
3. Open QAgent, enter your key and grant accessibility, overlay, microphone and notification permissions. On some Android versions a sideloaded app requires manually allowing restricted settings from its App info screen.
4. Enable assistant and approve full-screen sharing. Speak naturally. Use Mute or Stop from the overlay or the notification.

## Safety and limitations
- Screen and audio are sent to Google during active sessions; never use it with sensitive material. Password fields and some sensitive app packages are blocked on a best-effort basis. Android secure windows remain protected. Screen inspection cannot detect every sensitive screen.
- Only visible and supported UI actions are available. Not all custom views support text entry. Unrecognized taps and text entry require local confirmation; routine navigation and scrolling can run directly. Carefully check the recipient and final message before approval. No arbitrary shell access.
- The screen capture uses sampled frames at up to 1 FPS. Rotation, permission loss, lock, disconnection, invalid responses, timeouts and quota errors stop the session. Restart manually to continue. No background autostart.
- Microphone is gated during audio playback to reduce feedback; use Stop for immediate cancellation. Actions already dispatched to Android cannot be undone.
- Key stored using Android Keystore AES-GCM; no key embedded in APK. Use a personal key only. The app cannot verify billing status.
- App is Java + native Android Views for minimal dependencies; Java bytecode is ABI-neutral, so the ARM64 build has no native library requirements. Debug signing is for testing only (CI debug keys can differ). No device testing or production signing claimed.
- Gemini Live reference: https://ai.google.dev/api/live and https://ai.google.dev/gemini-api/docs/models/gemini-live-1

## Build
GitHub Actions uses JDK 17, Gradle 8.9, Android SDK 35, runs unit tests and lint, builds and verifies a debug-signed APK, and uploads the artifact. Locally run `gradle testDebugUnitTest lintDebug assembleDebug` with these versions installed.

## Device acceptance checks
- Deny each permission, cancel projection consent, enter invalid key, stop while connecting.
- Test open app, back, home, scroll, type and unknown tap confirmations, cancellation and timeout.
- Confirm outgoing message recipient/content visually before the final send tap; deny once.
- Stop during audio, rotate display, lock device, disable accessibility, revoke screen capture and disconnect network.
- Verify no surviving capture, microphone or overlay after Stop; monitor actual RAM and battery usage on device.
