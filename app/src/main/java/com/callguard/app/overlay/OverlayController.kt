package com.callguard.app.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.callguard.app.service.CallGuardAccessibilityService
import kotlin.math.abs

/**
 * Manages two lightweight system overlays:
 * 1. Floating 1-tap "Lock Call" pill shown when a phone or WhatsApp call is active.
 * 2. Full-screen transparent touch shield with a 3-second hold-to-unlock corner badge.
 */
class OverlayController(
    private val context: Context,
    private val onLockRequested: () -> Unit,
    private val onFloatingDismissed: () -> Unit,
    private val onUnlocked: () -> Unit
) {
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val density = context.resources.displayMetrics.density

    private var floatingView: View? = null
    private var lockShieldView: View? = null
    private var lockShieldWindowManager: WindowManager? = null

    val isLocked: Boolean
        get() = lockShieldView != null

    val isFloatingVisible: Boolean
        get() = floatingView != null

    fun canDrawOverlays(): Boolean = Settings.canDrawOverlays(context)

    fun canShowLockOverlay(): Boolean =
        CallGuardAccessibilityService.instance != null || canDrawOverlays()

    @SuppressLint("ClickableViewAccessibility")
    fun showFloatingLockButton() {
        if (!canDrawOverlays() || floatingView != null || lockShieldView != null) return

        val container = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = GradientDrawable().apply {
                setColor(Color.argb(235, 22, 33, 62))
                cornerRadius = 28f * density
                setStroke((1.5f * density).toInt(), Color.argb(140, 255, 255, 255))
            }
            elevation = 8f * density
            setPadding(
                (14 * density).toInt(),
                (10 * density).toInt(),
                (10 * density).toInt(),
                (10 * density).toInt()
            )
        }

        val lockLabel = TextView(context).apply {
            text = "🔒 Lock Call"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setPadding(0, 0, (10 * density).toInt(), 0)
        }

        val dismissButton = TextView(context).apply {
            text = "✕"
            setTextColor(Color.argb(200, 255, 255, 255))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setPadding((6 * density).toInt(), 0, (4 * density).toInt(), 0)
            setOnClickListener {
                hideFloatingLockButton()
                onFloatingDismissed()
            }
        }

        container.addView(lockLabel)
        container.addView(dismissButton)

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            x = (16 * density).toInt()
            y = (160 * density).toInt()
        }

        val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
        var initialX = 0
        var initialY = 0
        var downRawX = 0f
        var downRawY = 0f
        var isDragging = false

        lockLabel.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    downRawX = event.rawX
                    downRawY = event.rawY
                    isDragging = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downRawX
                    val dy = event.rawY - downRawY
                    if (abs(dx) > touchSlop || abs(dy) > touchSlop) {
                        isDragging = true
                    }
                    if (isDragging) {
                        // Gravity is END, so moving right decreases x offset
                        params.x = (initialX - dx).toInt().coerceAtLeast(0)
                        params.y = (initialY + dy).toInt().coerceAtLeast(0)
                        try {
                            windowManager.updateViewLayout(container, params)
                        } catch (_: IllegalArgumentException) {
                            // View already detached
                        }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!isDragging) {
                        onLockRequested()
                    }
                    true
                }
                else -> false
            }
        }

        try {
            windowManager.addView(container, params)
            floatingView = container
        } catch (_: Exception) {
            floatingView = null
        }
    }

    fun hideFloatingLockButton() {
        val view = floatingView ?: return
        floatingView = null
        try {
            windowManager.removeView(view)
        } catch (_: IllegalArgumentException) {
            // Already removed
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    fun showTouchLockOverlay() {
        if (!canShowLockOverlay() || lockShieldView != null) return

        // Hide the floating trigger pill while locked
        hideFloatingLockButton()

        // Prefer TYPE_ACCESSIBILITY_OVERLAY when Strict Lock is enabled:
        // it draws above Keyguard/lock-screen call UI after Power button press
        // and covers system bar regions more reliably than TYPE_APPLICATION_OVERLAY.
        val accessibilityService = CallGuardAccessibilityService.instance
        val shieldContext: Context = accessibilityService ?: context
        val targetWindowManager =
            shieldContext.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val windowType = if (accessibilityService != null) {
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
        } else {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        }

        val shield = object : FrameLayout(shieldContext) {
            override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                // Block navigation & assistant keys while locked; let Volume/Power keys work
                return when (event.keyCode) {
                    KeyEvent.KEYCODE_BACK,
                    KeyEvent.KEYCODE_HOME,
                    KeyEvent.KEYCODE_APP_SWITCH,
                    KeyEvent.KEYCODE_MENU,
                    KeyEvent.KEYCODE_ASSIST,
                    KeyEvent.KEYCODE_VOICE_ASSIST,
                    KeyEvent.KEYCODE_SEARCH -> true
                    else -> super.dispatchKeyEvent(event)
                }
            }

            override fun onAttachedToWindow() {
                super.onAttachedToWindow()
                requestFocus()
                applyImmersiveSticky(this)
            }

            override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
                super.onWindowFocusChanged(hasWindowFocus)
                if (hasWindowFocus) {
                    applyImmersiveSticky(this)
                } else if (lockShieldView === this) {
                    // Notification shade or system UI stole focus; collapse shade & reclaim focus
                    CallGuardAccessibilityService.instance?.dismissNotificationShade()
                    postDelayed({
                        if (lockShieldView === this && isAttachedToWindow) {
                            requestFocus()
                            applyImmersiveSticky(this)
                        }
                    }, 150L)
                }
            }
        }.apply {
            setBackgroundColor(Color.TRANSPARENT)
            isClickable = true
            isFocusable = true
            isFocusableInTouchMode = true
            // Absorb all taps and swipes across the entire call screen
            setOnTouchListener { _, _ -> true }
            setOnApplyWindowInsetsListener { v, insets ->
                applyImmersiveSticky(v)
                insets
            }
        }

        val badgeSizePx = (52 * density).toInt()
        val unlockBadge = HoldToUnlockView(
            context = shieldContext,
            holdDurationMs = 3000L,
            onUnlocked = {
                hideTouchLockOverlay()
                onUnlocked()
            }
        )

        val badgeParams = FrameLayout.LayoutParams(badgeSizePx, badgeSizePx).apply {
            gravity = Gravity.TOP or Gravity.END
            topMargin = (44 * density).toInt()
            marginEnd = (16 * density).toInt()
        }
        shield.addView(unlockBadge, badgeParams)

        // Focusable overlay (no FLAG_NOT_FOCUSABLE) so we can hide system bars in
        // immersive sticky mode and intercept Back/navigation key presses.
        @Suppress("DEPRECATION")
        val legacyFullscreenFlag = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            WindowManager.LayoutParams.FLAG_FULLSCREEN
        } else {
            0
        }
        @Suppress("DEPRECATION")
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            windowType,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                legacyFullscreenFlag,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                // Critical on Android 11+: do not inset below status bar or above nav bar
                fitInsetsTypes = 0
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }

        try {
            targetWindowManager.addView(shield, params)
            lockShieldView = shield
            lockShieldWindowManager = targetWindowManager
        } catch (_: Exception) {
            // If TYPE_ACCESSIBILITY_OVERLAY failed (e.g. service unbinding), fall back
            // gracefully to TYPE_APPLICATION_OVERLAY when overlay permission is granted.
            if (windowType == WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY && canDrawOverlays()) {
                params.type = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                try {
                    windowManager.addView(shield, params)
                    lockShieldView = shield
                    lockShieldWindowManager = windowManager
                    return
                } catch (_: Exception) {
                    // Fall through to cleanup
                }
            }
            lockShieldView = null
            lockShieldWindowManager = null
        }
    }

    /**
     * Re-asserts the touch lock overlay at the top of the window stack (e.g. after
     * pressing Power off -> Power on during a call) and re-applies immersive mode.
     */
    fun reassertTouchLockOverlay() {
        if (lockShieldView == null) return
        hideTouchLockOverlay()
        showTouchLockOverlay()
    }

    @Suppress("DEPRECATION")
    private fun applyImmersiveSticky(view: View) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            view.windowInsetsController?.let { controller ->
                controller.hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
                controller.systemBarsBehavior =
                    WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        } else {
            view.systemUiVisibility = (
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                    or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    or View.SYSTEM_UI_FLAG_FULLSCREEN
                    or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                    or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                )
        }
    }

    fun hideTouchLockOverlay() {
        val view = lockShieldView ?: return
        val wm = lockShieldWindowManager ?: windowManager
        lockShieldView = null
        lockShieldWindowManager = null
        try {
            wm.removeView(view)
        } catch (_: IllegalArgumentException) {
            // Already removed
        }
    }

    fun removeAll() {
        hideFloatingLockButton()
        hideTouchLockOverlay()
    }
}
