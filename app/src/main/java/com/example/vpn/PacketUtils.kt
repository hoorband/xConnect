// app/src/main/java/com/example/vpn/PacketUtils.kt
package com.example.vpn

import java.net.InetAddress
import java.nio.ByteBuffer
import kotlin.random.Random

object PacketUtils {
    const val PROTO_TCP = 6
    const val PROTO_UDP = 17

    const val TCP_FIN = 0x01
    const val TCP_SYN = 0x02
    const val TCP_RST = 0x04
    const val TCP_PSH = 0x08
    const val TCP_ACK = 0x10

    data class IpHeader(
        val version: Int,
        val ihlBytes: Int,
        val totalLength: Int,
        val protocol: Int,
        val srcIp: Int,
        val dstIp: Int,
    ) {
        val payloadOffset: Int get() = ihlBytes
        val payloadLength: Int get() = (totalLength - ihlBytes).coerceAtLeast(0)
    }

    data class UdpHeader(
        val srcPort: Int,
        val dstPort: Int,
        val length: Int,
        val payloadOffset: Int,
        val payloadLength: Int,
    )

    data class TcpHeader(
        val srcPort: Int,
        val dstPort: Int,
        val seqNum: Long,
        val ackNum: Long,
        val dataOffsetBytes: Int,
        val flags: Int,
        val window: Int,
        val payloadOffset: Int,
        val payloadLength: Int,
    ) {
        fun hasFlag(flag: Int): Boolean = (flags and flag) != 0
    }

    fun parseIpHeader(packet: ByteArray, length: Int): IpHeader? {
        if (length < 20) return null
        val version = (packet[0].toInt() ushr 4) and 0x0F
        if (version != 4) return null
        val ihlBytes = (packet[0].toInt() and 0x0F) * 4
        if (ihlBytes < 20 || ihlBytes > length) return null
        val totalLength = ((packet[2].toInt() and 0xFF) shl 8) or (packet[3].toInt() and 0xFF)
        if (totalLength < ihlBytes || totalLength > length) return null
        val protocol = packet[9].toInt() and 0xFF
        val srcIp = readInt(packet, 12)
        val dstIp = readInt(packet, 16)
        return IpHeader(
            version = version,
            ihlBytes = ihlBytes,
            totalLength = totalLength,
            protocol = protocol,
            srcIp = srcIp,
            dstIp = dstIp,
        )
    }

    fun parseUdpHeader(packet: ByteArray, ip: IpHeader): UdpHeader? {
        if (ip.payloadLength < 8) return null
        val offset = ip.payloadOffset
        val srcPort = readUShort(packet, offset)
        val dstPort = readUShort(packet, offset + 2)
        val udpLength = readUShort(packet, offset + 4)
        if (udpLength < 8 || udpLength > ip.payloadLength) return null
        return UdpHeader(
            srcPort = srcPort,
            dstPort = dstPort,
            length = udpLength,
            payloadOffset = offset + 8,
            payloadLength = udpLength - 8,
        )
    }

    fun parseTcpHeader(packet: ByteArray, ip: IpHeader): TcpHeader? {
        if (ip.payloadLength < 20) return null
        val offset = ip.payloadOffset
        val srcPort = readUShort(packet, offset)
        val dstPort = readUShort(packet, offset + 2)
        val seqNum = readUInt(packet, offset + 4)
        val ackNum = readUInt(packet, offset + 8)
        val dataOffsetBytes = ((packet[offset + 12].toInt() ushr 4) and 0x0F) * 4
        if (dataOffsetBytes < 20 || dataOffsetBytes > ip.payloadLength) return null
        val flags = packet[offset + 13].toInt() and 0x3F
        val window = readUShort(packet, offset + 14)
        return TcpHeader(
            srcPort = srcPort,
            dstPort = dstPort,
            seqNum = seqNum,
            ackNum = ackNum,
            dataOffsetBytes = dataOffsetBytes,
            flags = flags,
            window = window,
            payloadOffset = offset + dataOffsetBytes,
            payloadLength = ip.payloadLength - dataOffsetBytes,
        )
    }

