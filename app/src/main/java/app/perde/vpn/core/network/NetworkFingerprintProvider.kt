package app.perde.vpn.core.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.telephony.TelephonyManager
import java.security.MessageDigest

class NetworkFingerprintProvider(
    context: Context,
) {
    private val appContext = context.applicationContext
    private val connectivityManager =
        appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    private val telephonyManager =
        appContext.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager

    fun currentNetworkKey(): String {
        val underlying = findActiveUnderlyingNetwork() ?: return "other"
        return computeKeyForNetwork(underlying)
    }

    fun observeUnderlyingNetworkChanges(onChanged: (String) -> Unit): AutoCloseable {
        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            .build()

        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                onChanged(computeKeyForNetwork(network))
            }

            override fun onCapabilitiesChanged(
                network: Network,
                networkCapabilities: NetworkCapabilities,
            ) {
                if (!networkCapabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
                    onChanged(computeKeyForNetwork(network))
                }
            }
        }

        runCatching { connectivityManager.registerNetworkCallback(request, callback) }
        return AutoCloseable {
            runCatching { connectivityManager.unregisterNetworkCallback(callback) }
        }
    }

    private fun findActiveUnderlyingNetwork(): Network? {
        val active = connectivityManager.activeNetwork
        if (active != null) {
            val caps = connectivityManager.getNetworkCapabilities(active)
            if (caps != null && !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
                return active
            }
        }
        @Suppress("DEPRECATION")
        return connectivityManager.allNetworks.firstOrNull { net ->
            val caps = connectivityManager.getNetworkCapabilities(net)
            caps != null &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
        }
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
