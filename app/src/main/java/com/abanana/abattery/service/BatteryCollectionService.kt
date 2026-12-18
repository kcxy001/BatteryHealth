package com.abanana.abattery.service

import android.app.AlarmManager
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
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import com.abanana.abattery.R
import com.abanana.abattery.data.monitor.BatteryMonitorRepository
import com.abanana.abattery.data.monitor.MonitorPreferences
import com.abanana.abattery.presentation.main.MainActivity
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive

/** Coroutine delays pause during suspend; wake-up alarms maintain idle sampling. */
@AndroidEntryPoint
class BatteryCollectionService : Service() {

    @Inject
    lateinit var repository: BatteryMonitorRepository

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val powerManager: PowerManager? get() = getSystemService(PowerManager::class.java)
    private var lastNotifUpdateMs = 0L
    private val alerts by lazy { BatteryAlertController(this) }
    private val cadenceChanges = Channel<Unit>(Channel.CONFLATED)

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val screenOn = intent?.action == Intent.ACTION_SCREEN_ON
            scope.launch {
                repository.onSample(screenOn = screenOn)
                syncIdleAlarm()
                cadenceChanges.trySend(Unit)
            }
        }
    }

    private val powerReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            scope.launch {
                repository.onSample(screenOn = powerManager?.isInteractive ?: false)
                syncIdleAlarm()
                cadenceChanges.trySend(Unit)
            }
        }
    }

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            scope.launch {
                alerts.evaluate(intent, repository.state.value.openSessionStartTs)
                repository.onSampleThrottled(powerManager?.isInteractive ?: false)
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        createChannel()
        startInForeground()
        if (!MonitorPreferences.enabled(this)) {
            stopSelf()
            return
        }
        repository.markRunning(true)
        registerReceivers()
        scope.launch {
            repository.adoptOpenSessionsIfNeeded()
            MonitorPreferences.observeSettings(this@BatteryCollectionService).collectLatest {
                syncIdleAlarm()
                while (isActive && MonitorPreferences.enabled(this@BatteryCollectionService)) {
                    val screenOn = powerManager?.isInteractive ?: false
                    repository.onSampleThrottled(screenOn)
                    alerts.evaluate(readBatteryIntent(), repository.state.value.openSessionStartTs)
                    repository.pruneIfNeeded()
                    syncIdleAlarm()
                    val now = System.currentTimeMillis()
                    if (now - lastNotifUpdateMs >= NOTIF_UPDATE_MS) {
                        lastNotifUpdateMs = now
                        notificationManager().notify(NOTIFICATION_ID, buildNotification())
                    }
                    // A screen/plug boundary must shorten an existing long standby wait.
                    withTimeoutOrNull(repository.currentIntervalMs()) { cadenceChanges.receive() }
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!MonitorPreferences.enabled(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        when (intent?.action) {
            ACTION_STOP -> {
                MonitorPreferences.setEnabled(this, false)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_REFRESH_NOTIFICATION -> {
                createChannel()
                startInForeground()
            }
            ACTION_IDLE_TICK -> {
                scope.launch {
                    repository.onSampleThrottled(powerManager?.isInteractive ?: false)
                    repository.pruneIfNeeded()
                    syncIdleAlarm()
                }
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        idleAlarmManager()?.cancel(idleAlarmPendingIntent())
        scope.cancel()
        for (r in listOf(screenReceiver, powerReceiver, batteryReceiver)) {
            try {
                unregisterReceiver(r)
            } catch (_: IllegalArgumentException) {
            }
        }
        repository.markRunning(false)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun registerReceivers() {
        val screenFilter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
        }
        val powerFilter = IntentFilter().apply {
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
        }
        val batteryFilter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(screenReceiver, screenFilter, Context.RECEIVER_NOT_EXPORTED)
            registerReceiver(powerReceiver, powerFilter, Context.RECEIVER_NOT_EXPORTED)
            registerReceiver(batteryReceiver, batteryFilter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            registerReceiver(screenReceiver, screenFilter)
            @Suppress("DEPRECATION")
            registerReceiver(powerReceiver, powerFilter)
            @Suppress("DEPRECATION")
            registerReceiver(batteryReceiver, batteryFilter)
        }
    }

    private fun syncIdleAlarm() {
        val am = idleAlarmManager() ?: return
        val screenOn = powerManager?.isInteractive ?: false
        val charging = repository.state.value.charging
        if (!screenOn && MonitorPreferences.enabled(this)) {
            am.setAndAllowWhileIdle(
                AlarmManager.ELAPSED_REALTIME_WAKEUP,
                SystemClock.elapsedRealtime() + MonitorPreferences.settings(this).intervalMs(charging, screenOn),
                idleAlarmPendingIntent(),
            )
        } else {
            am.cancel(idleAlarmPendingIntent())
        }
    }

    private fun idleAlarmManager(): AlarmManager? = getSystemService(AlarmManager::class.java)

    private fun readBatteryIntent(): Intent? = if (Build.VERSION.SDK_INT >= 33) {
        registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED), Context.RECEIVER_NOT_EXPORTED)
    } else {
        @Suppress("DEPRECATION")
        registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
    }

    private fun idleAlarmPendingIntent(): PendingIntent =
        PendingIntent.getService(
            this,
            1,
            Intent(this, BatteryCollectionService::class.java).setAction(ACTION_IDLE_TICK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    private fun startInForeground() {
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun buildNotification(): Notification {
        val chargingLine = repository.notificationLine()
        val text = chargingLine
            ?: getString(R.string.notif_text_idle)
        val contentIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val hidden = repository.hidePersistentNotification()
        return NotificationCompat.Builder(
            this,
            if (hidden) CHANNEL_ID_HIDDEN else CHANNEL_ID,
        )
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(getString(R.string.notif_title))
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(contentIntent)
            .setPriority(if (hidden) NotificationCompat.PRIORITY_MIN else NotificationCompat.PRIORITY_LOW)
            .build()
    }

    private fun createChannel() {
        val nm = notificationManager()
        // Both channels are created once and never deleted: deleting a channel
        // that a foreground service is attached to throws SecurityException
        // (MIUI 12.5 enforces this on Android 11; AOSP since 14). The hide
        // preference switches between the two channels instead.
        createChannelIfMissing(nm, CHANNEL_ID, NotificationManager.IMPORTANCE_LOW)
        createChannelIfMissing(nm, CHANNEL_ID_HIDDEN, NotificationManager.IMPORTANCE_MIN)
    }

    private fun createChannelIfMissing(nm: NotificationManager, id: String, importance: Int) {
        if (nm.getNotificationChannel(id) != null) return
        val channel = NotificationChannel(id, getString(R.string.notif_channel_name), importance)
        channel.setShowBadge(false)
        nm.createNotificationChannel(channel)
    }

    private fun notificationManager(): NotificationManager =
        getSystemService(NotificationManager::class.java)

    companion object {
        const val ACTION_STOP = "com.abanana.abattery.action.STOP_MONITOR"
        const val ACTION_REFRESH_NOTIFICATION = "com.abanana.abattery.action.REFRESH_NOTIFICATION"
        const val ACTION_IDLE_TICK = "com.abanana.abattery.action.IDLE_TICK"
        const val CHANNEL_ID = "battery_monitor"
        const val CHANNEL_ID_HIDDEN = "battery_monitor_hidden"
        private const val NOTIFICATION_ID = 1001
        private const val NOTIF_UPDATE_MS = 60_000L
    }
}