    fun buildIpUdpPacket(
        srcIp: Int,
        dstIp: Int,
        srcPort: Int,
        dstPort: Int,
        payload: ByteArray,
    ): ByteArray {
        val udpLen = 8 + payload.size
        val totalLen = 20 + udpLen
        val buf = ByteArray(totalLen)

        writeIpHeader(buf, totalLen, PROTO_UDP, srcIp, dstIp)
        writeUShort(buf, 20, srcPort)
        writeUShort(buf, 22, dstPort)
        writeUShort(buf, 24, udpLen)
        writeUShort(buf, 26, 0)
        System.arraycopy(payload, 0, buf, 28, payload.size)

        val udpChecksum = computeTransportChecksum(
            srcIp = srcIp,
            dstIp = dstIp,
            protocol = PROTO_UDP,
            segment = buf,
            offset = 20,
            length = udpLen,
        )
        writeUShort(buf, 26, if (udpChecksum == 0) 0xFFFF else udpChecksum)
        return buf
    }

    fun buildIpTcpPacket(
        srcIp: Int,
        dstIp: Int,
        srcPort: Int,
        dstPort: Int,
        seqNum: Long,
        ackNum: Long,
        flags: Int,
        window: Int = 65535,
        payload: ByteArray = ByteArray(0),
        includeMssOption: Boolean = false,
        mssValue: Int = 1460,
        payloadOffset: Int = 0,
        payloadLength: Int = payload.size - payloadOffset,
    ): ByteArray {
        val safeLen = payloadLength.coerceAtLeast(0)
        val optionsLen = if (includeMssOption) 4 else 0
        val tcpHeaderLen = 20 + optionsLen
        val tcpLen = tcpHeaderLen + safeLen
        val totalLen = 20 + tcpLen
        val buf = ByteArray(totalLen)

        writeIpHeader(buf, totalLen, PROTO_TCP, srcIp, dstIp)
        writeUShort(buf, 20, srcPort)
        writeUShort(buf, 22, dstPort)
        writeUInt(buf, 24, seqNum)
        writeUInt(buf, 28, ackNum)
        buf[32] = (((tcpHeaderLen / 4) and 0x0F) shl 4).toByte()
        buf[33] = (flags and 0x3F).toByte()
        writeUShort(buf, 34, window.coerceIn(0, 65535))
        writeUShort(buf, 36, 0)
        writeUShort(buf, 38, 0)

        if (includeMssOption) {
            buf[40] = 0x02
            buf[41] = 0x04
            writeUShort(buf, 42, mssValue)
        }
        if (safeLen > 0) {
            System.arraycopy(payload, payloadOffset, buf, 20 + tcpHeaderLen, safeLen)
        }

        val tcpChecksum = computeTransportChecksum(
            srcIp = srcIp,
            dstIp = dstIp,
            protocol = PROTO_TCP,
            segment = buf,
            offset = 20,
            length = tcpLen,
        )
        writeUShort(buf, 36, tcpChecksum)
        return buf
    }

    fun intToIpString(ip: Int): String {
        val b1 = (ip ushr 24) and 0xFF
        val b2 = (ip ushr 16) and 0xFF
        val b3 = (ip ushr 8) and 0xFF
        val b4 = ip and 0xFF
        return "$b1.$b2.$b3.$b4"
    }

    fun ipStringToInt(ip: String): Int {
        val bytes = InetAddress.getByName(ip).address
        return readInt(bytes, 0)
    }

    fun extractDnsQuestionName(dns: ByteArray, offset: Int = 0, length: Int = dns.size): String? {
        if (length < 13) return null
        val qdCount = readUShort(dns, offset + 4)
        if (qdCount <= 0) return null
        var idx = offset + 12
        val end = offset + length
        val labels = mutableListOf<String>()
        while (idx < end) {
            val labelLen = dns[idx].toInt() and 0xFF
            idx++
            if (labelLen == 0) break
            if ((labelLen and 0xC0) != 0 || idx + labelLen > end) return null
            labels.add(String(dns, idx, labelLen, Charsets.UTF_8))
            idx += labelLen
        }
        return if (labels.isEmpty()) null else labels.joinToString(".")
    }

    fun extractDnsQuestionType(dns: ByteArray, offset: Int = 0, length: Int = dns.size): Int {
        if (length < 17) return 0
        val qdCount = readUShort(dns, offset + 4)
        if (qdCount <= 0) return 0
        val next = skipDnsName(dns, offset + 12) ?: return 0
        if (next + 4 > offset + length) return 0
        return readUShort(dns, next)
    }

