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
import android.net.NetworkCapabilities
import android.net.NetworkRequest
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.net.InetAddress
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

class HopVpnService : VpnService() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var connectionJob: Job? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    @Volatile
    private var tunInterface: ParcelFileDescriptor? = null

    @Volatile
    private var sshManager: SshTunnelManager? = null

    @Volatile
    private var tunForwarder: TunForwarder? = null

    @Volatile
    private var lastConfigId: Long = -1L

    @Volatile
    private var activeUnderlyingNetwork: Network? = null

    private val manualStopRequested = AtomicBoolean(true)
    private val sessionGeneration = AtomicLong(0L)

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

        manualStopRequested.set(false)
        val gen = sessionGeneration.incrementAndGet()
        connectionJob?.cancel()
        connectionJob = serviceScope.launch {
            val resolvedConfig = resolveTargetConfig(explicitConfigId)
            if (resolvedConfig == null) {
                VpnStateHolder.log(LogLevel.WARN, "No saved SSH config found to connect")
                updateNotification("No SSH config · Open xConnect")
                return@launch
            }
            lastConfigId = resolvedConfig.id
            connectWithAutoRecovery(resolvedConfig, gen)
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

    private suspend fun connectWithAutoRecovery(config: SshConfigEntity, gen: Long) {
        registerUnderlyingNetworkMonitor(gen)
        var backoffMs = 1_500L

        while (!manualStopRequested.get() && sessionGeneration.get() == gen && serviceScope.isActive) {
            val connected = establishSessionOnce(config, gen)
            if (!connected) {
                if (manualStopRequested.get() || sessionGeneration.get() != gen) break
                delay(backoffMs)
                backoffMs = (backoffMs * 2L).coerceAtMost(8_000L)
                continue
            }

            backoffMs = 1_500L
            // Monitor tunnel health continuously; auto-reconnect immediately if SSH drops
            while (!manualStopRequested.get() && sessionGeneration.get() == gen && serviceScope.isActive) {
                delay(3_000L)
                if (manualStopRequested.get() || sessionGeneration.get() != gen) break
                val alive = sshManager?.isConnected() == true
                if (!alive) {
                    VpnStateHolder.log(LogLevel.WARN, "SSH link interrupted; reconnecting automatically...")
                    updateNotification("Reconnecting: ${config.name}...")
                    break
                }
            }
        }
    }

    private suspend fun establishSessionOnce(config: SshConfigEntity, gen: Long): Boolean {
        if (manualStopRequested.get() || sessionGeneration.get() != gen) return false
        cleanupResources()

        val routeLabel = if (config.useRelay && config.relayHost.isNotBlank()) {
            "${config.relayHost}:22 → ${config.finalHost}:22"
        } else {
            "${config.finalHost}:22"
        }

        return try {
            VpnStateHolder.setConnecting(
                configId = config.id,
                configName = config.name,
                routeLabel = routeLabel,
            )
            updateNotification("Connecting: ${config.name}...")
            VpnStateHolder.log(
                LogLevel.INFO,
                "Connecting xConnect (${config.name}) via $routeLabel",
            )

            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val underlyingNetwork = resolvePhysicalActiveNetwork(cm)
            activeUnderlyingNetwork = underlyingNetwork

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
            val resolvedEntryIp = resolveHostIp(entryHost, underlyingNetwork)
            manager.connect(config, resolvedEntryIp)

            if (manualStopRequested.get() || sessionGeneration.get() != gen) {
                cleanupResources()
                return false
            }

            VpnStateHolder.registerTunnelPingProbe {
                val startNs = System.nanoTime()
                val channel = manager.openDirectTcpChannel("www.google.com", 443, timeoutMs = 6_000)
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
            VpnStateHolder.log(LogLevel.SUCCESS, "Tunnel active via $routeLabel")
            true
        } catch (t: Throwable) {
            val message = t.message ?: t.javaClass.simpleName
            VpnStateHolder.log(LogLevel.ERROR, "Tunnel failed: $message")
            VpnStateHolder.setError(message)
            cleanupResources()
            updateNotification("Reconnecting: $message")
            false
        }
    }

    private fun resolvePhysicalActiveNetwork(cm: ConnectivityManager): Network? {
        val active = cm.activeNetwork
        if (active != null) {
            val caps = cm.getNetworkCapabilities(active)
            if (caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)) {
                return active
            }
        }
        @Suppress("DEPRECATION")
        return cm.allNetworks.firstOrNull { net ->
            val caps = cm.getNetworkCapabilities(net)
            caps != null &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
        }
    }

    private fun registerUnderlyingNetworkMonitor(gen: Long) {
        unregisterNetworkMonitor()
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            .build()

        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                if (manualStopRequested.get() || sessionGeneration.get() != gen) return
                val current = activeUnderlyingNetwork
                if (current != null && current != network) {
                    VpnStateHolder.log(LogLevel.INFO, "Network changed; refreshing SSH tunnel...")
                    runCatching { sshManager?.disconnect() }
                }
            }

            override fun onLost(network: Network) {
                if (manualStopRequested.get() || sessionGeneration.get() != gen) return
                if (activeUnderlyingNetwork == network) {
                    VpnStateHolder.log(LogLevel.WARN, "Underlying network lost; waiting to reconnect...")
                    runCatching { sshManager?.disconnect() }
                }
            }
        }
        networkCallback = callback
        runCatching { cm.registerNetworkCallback(request, callback) }
    }

    private fun unregisterNetworkMonitor() {
        val cb = networkCallback ?: return
        networkCallback = null
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        runCatching { cm.unregisterNetworkCallback(cb) }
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
            .setMtu(1500)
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
        manualStopRequested.set(true)
        sessionGeneration.incrementAndGet()
        connectionJob?.cancel()
        unregisterNetworkMonitor()
        cleanupResources()
        VpnStateHolder.setDisconnected()
        VpnStateHolder.log(LogLevel.INFO, "VPN stopped (service running in standby)")
        updateNotification("Standby · Disconnected")
    }

    private fun exitServiceCompletely() {
        manualStopRequested.set(true)
        sessionGeneration.incrementAndGet()
        connectionJob?.cancel()
        unregisterNetworkMonitor()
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
        unregisterNetworkMonitor()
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
