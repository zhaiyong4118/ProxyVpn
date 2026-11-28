package com.sam.andy.proxyvpn.vpn

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.VpnService
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.core.graphics.createBitmap
import com.sam.andy.proxyvpn.MainActivity
import com.sam.andy.proxyvpn.R
import com.sam.andy.proxyvpn.data.ProxyConfigRepository
import com.sam.andy.proxyvpn.model.ProxyEngineMode
import com.sam.andy.proxyvpn.model.ProxyProfile

import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

class ProxyVpnService : VpnService() {

    private val engineExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "ProxyVpn-EngineWorker").apply { isDaemon = true }
    }
    private val operationSeq = AtomicLong(0L)

    @Volatile
    private var activeEngine: ProxyEngine? = null

    private val appIconBitmap: Bitmap? by lazy { renderAppIconBitmap() }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopVpnInternal()
                return START_NOT_STICKY
            }

            ACTION_START, ACTION_SWITCH_PROFILE, null -> {
                val profileId = intent?.getStringExtra(EXTRA_PROFILE_ID)
                startOrSwitchVpn(profileId)
                return START_STICKY
            }

            else -> return START_NOT_STICKY
        }
    }

    override fun onRevoke() {
        stopVpnInternal()
        super.onRevoke()
    }

    override fun onDestroy() {
        operationSeq.incrementAndGet()
        activeEngine?.stop()
        activeEngine = null
        engineExecutor.shutdownNow()
        if (VpnStateHolder.currentStatus.isActive) {
            VpnStateHolder.setDisconnected(this)
        }
        super.onDestroy()
    }

    private fun startOrSwitchVpn(requestedProfileId: String?) {
        val repository = ProxyConfigRepository.getInstance(this)
        val config = repository.currentState
        val profile = if (requestedProfileId != null) {
            config.profiles.firstOrNull { it.id == requestedProfileId } ?: config.selectedProfile
        } else {
            config.selectedProfile
        }

        if (profile == null) {
            VpnStateHolder.setError(this, null, config.engineMode, "请先新增并选择一个代理配置")
            stopSelf()
            return
        }

        // Satisfy Android foreground service requirement immediately on the main thread.
        ensureNotificationChannel()
        VpnStateHolder.setConnecting(this, profile, config.engineMode)
        startForegroundWithNotification(
            buildNotification(
                title = "正在连接 ${profile.name}",
                content = "${profile.endpoint} · ${profile.protocol.shortName}",
            )
        )

        val seq = operationSeq.incrementAndGet()
        engineExecutor.execute {
            if (seq != operationSeq.get()) return@execute

            activeEngine?.stop()
            activeEngine = null

            val engine: ProxyEngine = when (config.engineMode) {
                ProxyEngineMode.SYSTEM_PROXY -> SystemHttpProxyEngine()
                ProxyEngineMode.TUN_FORWARD -> TunForwardEngine()
            }

            val result = engine.start(this, profile, config.appFilter)
            if (seq != operationSeq.get()) {
                // Superseded by a newer start/stop request while starting.
                engine.stop()
                return@execute
            }

            when (result) {
                is EngineStartResult.Started -> {
                    activeEngine = engine
                    VpnStateHolder.setConnected(
                        context = this,
                        profile = profile,
                        engineMode = config.engineMode,
                        localBridgePort = result.localBridgePort,
                    )
                    val bridgeNote = result.localBridgePort?.let { " (本地桥 :$it)" }.orEmpty()
                    val notification = buildNotification(
                        title = "代理已开启 · ${profile.name}",
                        content = "${profile.endpoint} · ${profile.protocol.shortName}$bridgeNote · ${config.appFilter.summaryText()}",
                    )
                    startForegroundWithNotification(notification)
                }

                is EngineStartResult.Failed -> {
                    activeEngine = null
                    VpnStateHolder.setError(this, profile, config.engineMode, result.reason)
                    ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            }
        }
    }

    private fun stopVpnInternal() {
        val seq = operationSeq.incrementAndGet()
        VpnStateHolder.setDisconnected(this)
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        engineExecutor.execute {
            activeEngine?.stop()
            activeEngine = null
            if (seq == operationSeq.get()) {
                stopSelf()
            }
        }
    }

    private fun startForegroundWithNotification(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun ensureNotificationChannel() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        val existing = manager.getNotificationChannel(CHANNEL_ID)
        if (existing != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.vpn_notification_channel_name),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = getString(R.string.vpn_notification_channel_desc)
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(title: String, content: String): Notification {
        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPendingIntent = PendingIntent.getActivity(
            this,
            0,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val stopIntent = Intent(this, ProxyVpnService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPendingIntent = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_vpn_tile)
            .setColor(ContextCompat.getColor(this, R.color.notification_accent))
            .apply { appIconBitmap?.let { setLargeIcon(it) } }
            .setContentTitle(title)
            .setContentText(content)
            .setStyle(NotificationCompat.BigTextStyle().bigText(content))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setContentIntent(openPendingIntent)
            .addAction(
                R.drawable.ic_close,
                getString(R.string.vpn_disconnect_action),
                stopPendingIntent,
            )
            .build()
    }

    private fun renderAppIconBitmap(): Bitmap? {
        return runCatching {
            val drawable = runCatching { packageManager.getApplicationIcon(applicationInfo) }.getOrNull()
                ?: ContextCompat.getDrawable(this, R.mipmap.ic_launcher)
                ?: return null
            val width = resources.getDimensionPixelSize(android.R.dimen.notification_large_icon_width)
                .coerceAtLeast(128)
            val height = resources.getDimensionPixelSize(android.R.dimen.notification_large_icon_height)
                .coerceAtLeast(128)
            val bitmap = createBitmap(width, height)
            val canvas = Canvas(bitmap)
            drawable.setBounds(0, 0, width, height)
            drawable.draw(canvas)
            bitmap
        }.getOrNull()
    }

    companion object {
        const val ACTION_START = "com.sam.andy.proxyvpn.action.START"
        const val ACTION_STOP = "com.sam.andy.proxyvpn.action.STOP"
        const val ACTION_SWITCH_PROFILE = "com.sam.andy.proxyvpn.action.SWITCH_PROFILE"
        const val EXTRA_PROFILE_ID = "extra_profile_id"

        private const val CHANNEL_ID = "proxy_vpn_status_channel"
        private const val NOTIFICATION_ID = 1001

        fun start(context: Context, profile: ProxyProfile? = null) {
            val intent = Intent(context, ProxyVpnService::class.java).apply {
                action = ACTION_START
                profile?.id?.let { putExtra(EXTRA_PROFILE_ID, it) }
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun switchProfile(context: Context, profileId: String) {
            val intent = Intent(context, ProxyVpnService::class.java).apply {
                action = ACTION_SWITCH_PROFILE
                putExtra(EXTRA_PROFILE_ID, profileId)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, ProxyVpnService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }
    }
}