    fun extractDnsMinTtlSeconds(dns: ByteArray, defaultTtl: Long = 90L): Long {
        if (dns.size < 12) return defaultTtl
        val rcode = dns[3].toInt() and 0x0F
        if (rcode != 0) return 0L
        val qdCount = readUShort(dns, 4)
        val anCount = readUShort(dns, 6)
        if (anCount <= 0) return 15L
        var idx = 12
        repeat(qdCount) {
            idx = skipDnsName(dns, idx) ?: return defaultTtl
            if (idx + 4 > dns.size) return defaultTtl
            idx += 4
        }
        var minTtl = Long.MAX_VALUE
        repeat(anCount) {
            idx = skipDnsName(dns, idx) ?: return minTtl.takeIf { it != Long.MAX_VALUE } ?: defaultTtl
            if (idx + 10 > dns.size) return minTtl.takeIf { it != Long.MAX_VALUE } ?: defaultTtl
            val ttl = readUInt(dns, idx + 4)
            val rdLength = readUShort(dns, idx + 8)
            idx += 10 + rdLength
            if (ttl in 1..minTtl) {
                minTtl = ttl
            }
        }
        return if (minTtl == Long.MAX_VALUE) defaultTtl else minTtl.coerceIn(30L, 300L)
    }

    fun buildDnsQueryPacket(domain: String, qType: Int = 1): ByteArray {
        val txId = Random.nextInt(1, 65535)
        val labels = domain.trim().trimEnd('.').split('.').filter { it.isNotEmpty() }
        val qNameLen = labels.sumOf { 1 + it.toByteArray(Charsets.UTF_8).size } + 1
        val buffer = ByteBuffer.allocate(12 + qNameLen + 4)
        buffer.putShort(txId.toShort())
        buffer.putShort(0x0100.toShort()) // Standard query with recursion desired
        buffer.putShort(1.toShort()) // QDCOUNT = 1
        buffer.putShort(0.toShort()) // ANCOUNT = 0
        buffer.putShort(0.toShort()) // NSCOUNT = 0
        buffer.putShort(0.toShort()) // ARCOUNT = 0
        for (label in labels) {
            val bytes = label.toByteArray(Charsets.UTF_8)
            buffer.put(bytes.size.toByte())
            buffer.put(bytes)
        }
        buffer.put(0.toByte())
        buffer.putShort(qType.toShort())
        buffer.putShort(1.toShort()) // IN class
        return buffer.array()
    }

    fun parseDnsARecordIps(dns: ByteArray): List<String> {
        if (dns.size < 12) return emptyList()
        val qdCount = readUShort(dns, 4)
        val anCount = readUShort(dns, 6)
        var idx = 12

        repeat(qdCount) {
            idx = skipDnsName(dns, idx) ?: return emptyList()
            if (idx + 4 > dns.size) return emptyList()
            idx += 4
        }

        val ips = mutableListOf<String>()
        repeat(anCount) {
            idx = skipDnsName(dns, idx) ?: return ips
            if (idx + 10 > dns.size) return ips
            val type = readUShort(dns, idx)
            val rdLength = readUShort(dns, idx + 8)
            idx += 10
            if (idx + rdLength > dns.size) return ips
            if (type == 1 && rdLength == 4) {
                val ip = "${dns[idx].toInt() and 0xFF}.${dns[idx + 1].toInt() and 0xFF}." +
                    "${dns[idx + 2].toInt() and 0xFF}.${dns[idx + 3].toInt() and 0xFF}"
                ips.add(ip)
            }
            idx += rdLength
        }
        return ips
    }

    fun buildDnsServfailResponse(query: ByteArray): ByteArray {
        if (query.size < 12) return query
        val copy = query.copyOf()
        copy[2] = ((copy[2].toInt() and 0x01) or 0x80).toByte() // QR = 1, preserve RD
        copy[3] = 0x82.toByte() // RA = 1, RCODE = 2 (SERVFAIL)
        copy[6] = 0
        copy[7] = 0
        copy[8] = 0
        copy[9] = 0
        copy[10] = 0
        copy[11] = 0
        return copy
    }

