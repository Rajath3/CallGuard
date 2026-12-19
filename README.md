# CallGuard

A tiny, zero-ad, zero-tracking Android app that stops kids from accidentally hanging up WhatsApp or regular phone calls.

## Privacy Guarantees
- **No `INTERNET` permission** — the app physically cannot send data or load ads.
- **Nothing stored** — no database, no analytics, no accounts, no cloud backup (`android:allowBackup="false"`).
- **Minimal permissions** — `SYSTEM_ALERT_WINDOW` (floating lock pill & touch shield) and `POST_NOTIFICATIONS` (ongoing status notification). No `READ_PHONE_STATE` or `CALL_LOG`.
- **Optional Strict Lock (`AccessibilityService`)** — explicitly configured with `canRetrieveWindowContent="false"`, so Android physically prevents CallGuard from reading any screen text, chats, or passwords.

## Features & How It Works
1. Open **CallGuard**, grant **Display over other apps**, and flip **Auto-detect calls** ON.
2. *(Recommended)* Turn on **Strict Lock** in Accessibility Settings so the lock:
   - Stays active even if the **Power button** is pressed off and back on during a call.
   - Immediately **collapses the notification shade** if pulled down while locked.
   - **Blocks Home, Recents (Tab), Back, and Assistant buttons** while Volume and Power buttons continue working normally.
3. Whenever a **WhatsApp voice/video call** (`MODE_IN_COMMUNICATION`) or **normal phone call** (`MODE_IN_CALL`) starts, a small draggable **🔒 Lock Call** pill appears.
4. Tap **🔒 Lock Call** to place an edge-to-edge invisible touch shield over the call (hiding the status & navigation bars while video, audio, and camera continue normally).
5. **Power-button resilience:** CallGuard debounces brief call-audio flickers (2.5s) and automatically re-asserts the lock shield when the screen wakes back up.
6. **Unlock:** Hold the subtle top-right corner lock badge continuously for **3 seconds** (releasing early resets the ring), or simply wait — **it unlocks automatically when the call ends**.
7. Optional: Add the **Lock Call** tile to your Android Quick Settings panel to lock/unlock anytime.

## Sideloading & Strict Lock Setup (Android 13–15 / Samsung One UI)

Because CallGuard includes an optional Accessibility Service and is installed outside the Google Play Store, Android 13+ and Samsung One UI apply extra sideloading safeguards. Follow these steps once:

1. **Allow APK installation** *(only needed if Play Protect / Samsung blocks the install)*:
   - Open **Google Play Store → Profile picture (top-right) → Play Protect → Settings (⚙️)** → temporarily turn **Scan apps with Play Protect** **OFF**.
   - *(Samsung only)* Open **Settings → Security and privacy → Auto Blocker** → temporarily turn it **OFF**.
2. **Install the CallGuard APK** on your phone.
3. **Trigger the restricted-setting prompt once** *(required on Samsung One UI before the unlock menu appears)*:
   - Open **Settings → Accessibility → Installed apps → CallGuard Strict Lock** and try to turn it **ON**.
   - You'll see a *"Restricted setting"* / *"App was denied access"* message — tap **OK**.
4. **Allow restricted settings for CallGuard**:
   - Swipe CallGuard away from Recent Apps, then go to **Settings → Apps → CallGuard**.
   - Tap the **3-dot menu (⋮)** in the top-right corner → **Allow restricted settings** and verify with your PIN/fingerprint.
5. **Enable Strict Lock**:
   - Return to **Settings → Accessibility → Installed apps → CallGuard Strict Lock** and turn it **ON**.
6. **Re-enable your phone's security settings**:
   - Turn **Scan apps with Play Protect** (and **Samsung Auto Blocker**, if used) right back **ON**. CallGuard and Strict Lock will stay installed and active.

> **Tip:** Installing via USB with `adb install` from a computer skips both the sideload block and the restricted-settings prompt automatically.

## Build & Install

### Option 1: Android Studio (Easiest)
1. Install [Android Studio](https://developer.android.com/studio).
2. Open the `CallGuard` folder in Android Studio.
3. Connect your Android phone via USB (with USB Debugging enabled) and click **Run ▶**, or go to **Build → Build Bundle(s) / APK(s) → Build APK(s)**.

### Option 2: Command Line (JDK 17 + Android SDK)
```bash
cd CallGuard
./gradlew assembleDebug
# Debug APK:   app/build/outputs/apk/debug/app-debug.apk

./gradlew assembleRelease
# Release APK: app/build/outputs/apk/release/app-release.apk
```
