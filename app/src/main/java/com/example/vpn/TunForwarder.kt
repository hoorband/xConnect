// app/src/main/java/com/example/vpn/TunForwarder.kt
package com.example.vpn

import com.jcraft.jsch.ChannelDirectTCPIP
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.FileDescriptor
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.TreeMap
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import kotlin.random.Random

class TunForwarder(
    private val tunFd: FileDescriptor,
    private val sshManager: SshTunnelManager,
    @Suppress("UNUSED_PARAMETER")
    private val scope: CoroutineScope,
) {
    private data class TcpFlowKey(
        val srcIp: Int,
        val srcPort: Int,
        val dstIp: Int,
        val dstPort: Int,
    )

    private data class CachedDnsEntry(
        val wireResponse: ByteArray,
        val expiresAtMs: Long,
    )

    private class TcpFlowSession(
        val key: TcpFlowKey,
        var clientNextSeq: Long,
        var serverSeq: Long,
        @Volatile var remoteWindow: Int,
        @Volatile var lastActiveMs: Long = System.currentTimeMillis(),
        @Volatile var closed: Boolean = false,
        @Volatile var channel: ChannelDirectTCPIP? = null,
        val outboundChannel: Channel<ByteArray> = Channel(capacity = OUTBOUND_QUEUE_CAPACITY),
        val outOfOrderSegments: TreeMap<Long, ByteArray> = TreeMap(::compareSeqUnsigned),
        var readerJob: Job? = null,
        var writerJob: Job? = null,
    )

    private val ioExecutor = Executors.newCachedThreadPool()
    private val ioDispatcher = ioExecutor.asCoroutineDispatcher()
    private val forwarderScope = CoroutineScope(SupervisorJob() + ioDispatcher)

    private val tunInput = FileInputStream(tunFd)
    private val tunOutput = FileOutputStream(tunFd)
    private val tunWriteChannel = Channel<ByteArray>(capacity = TUN_WRITE_QUEUE_CAPACITY)
    private val tcpFlows = ConcurrentHashMap<TcpFlowKey, TcpFlowSession>()
    private val dnsCache = ConcurrentHashMap<String, CachedDnsEntry>()

    @Volatile
    private var running = true

    fun start(): Job {
        forwarderScope.launch {
            try {
                for (packet in tunWriteChannel) {
                    if (!running) break
                    runCatching {
                        tunOutput.write(packet)
                        VpnStateHolder.addTrafficBytes(inDelta = packet.size.toLong(), outDelta = 0L)
                    }
                }
            } catch (_: Throwable) {
                // TUN closed
            }
        }

        val reaperJob = forwarderScope.launch {
            while (isActive && running) {
                delay(30_000L)
                val now = System.currentTimeMillis()
                tcpFlows.entries.forEach { (key, flow) ->
                    val channelClosed = flow.channel?.isClosed == true
                    val idleExpired = now - flow.lastActiveMs > FLOW_IDLE_TIMEOUT_MS
                    if (channelClosed || idleExpired) {
                        closeTcpFlow(key, flow, sendRst = !channelClosed)
                    }
                }
                if (dnsCache.size > MAX_DNS_CACHE_ENTRIES) {
                    dnsCache.entries.removeIf { it.value.expiresAtMs <= now }
                }
            }
        }

        return forwarderScope.launch {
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
                                forwarderScope.launch {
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
        if (!running) return
        running = false
        tcpFlows.entries.forEach { (key, flow) ->
            closeTcpFlow(key, flow, sendRst = false)
        }
        tcpFlows.clear()
        dnsCache.clear()
        tunWriteChannel.close()
        forwarderScope.cancel()
        runCatching { ioExecutor.shutdownNow() }
    }

    private suspend fun handleDnsQuery(
        ip: PacketUtils.IpHeader,
        udp: PacketUtils.UdpHeader,
        dnsQuery: ByteArray,
    ) {
        val hostName = PacketUtils.extractDnsQuestionName(dnsQuery) ?: "unknown"
        val qType = PacketUtils.extractDnsQuestionType(dnsQuery)
        val cacheKey = "$qType:${hostName.lowercase()}"
        val now = System.currentTimeMillis()

        val cached = dnsCache[cacheKey]
        if (cached != null && cached.expiresAtMs > now && cached.wireResponse.size >= 12 && dnsQuery.size >= 2) {
            val copy = cached.wireResponse.copyOf()
            copy[0] = dnsQuery[0]
            copy[1] = dnsQuery[1]
            VpnStateHolder.recordDnsQuery(hostName, 1L)
            enqueueTunWrite(
                PacketUtils.buildIpUdpPacket(
                    srcIp = ip.dstIp,
                    dstIp = ip.srcIp,
                    srcPort = udp.dstPort,
                    dstPort = udp.srcPort,
                    payload = copy,
                ),
            )
            return
        }

        val startMs = System.currentTimeMillis()
        val responseWire = try {
            val destDnsServer = PacketUtils.intToIpString(ip.dstIp).let {
                if (it.startsWith("10.8.")) "8.8.8.8" else it
            }
            val resp = queryDnsOverSshTcp(destDnsServer, dnsQuery)
            val latencyMs = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
            VpnStateHolder.recordDnsQuery(hostName, latencyMs)
            val ttlSec = PacketUtils.extractDnsMinTtlSeconds(resp)
            if (ttlSec > 0L && dnsCache.size < MAX_DNS_CACHE_ENTRIES) {
                dnsCache[cacheKey] = CachedDnsEntry(
                    wireResponse = resp,
                    expiresAtMs = System.currentTimeMillis() + ttlSec * 1_000L,
                )
            }
            resp
        } catch (_: Throwable) {
            PacketUtils.buildDnsServfailResponse(dnsQuery)
        }

        enqueueTunWrite(
            PacketUtils.buildIpUdpPacket(
                srcIp = ip.dstIp,
                dstIp = ip.srcIp,
                srcPort = udp.dstPort,
                dstPort = udp.srcPort,
                payload = responseWire,
            ),
        )
    }

    private fun queryDnsOverSshTcp(dnsServerIp: String, dnsQuery: ByteArray): ByteArray {
        val channel = sshManager.openDirectTcpChannel(dnsServerIp, 53, timeoutMs = DNS_CHANNEL_TIMEOUT_MS)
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

    private fun handleTcpPacket(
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
            tunWriteChannel.trySend(rst)
            return
        }

        session.lastActiveMs = System.currentTimeMillis()
        session.remoteWindow = tcp.window

        if (tcp.payloadLength > 0) {
            val payload = packet.copyOfRange(tcp.payloadOffset, tcp.payloadOffset + tcp.payloadLength)
            val diff = compareSeqUnsigned(tcp.seqNum, session.clientNextSeq)

            if (diff == 0) {
                enqueueClientBytes(session, payload)
                session.clientNextSeq = (session.clientNextSeq + payload.size.toLong()) and 0xFFFFFFFFL
                drainOutOfOrderSegments(session)
            } else if (diff > 0 && diff <= MAX_OOO_BYTES && session.outOfOrderSegments.size < MAX_OOO_SEGMENTS) {
                // Future segment arrived out-of-order: buffer it instead of dropping
                session.outOfOrderSegments[tcp.seqNum] = payload
            } else if (diff < 0) {
                // Retransmission or partial overlap: accept only trailing unreceived bytes if any
                val overlap = -diff
                if (overlap < payload.size) {
                    val freshTail = payload.copyOfRange(overlap, payload.size)
                    enqueueClientBytes(session, freshTail)
                    session.clientNextSeq = (session.clientNextSeq + freshTail.size.toLong()) and 0xFFFFFFFFL
                    drainOutOfOrderSegments(session)
                }
            }
            sendAckImmediate(key, session)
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
            tunWriteChannel.trySend(finAck)
            closeTcpFlow(key, session, sendRst = false)
        }
    }

    private fun drainOutOfOrderSegments(session: TcpFlowSession) {
        while (session.outOfOrderSegments.isNotEmpty()) {
            val firstEntry = session.outOfOrderSegments.firstEntry() ?: break
            val segSeq = firstEntry.key
            val segData = firstEntry.value
            val diff = compareSeqUnsigned(segSeq, session.clientNextSeq)
            if (diff > 0) {
                break
            }
            session.outOfOrderSegments.remove(segSeq)
            if (diff == 0) {
                enqueueClientBytes(session, segData)
                session.clientNextSeq = (session.clientNextSeq + segData.size.toLong()) and 0xFFFFFFFFL
            } else {
                val overlap = -diff
                if (overlap < segData.size) {
                    val tail = segData.copyOfRange(overlap, segData.size)
                    enqueueClientBytes(session, tail)
                    session.clientNextSeq = (session.clientNextSeq + tail.size.toLong()) and 0xFFFFFFFFL
                }
            }
        }
    }

    private fun enqueueClientBytes(session: TcpFlowSession, data: ByteArray) {
        if (!session.closed && running) {
            session.outboundChannel.trySend(data)
        }
    }

    private fun openUpstreamTcpSession(key: TcpFlowKey, session: TcpFlowSession) {
        forwarderScope.launch {
            val destHost = PacketUtils.intToIpString(key.dstIp)
            try {
                val channel = sshManager.openDirectTcpChannel(destHost, key.dstPort, timeoutMs = TCP_CHANNEL_TIMEOUT_MS)
                if (session.closed || !running) {
                    runCatching { channel.disconnect() }
                    return@launch
                }
                val chIn = channel.inputStream
                val chOut = channel.outputStream
                session.channel = channel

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
                enqueueTunWrite(synAck)

                // Dedicated writer coroutine with greedy batch coalescing
                session.writerJob = forwarderScope.launch {
                    val batchBuf = ByteArrayOutputStream(32_768)
                    try {
                        for (firstChunk in session.outboundChannel) {
                            if (session.closed || !running) break
                            batchBuf.reset()
                            batchBuf.write(firstChunk)
                            while (batchBuf.size() < 32_768) {
                                val next = session.outboundChannel.tryReceive().getOrNull() ?: break
                                batchBuf.write(next)
                            }
                            chOut.write(batchBuf.toByteArray())
                            chOut.flush()
                        }
                    } catch (_: Throwable) {
                        if (!session.closed && running) {
                            closeTcpFlow(key, session, sendRst = true)
                        }
                    }
                }

                // Dedicated reader coroutine
                session.readerJob = forwarderScope.launch {
                    pumpUpstreamToTun(key, session, chIn)
                }
            } catch (_: Throwable) {
                closeTcpFlow(key, session, sendRst = true)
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
                var waits = 0
                while (session.remoteWindow in 0 until 512 && waits < 5 && !session.closed && running) {
                    delay(10L)
                    waits++
                }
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
                    enqueueTunWrite(finPacket)
                    closeTcpFlow(key, session, sendRst = false)
                    break
                }
                if (count > 0) {
                    session.lastActiveMs = System.currentTimeMillis()
                    val dataPacket = PacketUtils.buildIpTcpPacket(
                        srcIp = key.dstIp,
                        dstIp = key.srcIp,
                        srcPort = key.dstPort,
                        dstPort = key.srcPort,
                        seqNum = session.serverSeq,
                        ackNum = session.clientNextSeq,
                        flags = PacketUtils.TCP_PSH or PacketUtils.TCP_ACK,
                        payload = readBuf,
                        payloadOffset = 0,
                        payloadLength = count,
                    )
                    session.serverSeq = (session.serverSeq + count.toLong()) and 0xFFFFFFFFL
                    enqueueTunWrite(dataPacket)
                }
            }
        } catch (_: Throwable) {
            if (!session.closed && running) {
                closeTcpFlow(key, session, sendRst = true)
            }
        }
    }

    private fun sendAckImmediate(key: TcpFlowKey, session: TcpFlowSession) {
        val ackPacket = PacketUtils.buildIpTcpPacket(
            srcIp = key.dstIp,
            dstIp = key.srcIp,
            srcPort = key.dstPort,
            dstPort = key.srcPort,
            seqNum = session.serverSeq,
            ackNum = session.clientNextSeq,
            flags = PacketUtils.TCP_ACK,
        )
        tunWriteChannel.trySend(ackPacket)
    }

    private suspend fun enqueueTunWrite(packet: ByteArray) {
        if (running) {
            runCatching { tunWriteChannel.send(packet) }
        }
    }

    private fun closeTcpFlow(key: TcpFlowKey, session: TcpFlowSession, sendRst: Boolean) {
        if (session.closed) return
        session.closed = true
        tcpFlows.remove(key, session)
        session.outboundChannel.close()
        session.writerJob?.cancel()
        session.readerJob?.cancel()
        runCatching { session.channel?.disconnect() }
        if (sendRst && running) {
            val rst = PacketUtils.buildIpTcpPacket(
                srcIp = key.dstIp,
                dstIp = key.srcIp,
                srcPort = key.dstPort,
                dstPort = key.srcPort,
                seqNum = session.serverSeq,
                ackNum = session.clientNextSeq,
                flags = PacketUtils.TCP_RST or PacketUtils.TCP_ACK,
            )
            tunWriteChannel.trySend(rst)
        }
    }

    companion object {
        private const val TCP_MSS = 1460
        private const val FLOW_IDLE_TIMEOUT_MS = 300_000L
        private const val DNS_CHANNEL_TIMEOUT_MS = 5_000
        private const val TCP_CHANNEL_TIMEOUT_MS = 8_000
        private const val OUTBOUND_QUEUE_CAPACITY = 256
        private const val TUN_WRITE_QUEUE_CAPACITY = 1024
        private const val MAX_OOO_BYTES = 262_144
        private const val MAX_OOO_SEGMENTS = 64
        private const val MAX_DNS_CACHE_ENTRIES = 512

        private fun compareSeqUnsigned(a: Long, b: Long): Int {
            return ((a - b).toInt())
        }
    }
}