    private fun skipDnsName(dns: ByteArray, startIdx: Int): Int? {
        var idx = startIdx
        while (idx < dns.size) {
            val len = dns[idx].toInt() and 0xFF
            if (len == 0) return idx + 1
            if ((len and 0xC0) == 0xC0) {
                return if (idx + 2 <= dns.size) idx + 2 else null
            }
            idx += 1 + len
        }
        return null
    }

    private fun writeIpHeader(buf: ByteArray, totalLen: Int, protocol: Int, srcIp: Int, dstIp: Int) {
        buf[0] = 0x45.toByte()
        buf[1] = 0x00
        writeUShort(buf, 2, totalLen)
        writeUShort(buf, 4, Random.nextInt(1, 65535))
        writeUShort(buf, 6, 0x4000) // Don't Fragment
        buf[8] = 64.toByte() // TTL
        buf[9] = protocol.toByte()
        writeUShort(buf, 10, 0)
        writeInt(buf, 12, srcIp)
        writeInt(buf, 16, dstIp)
        val ipChecksum = computeChecksum(buf, 0, 20)
        writeUShort(buf, 10, ipChecksum)
    }

    fun computeChecksum(data: ByteArray, offset: Int, length: Int): Int {
        var sum = 0L
        var i = offset
        val end = offset + length
        while (i + 1 < end) {
            val word = ((data[i].toInt() and 0xFF) shl 8) or (data[i + 1].toInt() and 0xFF)
            sum += word
            i += 2
        }
        if (i < end) {
            sum += (data[i].toInt() and 0xFF) shl 8
        }
        while ((sum ushr 16) != 0L) {
            sum = (sum and 0xFFFFL) + (sum ushr 16)
        }
        return (sum.inv() and 0xFFFFL).toInt()
    }

    fun computeTransportChecksum(
        srcIp: Int,
        dstIp: Int,
        protocol: Int,
        segment: ByteArray,
        offset: Int,
        length: Int,
    ): Int {
        var sum = 0L
        sum += (srcIp ushr 16) and 0xFFFF
        sum += srcIp and 0xFFFF
        sum += (dstIp ushr 16) and 0xFFFF
        sum += dstIp and 0xFFFF
        sum += protocol and 0xFF
        sum += length and 0xFFFF

        var i = offset
        val end = offset + length
        while (i + 1 < end) {
            val word = ((segment[i].toInt() and 0xFF) shl 8) or (segment[i + 1].toInt() and 0xFF)
            sum += word
            i += 2
        }
        if (i < end) {
            sum += (segment[i].toInt() and 0xFF) shl 8
        }
        while ((sum ushr 16) != 0L) {
            sum = (sum and 0xFFFFL) + (sum ushr 16)
        }
        return (sum.inv() and 0xFFFFL).toInt()
    }

    private fun readUShort(buf: ByteArray, offset: Int): Int {
        return ((buf[offset].toInt() and 0xFF) shl 8) or (buf[offset + 1].toInt() and 0xFF)
    }

    private fun readInt(buf: ByteArray, offset: Int): Int {
        return ((buf[offset].toInt() and 0xFF) shl 24) or
            ((buf[offset + 1].toInt() and 0xFF) shl 16) or
            ((buf[offset + 2].toInt() and 0xFF) shl 8) or
            (buf[offset + 3].toInt() and 0xFF)
    }

    private fun readUInt(buf: ByteArray, offset: Int): Long {
        return readInt(buf, offset).toLong() and 0xFFFFFFFFL
    }

    private fun writeUShort(buf: ByteArray, offset: Int, value: Int) {
        buf[offset] = ((value ushr 8) and 0xFF).toByte()
        buf[offset + 1] = (value and 0xFF).toByte()
    }

    private fun writeInt(buf: ByteArray, offset: Int, value: Int) {
        buf[offset] = ((value ushr 24) and 0xFF).toByte()
        buf[offset + 1] = ((value ushr 16) and 0xFF).toByte()
        buf[offset + 2] = ((value ushr 8) and 0xFF).toByte()
        buf[offset + 3] = (value and 0xFF).toByte()
    }

    private fun writeUInt(buf: ByteArray, offset: Int, value: Long) {
        writeInt(buf, offset, (value and 0xFFFFFFFFL).toInt())
    }
}
