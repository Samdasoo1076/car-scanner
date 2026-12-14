package com.leejimin.carscanner.core

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import com.leejimin.carscanner.R
import com.leejimin.carscanner.ui.MainActivity

/**
 * 연결 유지용 포그라운드 서비스.
 *
 * 차에서 앱을 켜 둔 채 T맵 같은 내비게이션으로 넘어가면 화면 리스너가 사라져 폴링이 멈추고,
 * ELM327이 절전에 들어가 연결이 끊겼다. 이 서비스가 떠 있는 동안에는 앱이 백그라운드여도
 * [Vehicle]의 폴링 스레드가 핵심 PID를 계속 읽고(연결·주행 기록 유지), 상단 알림에
 * RPM · 냉각수 온도 · 속도 · 전압만 한 줄로 보여 준다.
 *
 * 알림은 조용한 채널(IMPORTANCE_LOW)이라 소리·진동이 없다. 지민님 요청대로 알림에는
 * 운전 중 필요한 **RPM과 배터리 전압**만 보여 준다. 알림을 누르면 앱이 열리고,
 * [연결 끊기] 액션으로 바로 정리할 수 있다.
 */
class VehicleKeepAliveService : Service(), Vehicle.Listener {

    private val throttle = KeepAlive.Throttle()
    private var notifications: NotificationManager? = null

    @Volatile private var rpm: Double? = null

    /** 연결이 한 번이라도 살아 있었는지. 시스템이 프로세스를 되살린 경우와 구분한다. */
    @Volatile private var seenActive = false

    /** [startForeground]를 이미 불렀는지. 그 전에는 알림을 갱신할 수 없다. */
    @Volatile private var foregroundStarted = false

    override fun onCreate() {
        super.onCreate()
        notifications = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        createChannel()
        // 폴링 스레드가 화면이 없어도 핵심 PID를 계속 읽게 한다.
        Vehicle.setKeepAlive(true)
        Vehicle.addListener(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == KeepAlive.ACTION_DISCONNECT) {
            Vehicle.disconnect()
            stopSelf()
            return START_NOT_STICKY
        }
        val phase = Vehicle.status.phase
        val active = phase == Vehicle.Phase.READY || phase == Vehicle.Phase.CONNECTING
        // 시스템이 프로세스를 되살린 경우(intent 없음) 살아 있는 연결이 없으면 바로 정리한다.
        if (intent == null && !active && !seenActive) {
            stopSelf()
            return START_NOT_STICKY
        }
        startForegroundSafely()
        publish(force = true)
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStatus(status: Vehicle.Status) {
        when (status.phase) {
            Vehicle.Phase.CONNECTING, Vehicle.Phase.READY -> {
                seenActive = true
                // 연결 직후에는 값이 아직 없으므로 자리(--)만 있는 알림을 바로 띄운다.
                publish(force = true)
            }
            Vehicle.Phase.IDLE, Vehicle.Phase.ERROR -> if (seenActive) stopSelf()
        }
    }

    override fun onSample(sample: Vehicle.Sample) {
        sample.values[0x0C]?.let { rpm = it }
        publish(force = false)
    }

    override fun onDestroy() {
        Vehicle.removeListener(this)
        Vehicle.setKeepAlive(false)
        if (foregroundStarted) {
            try { stopForeground(STOP_FOREGROUND_REMOVE) } catch (_: Exception) {}
            foregroundStarted = false
        }
        super.onDestroy()
    }

    // ------------------------------------------------------------------ notification

    private fun startForegroundSafely() {
        if (foregroundStarted) return
        try {
            val notification = buildNotification()
            // 연결된 기기(ELM327)와 대화하는 서비스임을 밝힌다. Android 14+는 타입이 맞아야 허용한다.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    KeepAlive.NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
                )
            } else {
                startForeground(KeepAlive.NOTIFICATION_ID, notification)
            }
            foregroundStarted = true
        } catch (_: Exception) {
            // 백그라운드 시작 제한 등으로 알림을 띄우지 못해도 앱이 죽지는 않게 한다.
            foregroundStarted = false
        }
    }

    /** 알림 갱신. [KeepAlive.Throttle]이 1초에 한 번보다 잦은 갱신을 막는다. */
    private fun publish(force: Boolean) {
        if (!foregroundStarted) return
        if (!force && !throttle.shouldPublish(SystemClock.elapsedRealtime())) return
        try {
            notifications?.notify(KeepAlive.NOTIFICATION_ID, buildNotification())
        } catch (_: Exception) {
        }
    }

    private fun buildNotification(): Notification {
        val status = Vehicle.status
        val line = KeepAlive.contentText(rpm, status.voltage)
        val builder = Notification.Builder(this, KeepAlive.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_vehicle)
            .setContentTitle(KeepAlive.title(status.demo))
            .setContentText(line)
            .setSubText(status.adapter.ifBlank { status.transportLabel })
            .setStyle(Notification.BigTextStyle().bigText(line))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setLocalOnly(true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setContentIntent(openAppIntent())
            .addAction(
                Notification.Action.Builder(
                    Icon.createWithResource(this, R.drawable.ic_stat_vehicle),
                    "연결 끊기",
                    disconnectIntent()
                ).build()
            )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            // 기본값은 10초 지연 표시다. 연결 상태는 바로 보여야 한다.
            builder.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
        }
        return builder.build()
    }

    private fun openAppIntent(): PendingIntent {
        val intent = Intent(this, MainActivity::class.java).apply {
            action = KeepAlive.ACTION_OPEN
            addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        return PendingIntent.getActivity(
            this, REQUEST_OPEN, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun disconnectIntent(): PendingIntent {
        val intent = Intent(this, VehicleKeepAliveService::class.java)
            .setAction(KeepAlive.ACTION_DISCONNECT)
        return PendingIntent.getService(
            this, REQUEST_DISCONNECT, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun createChannel() {
        val manager = notifications ?: return
        val channel = NotificationChannel(
            KeepAlive.CHANNEL_ID,
            "차량 연결 유지",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "앱이 백그라운드에 있어도 ELM327 연결을 유지하고 RPM·냉각수·속도·전압을 보여 줍니다."
            setShowBadge(false)
            enableVibration(false)
            setSound(null, null)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        manager.createNotificationChannel(channel)
    }

    companion object {
        private const val REQUEST_OPEN = 4103
        private const val REQUEST_DISCONNECT = 4104

        /** 연결을 시작할 때 부른다. 실패해도(권한·백그라운드 제한) 앱은 그대로 동작한다. */
        fun start(context: Context) {
            try {
                context.startForegroundService(Intent(context, VehicleKeepAliveService::class.java))
            } catch (_: Exception) {
            }
        }

        fun stop(context: Context) {
            try {
                context.stopService(Intent(context, VehicleKeepAliveService::class.java))
            } catch (_: Exception) {
            }
        }
    }
}
