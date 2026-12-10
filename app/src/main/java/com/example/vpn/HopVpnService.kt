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
import com.example.data.SshConfigEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.net.InetAddress

class HopVpnService : VpnService() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var connectionJob: Job? = null
    private var tunInterface: ParcelFileDescriptor? = null
    private var sshManager: SshTunnelManager? = null
    private var tunForwarder: TunForwarder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_DISCONNECT -> {
                stopTunnel(resetError = false)
                stopSelf()
                return START_NOT_STICKY
            }

            ACTION_CONNECT -> {
                val configId = intent.getLongExtra(EXTRA_CONFIG_ID, -1L)
                if (configId <= 0L) {
                    VpnStateHolder.setError("Invalid server configuration")
                    stopSelf()
                    return START_NOT_STICKY
                }
                startTunnel(configId)
                return START_STICKY
            }
        }
        return START_NOT_STICKY
    }

    private fun startTunnel(configId: Long) {
        connectionJob?.cancel()
        cleanupResources()

        createNotificationChannel()
        val notification = buildNotification("Connecting SSH tunnel...")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }

        connectionJob = serviceScope.launch {
            try {
                val dao = HopDatabase.getInstance(applicationContext).sshConfigDao()
                val config = dao.getConfigById(configId)
                    ?: throw IllegalStateException("Saved configuration #$configId not found")

                val routeLabel = if (config.useRelay && config.relayHost.isNotBlank()) {
                    "${config.relayHost}:22 → ${config.finalHost}:22"
                } else {
                    "${config.finalHost}:22"
                }

                VpnStateHolder.setConnecting(
                    configId = config.id,
                    configName = config.name,
                    routeLabel = routeLabel,
                )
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
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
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

    private fun stopTunnel(resetError: Boolean) {
        connectionJob?.cancel()
        cleanupResources()
        if (!resetError) {
            VpnStateHolder.setDisconnected()
            VpnStateHolder.log(LogLevel.INFO, "VPN disconnected")
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
    }

    private fun cleanupResources() {
        runCatching { tunForwarder?.stop() }
        tunForwarder = null
        runCatching { tunInterface?.close() }
        tunInterface = null
        runCatching { sshManager?.disconnect() }
        sshManager = null
    }

    private fun updateNotification(text: String) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIFICATION_ID, buildNotification(text))
    }

    private fun buildNotification(statusText: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val disconnectIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, HopVpnService::class.java).apply { action = ACTION_DISCONNECT },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(statusText)
            .setSmallIcon(R.drawable.ic_xconnect_logo)
            .setOngoing(true)
            .setContentIntent(openIntent)
            .addAction(0, "Disconnect", disconnectIntent)
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "xConnect VPN Status",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "Persistent notification for active SSH VPN tunnel"
            }
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(channel)
        }
    }

    override fun onRevoke() {
        stopTunnel(resetError = false)
        stopSelf()
        super.onRevoke()
    }

    override fun onDestroy() {
        cleanupResources()
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        const val ACTION_CONNECT = "com.example.vpn.ACTION_CONNECT"
        const val ACTION_DISCONNECT = "com.example.vpn.ACTION_DISCONNECT"
        const val EXTRA_CONFIG_ID = "extra_config_id"
        private const val CHANNEL_ID = "hoptunnel_vpn_channel"
        private const val NOTIFICATION_ID = 2201
    }
}
