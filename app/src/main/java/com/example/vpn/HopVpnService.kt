// app/src/main/java/com/example/vpn/HopVpnService.kt
package com.example.vpn

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import com.example.data.HopDatabase
import com.example.data.PreferencesRepository
import com.example.data.SshConfigEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.net.InetAddress

class HopVpnService : VpnService() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var connectionJob: Job? = null
    private var tunInterface: ParcelFileDescriptor? = null
    private var sshManager: SshTunnelManager? = null
    private var tunForwarder: TunForwarder? = null

    @Volatile
    private var lastConfigId: Long = -1L

    override fun onCreate() {
        super.onCreate()
        VpnStateHolder.setServiceRunning(true)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ensureForegroundNotification(statusText = buildCurrentStatusText())

        when (intent?.action) {
            ACTION_START_STANDBY -> {
                if (VpnStateHolder.telemetry.value.status == TunnelStatus.DISCONNECTED) {
                    updateNotification("Standby · Ready to connect")
                }
                return START_STICKY
            }

            ACTION_STOP, ACTION_DISCONNECT -> {
                stopTunnelKeepStandby()
                return START_STICKY
            }

            ACTION_EXIT -> {
                exitServiceCompletely()
                return START_NOT_STICKY
            }

            ACTION_CONNECT, ACTION_RECONNECT -> {
                val explicitId = intent.getLongExtra(EXTRA_CONFIG_ID, -1L)
                handleConnectRequest(explicitId)
                return START_STICKY
            }

            else -> {
                return START_STICKY
            }
        }
    }

    private fun handleConnectRequest(explicitConfigId: Long) {
        val prepareIntent = VpnService.prepare(this)
        if (prepareIntent != null) {
            VpnStateHolder.log(LogLevel.WARN, "VPN permission required; opening xConnect...")
            updateNotification("VPN permission required")
            val activityIntent = Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                putExtra(MainActivity.EXTRA_REQUEST_VPN_PERMISSION, true)
                if (explicitConfigId > 0L) {
                    putExtra(EXTRA_CONFIG_ID, explicitConfigId)
                }
            }
            runCatching { startActivity(activityIntent) }
            return
        }

        connectionJob?.cancel()
        connectionJob = serviceScope.launch {
            val resolvedConfig = resolveTargetConfig(explicitConfigId)
            if (resolvedConfig == null) {
                VpnStateHolder.log(LogLevel.WARN, "No saved SSH config found to connect")
                updateNotification("No SSH config · Open xConnect")
                return@launch
            }
            lastConfigId = resolvedConfig.id
            startTunnelWithConfig(resolvedConfig)
        }
    }

    private suspend fun resolveTargetConfig(explicitConfigId: Long): SshConfigEntity? {
        val dao = HopDatabase.getInstance(applicationContext).sshConfigDao()
        if (explicitConfigId > 0L) {
            dao.getConfigById(explicitConfigId)?.let { return it }
        }
        if (lastConfigId > 0L) {
            dao.getConfigById(lastConfigId)?.let { return it }
        }
        val preferredId = runCatching {
            PreferencesRepository(applicationContext).preferences.first().selectedConfigId
        }.getOrNull()
        if (preferredId != null && preferredId > 0L) {
            dao.getConfigById(preferredId)?.let { return it }
        }
        return dao.getLatestConfig()
    }

    private suspend fun startTunnelWithConfig(config: SshConfigEntity) {
        cleanupResources()

        val routeLabel = if (config.useRelay && config.relayHost.isNotBlank()) {
            "${config.relayHost}:22 → ${config.finalHost}:22"
        } else {
            "${config.finalHost}:22"
        }

        try {
            VpnStateHolder.setConnecting(
                configId = config.id,
                configName = config.name,
                routeLabel = routeLabel,
            )
            updateNotification("Connecting: ${config.name}...")
            VpnStateHolder.log(
                LogLevel.INFO,
                "Starting xConnect (${config.name}) | Standard DNS over SSH",
            )

            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val underlyingNetwork = cm.activeNetwork

            val (tun, selfDisallowed) = establishTunInterface(config, underlyingNetwork)
            tunInterface = tun

            val manager = SshTunnelManager(
                vpnService = this@HopVpnService,
                underlyingNetwork = underlyingNetwork,
                selfDisallowed = selfDisallowed,
            )
            sshManager = manager

            val entryHost = if (config.useRelay && config.relayHost.isNotBlank()) {
                config.relayHost
            } else {
                config.finalHost
            }
            VpnStateHolder.log(LogLevel.INFO, "Resolving $entryHost...")
            val resolvedEntryIp = resolveHostIp(entryHost, underlyingNetwork)
            VpnStateHolder.log(LogLevel.INFO, "Resolved $entryHost -> $resolvedEntryIp")

            manager.connect(config, resolvedEntryIp)

            VpnStateHolder.registerTunnelPingProbe {
                val startNs = System.nanoTime()
                val channel = manager.openDirectTcpChannel("www.google.com", 443)
                runCatching { channel.disconnect() }
                ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
            }

            val forwarder = TunForwarder(
                tunFd = tun.fileDescriptor,
                sshManager = manager,
                scope = serviceScope,
            )
            tunForwarder = forwarder
            forwarder.start()

            VpnStateHolder.setConnected()
            updateNotification("Connected: $routeLabel")
            VpnStateHolder.log(LogLevel.SUCCESS, "Full-device VPN active via $routeLabel (DNS over SSH TCP)")
        } catch (t: Throwable) {
            val message = t.message ?: t.javaClass.simpleName
            VpnStateHolder.log(LogLevel.ERROR, "Tunnel failed: $message")
            VpnStateHolder.setError(message)
            cleanupResources()
            // Keep persistent standby notification active unless user explicitly presses Exit
            updateNotification("Error: $message")
        }
    }

    private fun resolveHostIp(host: String, underlyingNetwork: Network?): String {
        val trimmed = host.trim()
        val fromUnderlying = runCatching {
            underlyingNetwork?.getAllByName(trimmed)?.firstOrNull()?.hostAddress
        }.getOrNull()
        return fromUnderlying ?: InetAddress.getByName(trimmed).hostAddress ?: trimmed
    }

    private fun establishTunInterface(
        config: SshConfigEntity,
        underlyingNetwork: Network?,
    ): Pair<ParcelFileDescriptor, Boolean> {
        val builder = Builder()
            .setSession("xConnect - ${config.name}")
            .setMtu(1400)
            .addAddress("10.8.0.2", 32)
            .addRoute("0.0.0.0", 0)
            .addDnsServer("8.8.8.8")
            .addDnsServer("1.1.1.1")
            .setBlocking(true)

        if (underlyingNetwork != null) {
            runCatching { builder.setUnderlyingNetworks(arrayOf(underlyingNetwork)) }
        }

        val selfDisallowed = runCatching {
            builder.addDisallowedApplication(packageName)
            true
        }.getOrDefault(false)

        val pfd = builder.establish()
            ?: throw IllegalStateException("Android VpnService.Builder.establish() returned null")
        return pfd to selfDisallowed
    }

    private fun stopTunnelKeepStandby() {
        connectionJob?.cancel()
        cleanupResources()
        VpnStateHolder.setDisconnected()
        VpnStateHolder.log(LogLevel.INFO, "VPN stopped (service running in standby)")
        updateNotification("Standby · Disconnected")
    }

    private fun exitServiceCompletely() {
        connectionJob?.cancel()
        cleanupResources()
        VpnStateHolder.setDisconnected()
        VpnStateHolder.setServiceRunning(false)
        VpnStateHolder.log(LogLevel.INFO, "Exited xConnect background service")
        VpnStateHolder.notifyAppExit()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun cleanupResources() {
        VpnStateHolder.registerTunnelPingProbe(null)
        runCatching { tunForwarder?.stop() }
        tunForwarder = null
        runCatching { tunInterface?.close() }
        tunInterface = null
        runCatching { sshManager?.disconnect() }
        sshManager = null
    }

    private fun ensureForegroundNotification(statusText: String) {
        createNotificationChannel()
        val notification = buildNotification(statusText)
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

    private fun buildCurrentStatusText(): String {
        val telemetry = VpnStateHolder.telemetry.value
        return when (telemetry.status) {
            TunnelStatus.CONNECTED -> "Connected: ${telemetry.routeLabel ?: telemetry.activeConfigName ?: "Active"}"
            TunnelStatus.CONNECTING -> "Connecting: ${telemetry.activeConfigName ?: "SSH tunnel"}..."
            TunnelStatus.ERROR -> "Error: ${telemetry.errorMessage ?: "Connection failed"}"
            TunnelStatus.DISCONNECTED -> "Standby · Ready to connect"
        }
    }

    private fun updateNotification(text: String) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIFICATION_ID, buildNotification(text))
    }

    private fun buildNotification(statusText: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            REQ_OPEN,
            Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        val status = VpnStateHolder.telemetry.value.status
        val isActiveOrRetrying = status == TunnelStatus.CONNECTED ||
            status == TunnelStatus.CONNECTING ||
            status == TunnelStatus.ERROR

        val connectActionLabel = if (isActiveOrRetrying) "Reconnect" else "Connect"
        val connectAction = PendingIntent.getService(
            this,
            REQ_CONNECT,
            Intent(this, HopVpnService::class.java).apply {
                action = if (isActiveOrRetrying) ACTION_RECONNECT else ACTION_CONNECT
                if (lastConfigId > 0L) {
                    putExtra(EXTRA_CONFIG_ID, lastConfigId)
                }
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        val stopAction = PendingIntent.getService(
            this,
            REQ_STOP,
            Intent(this, HopVpnService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        val exitAction = PendingIntent.getService(
            this,
            REQ_EXIT,
            Intent(this, HopVpnService::class.java).apply { action = ACTION_EXIT },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(statusText)
            .setSmallIcon(R.drawable.ic_xconnect_logo)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(openIntent)
            .addAction(0, connectActionLabel, connectAction)
            .addAction(0, "Stop", stopAction)
            .addAction(0, "Exit", exitAction)
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "xConnect VPN Service",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "Persistent background service and quick controls for xConnect"
            }
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(channel)
        }
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Keep the foreground service and active tunnel alive when the app UI is swiped away
        super.onTaskRemoved(rootIntent)
    }

    override fun onRevoke() {
        stopTunnelKeepStandby()
        super.onRevoke()
    }

    override fun onDestroy() {
        cleanupResources()
        VpnStateHolder.setServiceRunning(false)
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        const val ACTION_START_STANDBY = "com.example.vpn.ACTION_START_STANDBY"
        const val ACTION_CONNECT = "com.example.vpn.ACTION_CONNECT"
        const val ACTION_RECONNECT = "com.example.vpn.ACTION_RECONNECT"
        const val ACTION_STOP = "com.example.vpn.ACTION_STOP"
        const val ACTION_DISCONNECT = "com.example.vpn.ACTION_DISCONNECT"
        const val ACTION_EXIT = "com.example.vpn.ACTION_EXIT"
        const val EXTRA_CONFIG_ID = "extra_config_id"
        private const val CHANNEL_ID = "hoptunnel_vpn_channel"
        private const val NOTIFICATION_ID = 2201
        private const val REQ_OPEN = 10
        private const val REQ_CONNECT = 11
        private const val REQ_STOP = 12
        private const val REQ_EXIT = 13
    }
}
