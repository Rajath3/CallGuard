package com.callguard.app.overlay

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.min

/**
 * Subtle corner lock badge that unlocks only when held continuously for [holdDurationMs] (3s).
 * Releasing early or sliding off immediately resets progress so accidental toddler taps never unlock it.
 */
class HoldToUnlockView(
    context: Context,
    private val holdDurationMs: Long = 3000L,
    private val onUnlocked: () -> Unit
) : View(context) {

    private var progress: Float = 0f
    private var isHolding: Boolean = false
    private var unlockedTriggered: Boolean = false
    private var animator: ValueAnimator? = null

    private val density = resources.displayMetrics.density

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(190, 20, 24, 32)
        style = Paint.Style.FILL
    }

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(90, 255, 255, 255)
        style = Paint.Style.STROKE
        strokeWidth = 4f * density
    }

    private val progressPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#4ADE80") // Clean green progress ring
        style = Paint.Style.STROKE
        strokeWidth = 4.5f * density
        strokeCap = Paint.Cap.ROUND
    }

    private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 2.4f * density
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    private val iconFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.FILL
    }

    private val arcRect = RectF()
    private val shackleRect = RectF()
    private val lockBodyRect = RectF()

    init {
        alpha = IDLE_ALPHA
        contentDescription = "Hold for 3 seconds to unlock screen"
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        val cx = width / 2f
        val cy = height / 2f
        val radius = min(width, height) / 2f - 4f * density

        // Background circle
        canvas.drawCircle(cx, cy, radius, bgPaint)

        // Subtle outer ring track
        val ringRadius = radius - 3f * density
        arcRect.set(cx - ringRadius, cy - ringRadius, cx + ringRadius, cy + ringRadius)
        canvas.drawCircle(cx, cy, ringRadius, trackPaint)

        // Active 3-second hold progress arc
        if (progress > 0f) {
            canvas.drawArc(arcRect, -90f, 360f * progress, false, progressPaint)
        }

        // Minimal padlock icon centered inside the badge
        val bodyWidth = 18f * density
        val bodyHeight = 13f * density
        val bodyTop = cy - 1f * density
        lockBodyRect.set(
            cx - bodyWidth / 2f,
            bodyTop,
            cx + bodyWidth / 2f,
            bodyTop + bodyHeight
        )
        canvas.drawRoundRect(lockBodyRect, 3f * density, 3f * density, iconFillPaint)

        val shackleWidth = 11f * density
        val shackleHeight = 11f * density
        shackleRect.set(
            cx - shackleWidth / 2f,
            bodyTop - shackleHeight + 2f * density,
            cx + shackleWidth / 2f,
            bodyTop + 2f * density
        )
        canvas.drawArc(shackleRect, 180f, 180f, false, iconPaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                startHold()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val inside = event.x in -12f * density..(width + 12f * density) &&
                    event.y in -12f * density..(height + 12f * density)
                if (!inside && isHolding) {
                    cancelHold()
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                cancelHold()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun startHold() {
        cancelHold()
        isHolding = true
        unlockedTriggered = false
        alpha = ACTIVE_ALPHA
        performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)

        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = holdDurationMs
            interpolator = LinearInterpolator()
            addUpdateListener { anim ->
                progress = anim.animatedValue as Float
                invalidate()
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    if (isHolding && progress >= 0.99f && !unlockedTriggered) {
                        unlockedTriggered = true
                        isHolding = false
                        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                        onUnlocked()
                    }
                }
            })
            start()
        }
    }

    private fun cancelHold() {
        isHolding = false
        animator?.cancel()
        animator = null
        progress = 0f
        alpha = IDLE_ALPHA
        invalidate()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        animator?.cancel()
        animator = null
    }

    companion object {
        private const val IDLE_ALPHA = 0.35f
        private const val ACTIVE_ALPHA = 0.96f
    }
}
