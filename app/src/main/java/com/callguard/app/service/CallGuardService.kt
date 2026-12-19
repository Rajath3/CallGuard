package com.callguard.app.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.callguard.app.MainActivity
import com.callguard.app.R
import com.callguard.app.overlay.OverlayController
import com.callguard.app.state.CallGuardState

/**
 * Lightweight foreground service that detects active phone calls (MODE_IN_CALL)
 * and WhatsApp / VoIP calls (MODE_IN_COMMUNICATION) using AudioManager — requiring
 * zero phone-state, call-log, or accessibility permissions.
 */
class CallGuardService : Service() {

    private lateinit var audioManager: AudioManager
    private lateinit var overlayController: OverlayController
    private val mainHandler = Handler(Looper.getMainLooper())

    private var modeChangedListener: AudioManager.OnModeChangedListener? = null
    private var isMonitoringCalls = false
    private var dismissedForCurrentCall = false
    private var lockedDuringActiveCall = false
    private var screenReceiverRegistered = false

    private val pendingCallEndRunnable = Runnable {
        // Re-verify audio mode after debounce window before auto-unlocking
        if (!isCallAudioMode(audioManager.mode)) {
            dismissedForCurrentCall = false
            overlayController.hideFloatingLockButton()
            CallGuardState.setFloatingButtonVisible(false)
            if (lockedDuringActiveCall && overlayController.isLocked) {
                unlockScreen()
            }
            updateNotification()
        }
    }

    private val reassertOverlayRunnable = Runnable {
        if (overlayController.isLocked) {
            overlayController.reassertTouchLockOverlay()
        }
    }

