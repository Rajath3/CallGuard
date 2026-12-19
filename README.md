# CallGuard

A tiny, zero-ad, zero-tracking Android app that stops kids from accidentally hanging up WhatsApp or regular phone calls.

## Privacy Guarantees
- **No `INTERNET` permission** — the app physically cannot send data or load ads.
- **Nothing stored** — no database, no analytics, no accounts, no cloud backup (`android:allowBackup="false"`).
- **Minimal permissions** — only `SYSTEM_ALERT_WINDOW` (to block taps on top of calls) and `POST_NOTIFICATIONS` (for the ongoing status notification). No `READ_PHONE_STATE`, `CALL_LOG`, or `AccessibilityService`.

## How It Works
1. Open **CallGuard**, grant **Display over other apps**, and flip **Auto-detect calls** ON.
2. Whenever a **WhatsApp voice/video call** (`MODE_IN_COMMUNICATION`) or **normal phone call** (`MODE_IN_CALL`) starts, a small draggable **🔒 Lock Call** pill appears.
3. Tap **🔒 Lock Call** to place an invisible full-screen touch shield over the call (video, audio, and camera continue normally, while all screen taps are blocked).
4. **Unlock:** Hold the subtle top-right corner lock badge continuously for **3 seconds** (releasing early resets the ring), or simply wait — **it unlocks automatically when the call ends**.
5. Optional: Add the **Lock Call** tile to your Android Quick Settings panel to lock/unlock anytime.

## Build & Install

### Option 1: Android Studio (Easiest)
1. Install [Android Studio](https://developer.android.com/studio).
2. Open the `CallGuard` folder in Android Studio.
3. Connect your Android phone via USB (with USB Debugging enabled) and click **Run ▶**, or go to **Build → Build Bundle(s) / APK(s) → Build APK(s)**.

### Option 2: Command Line (once JDK 17 + Android SDK are installed)
```bash
cd CallGuard
gradle assembleDebug
# APK output: app/build/outputs/apk/debug/app-debug.apk
```
