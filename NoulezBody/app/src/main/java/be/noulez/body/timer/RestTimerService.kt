package be.noulez.body.timer

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import be.noulez.body.MainActivity
import be.noulez.body.R
import be.noulez.body.data.repository.SettingsRepository
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Service de premier plan du minuteur de repos : notification avec compte à rebours, actions
 * −15 s / +15 s / Passer, puis vibration + son discret + notification à la fin, même écran éteint.
 */
@AndroidEntryPoint
class RestTimerService : LifecycleService() {

    @Inject lateinit var manager: RestTimerManager
    @Inject lateinit var settingsRepository: SettingsRepository
    @Inject lateinit var restAlert: RestAlert

    private var countdownJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onCreate() {
        super.onCreate()
        createChannels(this)
        lifecycleScope.launch {
            manager.state.collect { state ->
                if (state.running && state.paused) {
                    // Séance en pause : décompte figé, plus de verrou de veille.
                    countdownJob?.cancel()
                    releaseWakeLock()
                    updateForeground(state)
                } else if (state.running) {
                    updateForeground(state)
                    scheduleEnd(state)
                } else {
                    countdownJob?.cancel()
                    ServiceCompat.stopForeground(this@RestTimerService, ServiceCompat.STOP_FOREGROUND_REMOVE)
                    stopSelfIfIdle()
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        // startForeground doit être appelé rapidement après startForegroundService().
        updateForeground(manager.state.value)
        when (intent?.action) {
            ACTION_MINUS -> manager.adjust(-15)
            ACTION_PLUS -> manager.adjust(15)
            ACTION_SKIP -> manager.skip()
        }
        if (!manager.state.value.running) stopSelfIfIdle()
        return START_NOT_STICKY
    }

    private fun updateForeground(state: be.noulez.body.timer.RestTimerState) {
        val notification = buildCountdownNotification(state)
        ServiceCompat.startForeground(
            this, NOTIFICATION_ID, notification,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0,
        )
    }

    private fun scheduleEnd(state: be.noulez.body.timer.RestTimerState) {
        countdownJob?.cancel()
        acquireWakeLock(state.endAtElapsed - SystemClock.elapsedRealtime() + 30_000)
        countdownJob = lifecycleScope.launch {
            // Boucle courte : robuste aux ajustements et à la veille (horloge elapsedRealtime).
            while (SystemClock.elapsedRealtime() < manager.state.value.endAtElapsed) {
                delay((manager.state.value.endAtElapsed - SystemClock.elapsedRealtime()).coerceIn(50, 1000))
            }
            val label = manager.state.value.nextLabel
            postDoneNotification(label, manager.state.value.workoutId)
            // Le verrou de veille est conservé jusqu'à la fin de la sonnerie.
            ringing = true
            launch(NonCancellable) {
                try {
                    alert()
                } finally {
                    ringing = false
                    if (!manager.state.value.running) stopSelfIfIdle()
                }
            }
            manager.onCountdownFinished()
        }
    }

    private suspend fun alert() {
        val settings = settingsRepository.current()
        restAlert.play(sound = settings.timerSound, vibration = settings.timerVibration)
    }

    /** Ouvre l'application directement sur la séance en cours (sur l'exercice courant). */
    private fun contentIntent(workoutId: Long?): PendingIntent = PendingIntent.getActivity(
        this, 0,
        Intent(this, MainActivity::class.java)
            .setAction(MainActivity.ACTION_OPEN_WORKOUT)
            .putExtra(MainActivity.EXTRA_WORKOUT_ID, workoutId ?: -1L)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun formatClock(sec: Int) = "%d:%02d".format(sec / 60, sec % 60)

    private fun action(action: String, requestCode: Int): PendingIntent = PendingIntent.getService(
        this, requestCode, Intent(this, RestTimerService::class.java).setAction(action),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun buildCountdownNotification(state: be.noulez.body.timer.RestTimerState): Notification {
        if (state.paused) {
            return NotificationCompat.Builder(this, CHANNEL_COUNTDOWN)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(getString(R.string.timer_notification_paused_title))
                .setContentText(getString(R.string.timer_notification_paused_text, formatClock(state.remainingSec())))
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setSilent(true)
                .setCategory(NotificationCompat.CATEGORY_STOPWATCH)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setContentIntent(contentIntent(state.workoutId))
                .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
                .build()
        }
        val endWallClock = System.currentTimeMillis() + (state.endAtElapsed - SystemClock.elapsedRealtime()).coerceAtLeast(0)
        return NotificationCompat.Builder(this, CHANNEL_COUNTDOWN)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(getString(R.string.timer_notification_title))
            .setContentText(state.nextLabel.takeIf { it.isNotBlank() }?.let { getString(R.string.workout_rest_next, it) })
            .setWhen(endWallClock)
            .setShowWhen(true)
            .setUsesChronometer(true)
            .setChronometerCountDown(true)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_STOPWATCH)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(contentIntent(state.workoutId))
            .addAction(0, getString(R.string.workout_rest_minus), action(ACTION_MINUS, 1))
            .addAction(0, getString(R.string.workout_rest_plus), action(ACTION_PLUS, 2))
            .addAction(0, getString(R.string.workout_rest_skip), action(ACTION_SKIP, 3))
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    private fun postDoneNotification(nextLabel: String, workoutId: Long?) {
        val manager = NotificationManagerCompat.from(this)
        if (!manager.areNotificationsEnabled()) return
        val notification = NotificationCompat.Builder(this, CHANNEL_ALERT)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(getString(R.string.timer_notification_done_title))
            .setContentText(
                if (nextLabel.isBlank()) getString(R.string.timer_notification_done_generic)
                else getString(R.string.timer_notification_done_text, nextLabel),
            )
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setAutoCancel(true)
            .setTimeoutAfter(60_000)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(contentIntent(workoutId))
            .build()
        try {
            manager.notify(DONE_NOTIFICATION_ID, notification)
        } catch (_: SecurityException) {
            // Permission de notification refusée : la vibration et le son ont déjà signalé la fin.
        }
    }

    /** Arrêt du service, sauf pendant la sonnerie de fin (qui le relance ensuite). */
    private var ringing = false

    private fun stopSelfIfIdle() {
        if (ringing) return
        releaseWakeLock()
        stopSelf()
    }

    private fun acquireWakeLock(timeoutMs: Long) {
        releaseWakeLock()
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "NoulezBody:RestTimer").apply {
            setReferenceCounted(false)
            acquire(timeoutMs.coerceIn(1_000, 30 * 60_000))
        }
    }

    private fun releaseWakeLock() {
        wakeLock?.takeIf { it.isHeld }?.release()
        wakeLock = null
    }

    override fun onDestroy() {
        releaseWakeLock()
        super.onDestroy()
    }

    companion object {
        const val CHANNEL_COUNTDOWN = "rest_timer"
        const val CHANNEL_ALERT = "rest_timer_done"
        const val NOTIFICATION_ID = 42
        const val DONE_NOTIFICATION_ID = 43
        const val ACTION_MINUS = "be.noulez.body.timer.MINUS"
        const val ACTION_PLUS = "be.noulez.body.timer.PLUS"
        const val ACTION_SKIP = "be.noulez.body.timer.SKIP"

        fun createChannels(context: Context) {
            val nm = context.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_COUNTDOWN, context.getString(R.string.timer_channel_name), NotificationManager.IMPORTANCE_LOW).apply {
                    description = context.getString(R.string.timer_channel_description)
                    setShowBadge(false)
                },
            )
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ALERT, context.getString(R.string.timer_alert_channel_name), NotificationManager.IMPORTANCE_HIGH).apply {
                    description = context.getString(R.string.timer_alert_channel_description)
                    // Son et vibration gérés par l'application selon les réglages.
                    setSound(null, null)
                    enableVibration(false)
                },
            )
        }
    }
}