    private val screenStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_ON,
                Intent.ACTION_USER_PRESENT -> {
                    if (overlayController.isLocked) {
                        // Re-assert immediately and again shortly after, once the
                        // Phone/WhatsApp SHOW_WHEN_LOCKED call UI finishes resuming.
                        overlayController.reassertTouchLockOverlay()
                        mainHandler.removeCallbacks(reassertOverlayRunnable)
                        mainHandler.postDelayed(reassertOverlayRunnable, SCREEN_WAKE_REASSERT_DELAY_MS)
                    } else if (isMonitoringCalls && isCallAudioMode(audioManager.mode) && !dismissedForCurrentCall) {
                        overlayController.showFloatingLockButton()
                        CallGuardState.setFloatingButtonVisible(overlayController.isFloatingVisible)
                    }
                }
            }
        }
    }

    private val legacyPollRunnable = object : Runnable {
        override fun run() {
            if (!isMonitoringCalls) return
            handleAudioMode(audioManager.mode)
            mainHandler.postDelayed(this, LEGACY_POLL_INTERVAL_MS)
        }
    }

    override fun onCreate() {
        super.onCreate()
        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        overlayController = OverlayController(
            context = this,
            onLockRequested = { lockScreen(fromActiveCall = CallGuardState.state.value.isCallActive) },
            onFloatingDismissed = {
                dismissedForCurrentCall = true
                CallGuardState.setFloatingButtonVisible(false)
            },
            onUnlocked = {
                lockedDuringActiveCall = false
                CallGuardState.setScreenLocked(false)
                // If still on a call, bring back the floating pill so parent can re-lock anytime
                if (isMonitoringCalls && CallGuardState.state.value.isCallActive && !dismissedForCurrentCall) {
                    overlayController.showFloatingLockButton()
                    CallGuardState.setFloatingButtonVisible(overlayController.isFloatingVisible)
                }
                updateNotification()
                // If service was only started for a manual/test lock without monitoring, stop cleanly
                if (!isMonitoringCalls) {
                    stopSelf()
                }
            }
        )
        createNotificationChannel()
        registerScreenStateReceiver()
    }

    private fun registerScreenStateReceiver() {
        if (screenReceiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        ContextCompat.registerReceiver(
            this,
            screenStateReceiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        screenReceiverRegistered = true
    }

    private fun unregisterScreenStateReceiver() {
        if (!screenReceiverRegistered) return
        screenReceiverRegistered = false
        try {
            unregisterReceiver(screenStateReceiver)
        } catch (_: IllegalArgumentException) {
            // Already unregistered
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START_MONITORING -> startMonitoring()
            ACTION_STOP_MONITORING -> stopMonitoringAndSelf()
            ACTION_LOCK_NOW -> {
                ensureForeground()
                lockScreen(fromActiveCall = isCallAudioMode(audioManager.mode))
            }
            ACTION_UNLOCK_NOW -> {
                unlockScreen()
                if (!isMonitoringCalls) {
                    stopSelf()
                }
            }
        }
        return START_STICKY
    }

    private fun startMonitoring() {
        ensureForeground()
        if (isMonitoringCalls) return

        isMonitoringCalls = true
        CallGuardState.setMonitoring(true)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val listener = AudioManager.OnModeChangedListener { mode ->
                mainHandler.post { handleAudioMode(mode) }
            }
            modeChangedListener = listener
            audioManager.addOnModeChangedListener(mainExecutor, listener)
        } else {
            mainHandler.post(legacyPollRunnable)
        }

        // Check current audio mode right away in case a call is already in progress
        handleAudioMode(audioManager.mode)
        updateNotification()
    }

    private fun stopMonitoringAndSelf() {
        isMonitoringCalls = false
        detachAudioListener()
        overlayController.removeAll()
        CallGuardState.reset()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun detachAudioListener() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            modeChangedListener?.let { audioManager.removeOnModeChangedListener(it) }
            modeChangedListener = null
        }
        mainHandler.removeCallbacks(legacyPollRunnable)
    }

    private fun handleAudioMode(mode: Int) {
        val inCall = isCallAudioMode(mode)
        val wasInCall = CallGuardState.state.value.isCallActive
        CallGuardState.setCallActive(inCall)

        if (inCall) {
            mainHandler.removeCallbacks(pendingCallEndRunnable)
            if (!wasInCall) {
                dismissedForCurrentCall = false
            }
            if (!overlayController.isLocked && !dismissedForCurrentCall) {
                overlayController.showFloatingLockButton()
                CallGuardState.setFloatingButtonVisible(overlayController.isFloatingVisible)
            }
        } else {
            // Debounce call-end auto-unlock so brief audio-mode blips (e.g. pressing the
            // Power button or toggling video/Bluetooth) don't unexpectedly unlock the screen.
            mainHandler.removeCallbacks(pendingCallEndRunnable)
            if (lockedDuringActiveCall && overlayController.isLocked) {
                mainHandler.postDelayed(pendingCallEndRunnable, CALL_END_DEBOUNCE_MS)
            } else {
                dismissedForCurrentCall = false
                overlayController.hideFloatingLockButton()
                CallGuardState.setFloatingButtonVisible(false)
            }
        }
        updateNotification()
    }

    private fun lockScreen(fromActiveCall: Boolean) {
        if (!overlayController.canShowLockOverlay()) return
        mainHandler.removeCallbacks(pendingCallEndRunnable)
        lockedDuringActiveCall = fromActiveCall
        overlayController.showTouchLockOverlay()
        CallGuardState.setFloatingButtonVisible(false)
        CallGuardState.setScreenLocked(overlayController.isLocked)
        updateNotification()
    }

    private fun unlockScreen() {
        mainHandler.removeCallbacks(pendingCallEndRunnable)
        mainHandler.removeCallbacks(reassertOverlayRunnable)
        lockedDuringActiveCall = false
        overlayController.hideTouchLockOverlay()
        CallGuardState.setScreenLocked(false)
        updateNotification()
    }

    private fun isCallAudioMode(mode: Int): Boolean {
        return mode == AudioManager.MODE_IN_CALL || mode == AudioManager.MODE_IN_COMMUNICATION
    }

    private fun ensureForeground() {
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun updateNotification() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(NOTIFICATION_ID, buildNotification())
    }

    private fun buildNotification(): Notification {
        val state = CallGuardState.state.value

        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val toggleActionIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, CallGuardService::class.java).apply {
                action = if (state.isScreenLocked) ACTION_UNLOCK_NOW else ACTION_LOCK_NOW
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val contentText = when {
            state.isScreenLocked -> "Screen touches locked. Hold corner lock for 3s to unlock."
            state.isCallActive -> "Call detected — tap the floating button or Lock below."
            else -> "Ready. Floating lock button will appear on calls."
        }

        val actionLabel = if (state.isScreenLocked) "Unlock" else "Lock Now"

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_lock_tile)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(contentText)
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openAppIntent)
            .addAction(0, actionLabel, toggleActionIntent)
            .build()
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "CallGuard Status",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Keeps CallGuard ready to lock touches during WhatsApp and phone calls."
            setShowBadge(false)
        }
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.createNotificationChannel(channel)
    }

    override fun onDestroy() {
        mainHandler.removeCallbacks(pendingCallEndRunnable)
        mainHandler.removeCallbacks(reassertOverlayRunnable)
        unregisterScreenStateReceiver()
        detachAudioListener()
        overlayController.removeAll()
        CallGuardState.reset()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_START_MONITORING = "com.callguard.app.START_MONITORING"
        const val ACTION_STOP_MONITORING = "com.callguard.app.STOP_MONITORING"
        const val ACTION_LOCK_NOW = "com.callguard.app.LOCK_NOW"
        const val ACTION_UNLOCK_NOW = "com.callguard.app.UNLOCK_NOW"

        private const val CHANNEL_ID = "callguard_status_channel"
        private const val NOTIFICATION_ID = 1001
        private const val LEGACY_POLL_INTERVAL_MS = 1500L
        private const val CALL_END_DEBOUNCE_MS = 2500L
        private const val SCREEN_WAKE_REASSERT_DELAY_MS = 400L

        fun startMonitoring(context: Context) {
            val intent = Intent(context, CallGuardService::class.java).apply {
                action = ACTION_START_MONITORING
            }
            context.startForegroundService(intent)
        }

        fun stopMonitoring(context: Context) {
            val intent = Intent(context, CallGuardService::class.java).apply {
                action = ACTION_STOP_MONITORING
            }
            context.startService(intent)
        }

        fun lockNow(context: Context) {
            val intent = Intent(context, CallGuardService::class.java).apply {
                action = ACTION_LOCK_NOW
            }
            context.startForegroundService(intent)
        }

        fun unlockNow(context: Context) {
            val intent = Intent(context, CallGuardService::class.java).apply {
                action = ACTION_UNLOCK_NOW
            }
            context.startService(intent)
        }
    }
}
