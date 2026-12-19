package com.callguard.app.service

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import com.callguard.app.state.CallGuardState

/**
 * Optional "Strict Lock" Accessibility Service.
 *
 * Privacy guarantees:
 * - `canRetrieveWindowContent="false"` — cannot read any screen text, chats, or passwords.
 * - Zero internet permission, zero disk persistence.
 *
 * Capabilities when enabled and CallGuard screen lock is active:
 * 1. Hosts the touch-lock shield as `TYPE_ACCESSIBILITY_OVERLAY`, which stays above
 *    Keyguard / lock-screen call UI after pressing the Power button off and on.
 * 2. Blocks Home, Recents (Tab), Back, and Assistant hardware/system key events.
 * 3. Immediately collapses the notification shade if pulled down while locked.
 */
class CallGuardAccessibilityService : AccessibilityService() {

    private var lastShadeDismissElapsedMs = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        CallGuardState.setStrictLockEnabled(true)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (!CallGuardState.state.value.isScreenLocked) return
        if (event == null || event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return

        val pkg = event.packageName?.toString().orEmpty()
        val cls = event.className?.toString().orEmpty()

        // Collapse notification shade / quick settings if pulled down while locked
        if (pkg == "com.android.systemui") {
            val isShadeRelated = cls.contains("Shade", ignoreCase = true) ||
                cls.contains("Notification", ignoreCase = true) ||
                cls.contains("StatusBar", ignoreCase = true) ||
                cls.contains("QuickSettings", ignoreCase = true) ||
                cls.contains("Panel", ignoreCase = true) ||
                cls == "android.widget.FrameLayout"

            if (isShadeRelated) {
                dismissNotificationShade()
            }
        }

        // If Recents / Overview somehow opened, snap straight back to the call
        if (cls.contains("Recents", ignoreCase = true) || cls.contains("Overview", ignoreCase = true)) {
            performGlobalAction(GLOBAL_ACTION_BACK)
        }
    }

    override fun onKeyEvent(event: KeyEvent?): Boolean {
        if (event == null || !CallGuardState.state.value.isScreenLocked) {
            return super.onKeyEvent(event)
        }

        return when (event.keyCode) {
            KeyEvent.KEYCODE_BACK,
            KeyEvent.KEYCODE_HOME,
            KeyEvent.KEYCODE_APP_SWITCH,
            KeyEvent.KEYCODE_MENU,
            KeyEvent.KEYCODE_ASSIST,
            KeyEvent.KEYCODE_VOICE_ASSIST,
            KeyEvent.KEYCODE_SEARCH -> true
            // Allow volume keys, power key, and headset controls to work normally
            else -> super.onKeyEvent(event)
        }
    }

    override fun onInterrupt() {
        // Nothing to interrupt
    }

    override fun onUnbind(intent: Intent?): Boolean {
        if (instance === this) {
            instance = null
        }
        CallGuardState.setStrictLockEnabled(false)
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        if (instance === this) {
            instance = null
        }
        CallGuardState.setStrictLockEnabled(false)
        super.onDestroy()
    }

    fun dismissNotificationShade() {
        val now = SystemClock.elapsedRealtime()
        if (now - lastShadeDismissElapsedMs < SHADE_DISMISS_THROTTLE_MS) return
        lastShadeDismissElapsedMs = now

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                performGlobalAction(GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE)
            } else {
                @Suppress("DEPRECATION")
                sendBroadcast(Intent(Intent.ACTION_CLOSE_SYSTEM_DIALOGS))
            }
        } catch (_: Exception) {
            // Ignore if service is disconnecting
        }
    }

    companion object {
        private const val SHADE_DISMISS_THROTTLE_MS = 200L

        @Volatile
        var instance: CallGuardAccessibilityService? = null
            private set
    }
}
