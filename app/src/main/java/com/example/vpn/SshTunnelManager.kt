// app/src/main/java/com/example/vpn/SshTunnelManager.kt
package com.example.vpn

import android.net.Network
import android.net.VpnService
import com.example.data.SshConfigEntity
import com.jcraft.jsch.ChannelDirectTCPIP
import com.jcraft.jsch.JSch
import com.jcraft.jsch.Session
import com.jcraft.jsch.SocketFactory as JSchSocketFactory
import org.bouncycastle.jce.provider.BouncyCastleProvider
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.security.Security

class SshTunnelManager(
    private val vpnService: VpnService,
    private val underlyingNetwork: Network? = null,
    private val selfDisallowed: Boolean = false,
) {
    private var relaySession: Session? = null
    private var finalSession: Session? = null

    init {
        if (Security.getProvider(BouncyCastleProvider.PROVIDER_NAME) == null) {
            Security.addProvider(BouncyCastleProvider())
        }
    }

    fun connect(config: SshConfigEntity, resolvedEntryHost: String) {
        disconnect()
        val jsch = JSch()
        val protectedFactory = ProtectedSocketFactory(vpnService, underlyingNetwork, selfDisallowed)

        if (config.useRelay && config.relayHost.isNotBlank()) {
            VpnStateHolder.log(
                LogLevel.INFO,
                "Connecting to Relay SSH ${config.relayHost}:$SSH_PORT as ${config.username}...",
            )
            val jump = jsch.getSession(config.username, resolvedEntryHost, SSH_PORT).apply {
                setPassword(config.password)
                setSocketFactory(protectedFactory)
                configureSessionDefaults(this)
            }
            jump.connect(CONNECT_TIMEOUT_MS)
            relaySession = jump
            VpnStateHolder.log(LogLevel.SUCCESS, "Relay SSH authenticated (${config.relayHost}:$SSH_PORT)")

            val localForwardPort = jump.setPortForwardingL("127.0.0.1", 0, config.finalHost, SSH_PORT)
            VpnStateHolder.log(
                LogLevel.INFO,
                "ProxyJump tunnel established via 127.0.0.1:$localForwardPort -> ${config.finalHost}:$SSH_PORT",
            )

            val target = jsch.getSession(config.username, "127.0.0.1", localForwardPort).apply {
                setPassword(config.password)
                configureSessionDefaults(this)
            }
            target.connect(CONNECT_TIMEOUT_MS)
            finalSession = target
            VpnStateHolder.log(
                LogLevel.SUCCESS,
                "Final SSH authenticated via ProxyJump (${config.finalHost}:$SSH_PORT)",
            )
        } else {
            VpnStateHolder.log(
                LogLevel.INFO,
                "Connecting directly to SSH ${config.finalHost}:$SSH_PORT as ${config.username}...",
            )
            val direct = jsch.getSession(config.username, resolvedEntryHost, SSH_PORT).apply {
                setPassword(config.password)
                setSocketFactory(protectedFactory)
                configureSessionDefaults(this)
            }
            direct.connect(CONNECT_TIMEOUT_MS)
            finalSession = direct
            VpnStateHolder.log(
                LogLevel.SUCCESS,
                "Direct SSH authenticated (${config.finalHost}:$SSH_PORT)",
            )
        }
    }

    fun isConnected(): Boolean {
        val finalOk = finalSession?.isConnected == true
        val relayOk = relaySession == null || relaySession?.isConnected == true
        return finalOk && relayOk
    }

    @Throws(IOException::class)
    fun openDirectTcpChannel(destHost: String, destPort: Int): ChannelDirectTCPIP {
        val session = finalSession
            ?: throw IOException("SSH session is not connected")
        if (!session.isConnected) {
            throw IOException("SSH session disconnected")
        }
        return try {
            val channel = session.openChannel("direct-tcpip") as ChannelDirectTCPIP
            channel.setHost(destHost)
            channel.setPort(destPort)
            channel.setOrgIPAddress("10.8.0.2")
            channel.setOrgPort(0)
            channel.connect(CHANNEL_TIMEOUT_MS)
            channel
        } catch (t: Throwable) {
            throw IOException("Failed to open SSH direct-tcpip to $destHost:$destPort: ${t.message}", t)
        }
    }

    fun disconnect() {
        runCatching { finalSession?.disconnect() }
        runCatching { relaySession?.disconnect() }
        finalSession = null
        relaySession = null
    }

    private fun configureSessionDefaults(session: Session) {
        session.setConfig("StrictHostKeyChecking", "no")
        session.setConfig("PreferredAuthentications", "password,keyboard-interactive")
        session.setConfig("Compression", "none")
        session.setServerAliveInterval(15_000)
        session.setServerAliveCountMax(3)
    }

    private class ProtectedSocketFactory(
        private val vpnService: VpnService,
        private val underlyingNetwork: Network?,
        private val selfDisallowed: Boolean,
    ) : JSchSocketFactory {
        override fun createSocket(host: String, port: Int): Socket {
            val socket = Socket()
            socket.bind(InetSocketAddress(0))
            val protected = vpnService.protect(socket)
            if (!protected) {
                val boundToUnderlying = runCatching {
                    underlyingNetwork?.bindSocket(socket)
                    underlyingNetwork != null
                }.getOrDefault(false)

                if (!boundToUnderlying && !selfDisallowed) {
                    socket.close()
                    throw IOException("VpnService.protect() failed for SSH socket")
                }
                VpnStateHolder.log(
                    LogLevel.WARN,
                    "VpnService.protect() returned false; proceeding via ${if (boundToUnderlying) "underlying network" else "disallowed app UID"}",
                )
            }
            socket.tcpNoDelay = true
            socket.connect(InetSocketAddress(host, port), CONNECT_TIMEOUT_MS)
            return socket
        }

        override fun getInputStream(socket: Socket): InputStream = socket.getInputStream()

        override fun getOutputStream(socket: Socket): OutputStream = socket.getOutputStream()
    }

    companion object {
        const val SSH_PORT = 22
        private const val CONNECT_TIMEOUT_MS = 15_000
        private const val CHANNEL_TIMEOUT_MS = 10_000
    }
}
