// app/src/main/java/com/example/vpn/TunForwarder.kt
package com.example.vpn

import com.jcraft.jsch.ChannelDirectTCPIP
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.FileDescriptor
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.ConcurrentHashMap
import kotlin.random.Random

class TunForwarder(
    private val tunFd: FileDescriptor,
    private val sshManager: SshTunnelManager,
    private val scope: CoroutineScope,
) {
    private data class TcpFlowKey(
        val srcIp: Int,
        val srcPort: Int,
        val dstIp: Int,
        val dstPort: Int,
    )

    private class TcpFlowSession(
        val key: TcpFlowKey,
        var clientNextSeq: Long,
        var serverSeq: Long,
        var remoteWindow: Int,
        @Volatile var lastActiveMs: Long = System.currentTimeMillis(),
        @Volatile var closed: Boolean = false,
        @Volatile var channel: ChannelDirectTCPIP? = null,
        @Volatile var channelInput: InputStream? = null,
        @Volatile var channelOutput: OutputStream? = null,
        val pendingPayloads: MutableList<ByteArray> = mutableListOf(),
        var readerJob: Job? = null,
        val writeLock: Mutex = Mutex(),
    )

    private val tunInput = FileInputStream(tunFd)
    private val tunOutput = FileOutputStream(tunFd)
    private val tunWriteMutex = Mutex()
    private val tcpFlows = ConcurrentHashMap<TcpFlowKey, TcpFlowSession>()

    @Volatile
    private var running = true

    fun start(): Job {
        val reaperJob = scope.launch(Dispatchers.IO) {
            while (isActive && running) {
                delay(15_000L)
                val now = System.currentTimeMillis()
                tcpFlows.entries.forEach { (key, flow) ->
                    if (now - flow.lastActiveMs > FLOW_IDLE_TIMEOUT_MS) {
                        closeTcpFlow(key, flow, sendRst = true)
                    }
                }
            }
        }

        return scope.launch(Dispatchers.IO) {
            val buffer = ByteArray(32_768)
            try {
                while (isActive && running) {
                    val read = tunInput.read(buffer)
                    if (read <= 0) continue
                    val packet = buffer.copyOf(read)
                    val ip = PacketUtils.parseIpHeader(packet, read) ?: continue
                    VpnStateHolder.addTrafficBytes(inDelta = 0L, outDelta = read.toLong())

                    when (ip.protocol) {
                        PacketUtils.PROTO_UDP -> {
                            val udp = PacketUtils.parseUdpHeader(packet, ip) ?: continue
                            if (udp.dstPort == 53 && udp.payloadLength > 0) {
                                val dnsQuery = packet.copyOfRange(
                                    udp.payloadOffset,
                                    udp.payloadOffset + udp.payloadLength,
                                )
                                scope.launch(Dispatchers.IO) {
                                    handleDnsQuery(ip, udp, dnsQuery)
                                }
                            }
                        }

                        PacketUtils.PROTO_TCP -> {
                            val tcp = PacketUtils.parseTcpHeader(packet, ip) ?: continue
                            handleTcpPacket(packet, ip, tcp)
                        }
                    }
                }
            } catch (t: Throwable) {
                if (running) {
                    VpnStateHolder.log(LogLevel.WARN, "TUN reader stopped: ${t.message}")
                }
            } finally {
                reaperJob.cancel()
                stop()
            }
        }
    }

    fun stop() {
        running = false
        tcpFlows.entries.forEach { (key, flow) ->
            closeTcpFlow(key, flow, sendRst = false)
        }
        tcpFlows.clear()
    }

    private suspend fun handleDnsQuery(
        ip: PacketUtils.IpHeader,
        udp: PacketUtils.UdpHeader,
        dnsQuery: ByteArray,
    ) {
        val hostName = PacketUtils.extractDnsQuestionName(dnsQuery) ?: "unknown"
        val startMs = System.currentTimeMillis()
        val responseWire = try {
            val destDnsServer = PacketUtils.intToIpString(ip.dstIp).let {
                if (it.startsWith("10.8.")) "8.8.8.8" else it
            }
            val resp = queryDnsOverSshTcp(destDnsServer, dnsQuery)
            val latencyMs = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
            VpnStateHolder.recordDnsQuery(hostName, latencyMs)
            resp
        } catch (t: Throwable) {
            VpnStateHolder.log(LogLevel.WARN, "DNS over SSH TCP failed for $hostName: ${t.message}")
            PacketUtils.buildDnsServfailResponse(dnsQuery)
        }

        val responsePacket = PacketUtils.buildIpUdpPacket(
            srcIp = ip.dstIp,
            dstIp = ip.srcIp,
            srcPort = udp.dstPort,
            dstPort = udp.srcPort,
            payload = responseWire,
        )
        writePacketToTun(responsePacket)
    }

    private fun queryDnsOverSshTcp(dnsServerIp: String, dnsQuery: ByteArray): ByteArray {
        val channel = sshManager.openDirectTcpChannel(dnsServerIp, 53)
        try {
            val out = DataOutputStream(channel.outputStream)
            out.writeShort(dnsQuery.size)
            out.write(dnsQuery)
            out.flush()

            val inp = DataInputStream(channel.inputStream)
            val respLen = inp.readUnsignedShort()
            if (respLen <= 0 || respLen > 65_535) {
                throw IOException("Invalid DNS TCP response length: $respLen")
            }
            val resp = ByteArray(respLen)
            inp.readFully(resp)
            return resp
        } finally {
            runCatching { channel.disconnect() }
        }
    }

    private suspend fun handleTcpPacket(
        packet: ByteArray,
        ip: PacketUtils.IpHeader,
        tcp: PacketUtils.TcpHeader,
    ) {
        val key = TcpFlowKey(
            srcIp = ip.srcIp,
            srcPort = tcp.srcPort,
            dstIp = ip.dstIp,
            dstPort = tcp.dstPort,
        )

        if (tcp.hasFlag(PacketUtils.TCP_RST)) {
            tcpFlows[key]?.let { closeTcpFlow(key, it, sendRst = false) }
            return
        }

        if (tcp.hasFlag(PacketUtils.TCP_SYN) && !tcp.hasFlag(PacketUtils.TCP_ACK)) {
            val expectedClientNext = (tcp.seqNum + 1L) and 0xFFFFFFFFL
            val existing = tcpFlows[key]
            if (existing != null && !existing.closed && existing.clientNextSeq == expectedClientNext) {
                return
            }
            existing?.let { closeTcpFlow(key, it, sendRst = false) }
            val initialServerSeq = Random.nextLong(100_000L, 2_000_000_000L)
            val session = TcpFlowSession(
                key = key,
                clientNextSeq = expectedClientNext,
                serverSeq = initialServerSeq,
                remoteWindow = tcp.window.coerceAtLeast(16_384),
            )
            tcpFlows[key] = session
            openUpstreamTcpSession(key, session)
            return
        }

        val session = tcpFlows[key] ?: run {
            val rst = PacketUtils.buildIpTcpPacket(
                srcIp = key.dstIp,
                dstIp = key.srcIp,
                srcPort = key.dstPort,
                dstPort = key.srcPort,
                seqNum = tcp.ackNum,
                ackNum = (tcp.seqNum + 1L) and 0xFFFFFFFFL,
                flags = PacketUtils.TCP_RST or PacketUtils.TCP_ACK,
            )
            writePacketToTun(rst)
            return
        }

        session.lastActiveMs = System.currentTimeMillis()
        session.remoteWindow = tcp.window.coerceAtLeast(4096)

        if (tcp.payloadLength > 0) {
            val payload = packet.copyOfRange(tcp.payloadOffset, tcp.payloadOffset + tcp.payloadLength)
            val expectedSeq = session.clientNextSeq
            if (tcp.seqNum == expectedSeq) {
                session.clientNextSeq = (expectedSeq + payload.size.toLong()) and 0xFFFFFFFFL
                forwardClientPayload(key, session, payload)
                sendAck(key, session)
            } else {
                sendAck(key, session)
            }
        }

        if (tcp.hasFlag(PacketUtils.TCP_FIN)) {
            session.clientNextSeq = (session.clientNextSeq + 1L) and 0xFFFFFFFFL
            val finAck = PacketUtils.buildIpTcpPacket(
                srcIp = key.dstIp,
                dstIp = key.srcIp,
                srcPort = key.dstPort,
                dstPort = key.srcPort,
                seqNum = session.serverSeq,
                ackNum = session.clientNextSeq,
                flags = PacketUtils.TCP_FIN or PacketUtils.TCP_ACK,
            )
            session.serverSeq = (session.serverSeq + 1L) and 0xFFFFFFFFL
            writePacketToTun(finAck)
            closeTcpFlow(key, session, sendRst = false)
        }
    }

    private fun openUpstreamTcpSession(key: TcpFlowKey, session: TcpFlowSession) {
        scope.launch(Dispatchers.IO) {
            val destHost = PacketUtils.intToIpString(key.dstIp)
            try {
                val channel = sshManager.openDirectTcpChannel(destHost, key.dstPort)
                if (session.closed || !running) {
                    runCatching { channel.disconnect() }
                    return@launch
                }
                val chIn = channel.inputStream
                val chOut = channel.outputStream
                session.channel = channel
                session.channelInput = chIn
                session.channelOutput = chOut

                val synAck = PacketUtils.buildIpTcpPacket(
                    srcIp = key.dstIp,
                    dstIp = key.srcIp,
                    srcPort = key.dstPort,
                    dstPort = key.srcPort,
                    seqNum = session.serverSeq,
                    ackNum = session.clientNextSeq,
                    flags = PacketUtils.TCP_SYN or PacketUtils.TCP_ACK,
                    includeMssOption = true,
                    mssValue = TCP_MSS,
                )
                session.serverSeq = (session.serverSeq + 1L) and 0xFFFFFFFFL
                writePacketToTun(synAck)

                session.writeLock.withLock {
                    if (session.pendingPayloads.isNotEmpty()) {
                        for (pending in session.pendingPayloads) {
                            chOut.write(pending)
                        }
                        chOut.flush()
                        session.pendingPayloads.clear()
                    }
                }

                session.readerJob = scope.launch(Dispatchers.IO) {
                    pumpUpstreamToTun(key, session, chIn)
                }
            } catch (t: Throwable) {
                VpnStateHolder.log(LogLevel.WARN, "TCP channel failed ($destHost:${key.dstPort}): ${t.message}")
                closeTcpFlow(key, session, sendRst = true)
            }
        }
    }

    private suspend fun forwardClientPayload(
        key: TcpFlowKey,
        session: TcpFlowSession,
        payload: ByteArray,
    ) {
        session.writeLock.withLock {
            val out = session.channelOutput
            if (out == null) {
                session.pendingPayloads.add(payload)
            } else {
                try {
                    out.write(payload)
                    out.flush()
                } catch (_: Throwable) {
                    closeTcpFlow(key, session, sendRst = true)
                }
            }
        }
    }

    private suspend fun pumpUpstreamToTun(
        key: TcpFlowKey,
        session: TcpFlowSession,
        chIn: InputStream,
    ) {
        val readBuf = ByteArray(TCP_MSS)
        try {
            while (!session.closed && running) {
                val count = chIn.read(readBuf)
                if (count < 0) {
                    val finPacket = PacketUtils.buildIpTcpPacket(
                        srcIp = key.dstIp,
                        dstIp = key.srcIp,
                        srcPort = key.dstPort,
                        dstPort = key.srcPort,
                        seqNum = session.serverSeq,
                        ackNum = session.clientNextSeq,
                        flags = PacketUtils.TCP_FIN or PacketUtils.TCP_ACK,
                    )
                    session.serverSeq = (session.serverSeq + 1L) and 0xFFFFFFFFL
                    writePacketToTun(finPacket)
                    closeTcpFlow(key, session, sendRst = false)
                    break
                }
                if (count > 0) {
                    session.lastActiveMs = System.currentTimeMillis()
                    val chunk = readBuf.copyOf(count)
                    val dataPacket = PacketUtils.buildIpTcpPacket(
                        srcIp = key.dstIp,
                        dstIp = key.srcIp,
                        srcPort = key.dstPort,
                        dstPort = key.srcPort,
                        seqNum = session.serverSeq,
                        ackNum = session.clientNextSeq,
                        flags = PacketUtils.TCP_PSH or PacketUtils.TCP_ACK,
                        payload = chunk,
                    )
                    session.serverSeq = (session.serverSeq + count.toLong()) and 0xFFFFFFFFL
                    writePacketToTun(dataPacket)
                }
            }
        } catch (_: Throwable) {
            if (!session.closed && running) {
                closeTcpFlow(key, session, sendRst = true)
            }
        }
    }

    private suspend fun sendAck(key: TcpFlowKey, session: TcpFlowSession) {
        val ackPacket = PacketUtils.buildIpTcpPacket(
            srcIp = key.dstIp,
            dstIp = key.srcIp,
            srcPort = key.dstPort,
            dstPort = key.srcPort,
            seqNum = session.serverSeq,
            ackNum = session.clientNextSeq,
            flags = PacketUtils.TCP_ACK,
        )
        writePacketToTun(ackPacket)
    }

    private suspend fun writePacketToTun(packet: ByteArray) {
        tunWriteMutex.withLock {
            runCatching {
                tunOutput.write(packet)
                VpnStateHolder.addTrafficBytes(inDelta = packet.size.toLong(), outDelta = 0L)
            }
        }
    }

    private fun closeTcpFlow(key: TcpFlowKey, session: TcpFlowSession, sendRst: Boolean) {
        if (session.closed) return
        session.closed = true
        tcpFlows.remove(key, session)
        session.readerJob?.cancel()
        runCatching { session.channel?.disconnect() }
        if (sendRst && running) {
            scope.launch(Dispatchers.IO) {
                val rst = PacketUtils.buildIpTcpPacket(
                    srcIp = key.dstIp,
                    dstIp = key.srcIp,
                    srcPort = key.dstPort,
                    dstPort = key.srcPort,
                    seqNum = session.serverSeq,
                    ackNum = session.clientNextSeq,
                    flags = PacketUtils.TCP_RST or PacketUtils.TCP_ACK,
                )
                writePacketToTun(rst)
            }
        }
    }

    companion object {
        private const val TCP_MSS = 1360
        private const val FLOW_IDLE_TIMEOUT_MS = 120_000L
    }
}
