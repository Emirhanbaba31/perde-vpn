package app.perde.vpn.core.tunnel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigInteger
import java.net.InetAddress

class CidrSubtractorTest {

    @Test
    fun lanBypassExcludesPrivateAndMulticastIpv4AndPreservesPublicIps() {
        val cidrs = CidrSubtractor.subtractIpv4(
            universe = listOf("0.0.0.0/0"),
            excludes = CidrSubtractor.IPV4_LAN_AND_MULTICAST_EXCLUDES,
        )

        val mustExclude = listOf(
            "10.0.0.1",
            "10.255.255.254",
            "172.16.0.1",
            "172.31.255.254",
            "192.168.0.1",
            "192.168.1.254",
            "169.254.1.1",
            "224.0.0.251",
            "239.255.255.250",
        )
        val mustInclude = listOf(
            "1.1.1.1",
            "8.8.8.8",
            "9.255.255.255",
            "11.0.0.1",
            "162.159.192.1",
            "172.15.255.255",
            "172.32.0.1",
            "188.114.96.1",
            "192.167.255.255",
            "192.169.0.1",
        )

        for (ip in mustExclude) {
            assertFalse("Expected $ip to be excluded", matchesAnyIpv4(ip, cidrs))
        }
        for (ip in mustInclude) {
            assertTrue("Expected $ip to be included", matchesAnyIpv4(ip, cidrs))
        }

        // Verify zero overlaps and exact total host count
        val intervals = cidrs.map(::parseIpv4Interval).sortedBy { it.first }
        for (i in 1 until intervals.size) {
            assertTrue("Overlapping CIDRs found", intervals[i - 1].second < intervals[i].first)
        }
        val excludedCount =
            (1L shl 24) + // 10.0.0.0/8
                (1L shl 20) + // 172.16.0.0/12
                (1L shl 16) + // 192.168.0.0/16
                (1L shl 16) + // 169.254.0.0/16
                (1L shl 28) // 224.0.0.0/4
        val totalCovered = intervals.sumOf { (it.second - it.first) + 1L }
        assertEquals((1L shl 32) - excludedCount, totalCovered)
    }

    @Test
    fun lanBypassExcludesPrivateAndMulticastIpv6AndPreservesPublicIps() {
        val cidrs = CidrSubtractor.subtractIpv6(
            universe = listOf("::/0"),
            excludes = CidrSubtractor.IPV6_LAN_AND_MULTICAST_EXCLUDES,
        )

        val mustExclude = listOf("fe80::1", "fc00::1", "fd12:3456::1", "ff02::1")
        val mustInclude = listOf("2606:4700:4700::1111", "2001:4860:4860::8888")

        for (ip in mustExclude) {
            assertFalse("Expected $ip to be excluded", matchesAnyIpv6(ip, cidrs))
        }
        for (ip in mustInclude) {
            assertTrue("Expected $ip to be included", matchesAnyIpv6(ip, cidrs))
        }
    }

    private fun parseIpv4Interval(cidr: String): Pair<Long, Long> {
        val (ipStr, prefixStr) = cidr.split("/")
        val prefix = prefixStr.toInt()
        val bytes = InetAddress.getByName(ipStr).address
        var ip = 0L
        for (b in bytes) ip = (ip shl 8) or (b.toLong() and 0xFF)
        val size = if (prefix == 0) (1L shl 32) else (1L shl (32 - prefix))
        return ip to (ip + size - 1L)
    }

    private fun matchesAnyIpv4(ipStr: String, cidrs: List<String>): Boolean {
        val bytes = InetAddress.getByName(ipStr).address
        var ip = 0L
        for (b in bytes) ip = (ip shl 8) or (b.toLong() and 0xFF)
        return cidrs.any {
            val (start, end) = parseIpv4Interval(it)
            ip in start..end
        }
    }

    private fun matchesAnyIpv6(ipStr: String, cidrs: List<String>): Boolean {
        val ip = BigInteger(1, InetAddress.getByName(ipStr).address)
        return cidrs.any { cidr ->
            val (netStr, prefixStr) = cidr.split("/")
            val prefix = prefixStr.toInt()
            val start = BigInteger(1, InetAddress.getByName(netStr).address)
            val size = BigInteger.ONE.shiftLeft(128 - prefix)
            val end = start.add(size).subtract(BigInteger.ONE)
            ip >= start && ip <= end
        }
    }
}
