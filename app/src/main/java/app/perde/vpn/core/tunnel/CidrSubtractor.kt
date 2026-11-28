package app.perde.vpn.core.tunnel

import java.math.BigInteger
import java.net.InetAddress

object CidrSubtractor {

    val IPV4_LAN_AND_MULTICAST_EXCLUDES: List<String> = listOf(
        "10.0.0.0/8",
        "172.16.0.0/12",
        "192.168.0.0/16",
        "169.254.0.0/16",
        "224.0.0.0/4",
    )

    val IPV6_LAN_AND_MULTICAST_EXCLUDES: List<String> = listOf(
        "fe80::/10",
        "fc00::/7",
        "ff00::/8",
    )

    private val cachedFullTunnelWithLanBypass: List<String> by lazy {
        subtractIpv4(listOf("0.0.0.0/0"), IPV4_LAN_AND_MULTICAST_EXCLUDES) +
            subtractIpv6(listOf("::/0"), IPV6_LAN_AND_MULTICAST_EXCLUDES)
    }

    fun fullTunnelWithLanBypass(): List<String> = cachedFullTunnelWithLanBypass

    fun subtractIpv4(universe: List<String>, excludes: List<String>): List<String> {
        return subtractGeneric(universe, excludes, bits = 32)
    }

    fun subtractIpv6(universe: List<String>, excludes: List<String>): List<String> {
        return subtractGeneric(universe, excludes, bits = 128)
    }

    private data class Interval(val start: BigInteger, val end: BigInteger)

    private fun subtractGeneric(
        universe: List<String>,
        excludes: List<String>,
        bits: Int,
    ): List<String> {
        var remaining = mergeIntervals(universe.map { parseCidr(it, bits) })
        val excludeIntervals = mergeIntervals(excludes.map { parseCidr(it, bits) })

        for (ex in excludeIntervals) {
            val next = mutableListOf<Interval>()
            for (r in remaining) {
                if (ex.end < r.start || ex.start > r.end) {
                    next += r
                } else {
                    if (ex.start > r.start) {
                        next += Interval(r.start, ex.start.subtract(BigInteger.ONE))
                    }
                    if (ex.end < r.end) {
                        next += Interval(ex.end.add(BigInteger.ONE), r.end)
                    }
                }
            }
            remaining = next
        }

        val result = mutableListOf<String>()
        for (interval in remaining) {
            decomposeToCidrs(interval.start, interval.end, bits, result)
        }
        return result
    }

    private fun parseCidr(cidr: String, bits: Int): Interval {
        val parts = cidr.trim().split("/")
        require(parts.size == 2) { "Invalid CIDR: $cidr" }
        val prefix = parts[1].toInt()
        require(prefix in 0..bits) { "Invalid prefix $prefix for $bits-bit CIDR" }
        val raw = BigInteger(1, InetAddress.getByName(parts[0]).address)
        val hostBits = bits - prefix
        val size = BigInteger.ONE.shiftLeft(hostBits)
        val mask = BigInteger.ONE.shiftLeft(bits).subtract(BigInteger.ONE)
            .xor(size.subtract(BigInteger.ONE))
        val start = raw.and(mask)
        val end = start.add(size).subtract(BigInteger.ONE)
        return Interval(start, end)
    }

    private fun mergeIntervals(intervals: List<Interval>): List<Interval> {
        if (intervals.isEmpty()) return emptyList()
        val sorted = intervals.sortedBy { it.start }
        val merged = mutableListOf(sorted.first())
        for (i in 1 until sorted.size) {
            val prev = merged.last()
            val curr = sorted[i]
            if (curr.start <= prev.end.add(BigInteger.ONE)) {
                merged[merged.lastIndex] = Interval(prev.start, maxOf(prev.end, curr.end))
            } else {
                merged += curr
            }
        }
        return merged
    }

    private fun decomposeToCidrs(
        startInit: BigInteger,
        end: BigInteger,
        bits: Int,
        out: MutableList<String>,
    ) {
        var curr = startInit
        while (curr <= end) {
            val maxAlignShift = if (curr == BigInteger.ZERO) bits else minOf(curr.lowestSetBit, bits)
            val remainingCount = end.subtract(curr).add(BigInteger.ONE)
            val maxRangeShift = remainingCount.bitLength() - 1
            val shift = minOf(maxAlignShift, maxRangeShift)
            val prefix = bits - shift
            out += "${formatAddress(curr, bits)}/$prefix"
            curr = curr.add(BigInteger.ONE.shiftLeft(shift))
        }
    }

    private fun formatAddress(value: BigInteger, bits: Int): String {
        val byteLen = bits / 8
        val raw = value.toByteArray()
        val padded = ByteArray(byteLen)
        val srcOffset = maxOf(0, raw.size - byteLen)
        val copyLen = minOf(raw.size, byteLen)
        System.arraycopy(raw, srcOffset, padded, byteLen - copyLen, copyLen)
        return InetAddress.getByAddress(padded).hostAddress
            ?: error("Unable to format IP address")
    }
}
