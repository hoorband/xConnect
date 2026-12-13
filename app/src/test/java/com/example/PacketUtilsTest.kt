// app/src/test/java/com/example/PacketUtilsTest.kt
package com.example

import com.example.vpn.PacketUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PacketUtilsTest {

    @Test
    fun `build and parse IPv4 UDP DNS packet`() {
        val dnsQuery = PacketUtils.buildDnsQueryPacket("api.example.org")
        val parsedName = PacketUtils.extractDnsQuestionName(dnsQuery)
        assertEquals("api.example.org", parsedName)

        val srcIp = PacketUtils.ipStringToInt("10.8.0.2")
        val dstIp = PacketUtils.ipStringToInt("8.8.8.8")
        val rawPacket = PacketUtils.buildIpUdpPacket(
            srcIp = srcIp,
            dstIp = dstIp,
            srcPort = 54321,
            dstPort = 53,
            payload = dnsQuery,
        )

        val ip = PacketUtils.parseIpHeader(rawPacket, rawPacket.size)
        assertNotNull(ip)
        assertEquals(PacketUtils.PROTO_UDP, ip!!.protocol)
        assertEquals("10.8.0.2", PacketUtils.intToIpString(ip.srcIp))
        assertEquals("8.8.8.8", PacketUtils.intToIpString(ip.dstIp))

        val udp = PacketUtils.parseUdpHeader(rawPacket, ip)
        assertNotNull(udp)
        assertEquals(54321, udp!!.srcPort)
        assertEquals(53, udp.dstPort)
        assertEquals(dnsQuery.size, udp.payloadLength)
    }

    @Test
    fun `build and parse IPv4 TCP SYN-ACK packet with MSS option`() {
        val srcIp = PacketUtils.ipStringToInt("93.184.216.34")
        val dstIp = PacketUtils.ipStringToInt("10.8.0.2")
        val rawPacket = PacketUtils.buildIpTcpPacket(
            srcIp = srcIp,
            dstIp = dstIp,
            srcPort = 443,
            dstPort = 49152,
            seqNum = 123456L,
            ackNum = 789012L,
            flags = PacketUtils.TCP_SYN or PacketUtils.TCP_ACK,
            includeMssOption = true,
            mssValue = 1360,
        )

        val ip = PacketUtils.parseIpHeader(rawPacket, rawPacket.size)
        assertNotNull(ip)
        assertEquals(PacketUtils.PROTO_TCP, ip!!.protocol)

        val tcp = PacketUtils.parseTcpHeader(rawPacket, ip)
        assertNotNull(tcp)
        assertEquals(443, tcp!!.srcPort)
        assertEquals(49152, tcp.dstPort)
        assertEquals(123456L, tcp.seqNum)
        assertEquals(789012L, tcp.ackNum)
        assertTrue(tcp.hasFlag(PacketUtils.TCP_SYN))
        assertTrue(tcp.hasFlag(PacketUtils.TCP_ACK))
        assertEquals(24, tcp.dataOffsetBytes)
    }

    @Test
    fun `buildDnsServfailResponse preserves transaction id and sets rcode 2`() {
        val query = PacketUtils.buildDnsQueryPacket("test.example.com")
        val servfail = PacketUtils.buildDnsServfailResponse(query)
        assertEquals(query[0], servfail[0])
        assertEquals(query[1], servfail[1])
        assertEquals(0x82.toByte(), servfail[3])
    }

    @Test
    fun `buildIpTcpPacket slices payload using payloadOffset and payloadLength`() {
        val backing = byteArrayOf(9, 9, 1, 2, 3, 4, 8, 8)
        val packet = PacketUtils.buildIpTcpPacket(
            srcIp = PacketUtils.ipStringToInt("93.184.216.34"),
            dstIp = PacketUtils.ipStringToInt("10.8.0.2"),
            srcPort = 443,
            dstPort = 51000,
            seqNum = 100L,
            ackNum = 200L,
            flags = PacketUtils.TCP_ACK or PacketUtils.TCP_PSH,
            payload = backing,
            payloadOffset = 2,
            payloadLength = 4,
        )
        val ip = PacketUtils.parseIpHeader(packet, packet.size)!!
        val tcp = PacketUtils.parseTcpHeader(packet, ip)!!
        assertEquals(4, tcp.payloadLength)
        assertEquals(1, packet[tcp.payloadOffset].toInt())
        assertEquals(4, packet[tcp.payloadOffset + 3].toInt())
    }

    @Test
    fun `extractDnsQuestionType and extractDnsMinTtlSeconds parse query and answer TTL`() {
        val queryA = PacketUtils.buildDnsQueryPacket("google.com", qType = 1)
        val queryAaaa = PacketUtils.buildDnsQueryPacket("google.com", qType = 28)
        assertEquals(1, PacketUtils.extractDnsQuestionType(queryA))
        assertEquals(28, PacketUtils.extractDnsQuestionType(queryAaaa))

        // Build minimal DNS response with 1 question ("a.com") + 1 A record answer with TTL=120s
        val response = byteArrayOf(
            0x12, 0x34, // TxID
            0x81.toByte(), 0x80.toByte(), // Response, no error
            0x00, 0x01, // QDCOUNT = 1
            0x00, 0x01, // ANCOUNT = 1
            0x00, 0x00, 0x00, 0x00,
            // Question: 1 'a' 3 'c''o''m' 0, type A, class IN
            0x01, 'a'.code.toByte(), 0x03, 'c'.code.toByte(), 'o'.code.toByte(), 'm'.code.toByte(), 0x00,
            0x00, 0x01, 0x00, 0x01,
            // Answer: pointer 0xC00C, type A, class IN, TTL=120 (0x00000078), rdLen=4, 1.2.3.4
            0xC0.toByte(), 0x0C,
            0x00, 0x01, 0x00, 0x01,
            0x00, 0x00, 0x00, 0x78,
            0x00, 0x04,
            0x01, 0x02, 0x03, 0x04,
        )
        assertEquals(120L, PacketUtils.extractDnsMinTtlSeconds(response))
    }
}
