package app.perde.vpn.core.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.telephony.TelephonyManager
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicReference

class NetworkFingerprintProvider(
    context: Context,
) {
    private val appContext = context.applicationContext
    private val connectivityManager =
        appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    private val telephonyManager =
        appContext.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager

    fun currentNetworkKey(): String {
        val underlying = underlyingNetwork() ?: return "other"
        return computeKeyForNetwork(underlying)
    }

    fun observeUnderlyingNetworkChanges(onChanged: (String) -> Unit): AutoCloseable {
        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            .build()

        // Seed with the current active underlying key so initial callback floods and
        // RSSI/signal-strength capability churn on the same network never fire spurious changes.
        val lastEmittedKey = AtomicReference(currentNetworkKey())
        fun emitIfActiveKeyChanged() {
            val activeKey = currentNetworkKey()
            val previous = lastEmittedKey.getAndSet(activeKey)
            if (previous != activeKey) {
                onChanged(activeKey)
            }
        }

        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                emitIfActiveKeyChanged()
            }

            override fun onLost(network: Network) {
                emitIfActiveKeyChanged()
            }

            override fun onCapabilitiesChanged(
                network: Network,
                networkCapabilities: NetworkCapabilities,
            ) {
                if (!networkCapabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
                    emitIfActiveKeyChanged()
                }
            }
        }

        runCatching { connectivityManager.registerNetworkCallback(request, callback) }
        return AutoCloseable {
            runCatching { connectivityManager.unregisterNetworkCallback(callback) }
        }
    }

    /** VPN'in altındaki gerçek ağ. */
    fun underlyingNetwork(): Network? {
        val active = connectivityManager.activeNetwork
        if (active != null) {
            val caps = connectivityManager.getNetworkCapabilities(active)
            if (caps != null && !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
                return active
            }
        }
        // When the VPN itself is the system activeNetwork, pick the best underlying non-VPN network
        // deterministically (prefer validated Ethernet > Wi-Fi > Cellular) so background cellular
        // never overrides an active Wi-Fi connection.
        @Suppress("DEPRECATION")
        return connectivityManager.allNetworks
            .mapNotNull { net ->
                val caps = connectivityManager.getNetworkCapabilities(net) ?: return@mapNotNull null
                if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) ||
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
                ) {
                    return@mapNotNull null
                }
                val validatedScore = if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) 10 else 0
                val transportScore = when {
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> 3
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> 2
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> 1
                    else -> 0
                }
                net to (validatedScore + transportScore)
            }
            .maxByOrNull { it.second }
            ?.first
    }

    private fun computeKeyForNetwork(network: Network): String {
        val caps = connectivityManager.getNetworkCapabilities(network) ?: return "other"
        return when {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> {
                val op = runCatching { telephonyManager?.networkOperator.orEmpty() }.getOrDefault("")
                if (op.isNotBlank()) "cell:$op" else "cell:unknown"
            }

            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> {
                val lp = connectivityManager.getLinkProperties(network)
                val sigParts = buildList {
                    lp?.routes?.mapNotNull { it.gateway?.hostAddress }?.sorted()?.let(::addAll)
                    lp?.dnsServers?.mapNotNull { it.hostAddress }?.sorted()?.let(::addAll)
                }
                if (sigParts.isEmpty()) {
                    "wifi:default"
                } else {
                    "wifi:${shortHash(sigParts.joinToString("|"))}"
                }
            }

            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "ethernet"
            else -> "other"
        }
    }

    private fun shortHash(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return digest.take(4).joinToString("") { "%02x".format(it) }
    }
}
