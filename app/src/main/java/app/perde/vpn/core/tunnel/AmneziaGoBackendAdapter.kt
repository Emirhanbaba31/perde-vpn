package app.perde.vpn.core.tunnel

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.ParcelFileDescriptor
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.amnezia.awg.backend.AbstractBackend
import org.amnezia.awg.backend.GoBackend
import org.amnezia.awg.backend.NoopTunnelActionHandler
import org.amnezia.awg.backend.Tunnel
import org.amnezia.awg.config.Config
import java.net.Socket
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap

class AmneziaGoBackendAdapter(
    context: Context,
) : TunnelBackend {

    private val goBackend = GoBackend(context.applicationContext, NoopTunnelActionHandler())
    private val tunnels = ConcurrentHashMap<String, SimpleTunnel>()
    private val connectivity = context.applicationContext.getSystemService(ConnectivityManager::class.java)
    private val ownPackage: String = context.packageName

    @Volatile
    private var stateChangeCallback: ((String, Boolean) -> Unit)? = null

    private inner class SimpleTunnel(private val tunnelName: String) : Tunnel {
        @Volatile
        var metered: Boolean = false

        override fun getName(): String = tunnelName
        override fun onStateChange(newState: Tunnel.State) {
            stateChangeCallback?.invoke(tunnelName, newState == Tunnel.State.UP)
        }
        override fun isIpv4ResolutionPreferred(): Boolean = true
        override fun isMetered(): Boolean = metered
    }

    private fun tunnelFor(name: String): SimpleTunnel {
        return tunnels.computeIfAbsent(name) { SimpleTunnel(it) }
    }

    override suspend fun setUp(name: String, config: Config, isMetered: Boolean) = withContext(Dispatchers.IO) {
        // AbstractBackend.setState(UP, newConfig) keeps the service alive but internally goes DOWN -> UP: the old
        // interface closes before the new one exists, so for about a second apps would leave with the real IP and
        // without the ad filter. A sealed interface with the same routes covers that gap.
        val tunnel = tunnelFor(name)
        tunnel.metered = isMetered
        if (goBackend.getState(tunnel) != Tunnel.State.UP) {
            goBackend.setState(tunnel, Tunnel.State.UP, config)
            return@withContext
        }
        val oldInterfaces = vpnInterfaces()
        val seal = sealGap(config, isMetered)
        // Cancelling halfway would leave the seal without an owner and block all traffic.
        withContext(NonCancellable) {
            try {
                if (seal != null) awaitHandover(oldInterfaces)
                val sealInterfaces = vpnInterfaces()
                goBackend.setState(tunnel, Tunnel.State.UP, config)
                if (seal != null) awaitHandover(sealInterfaces)
            } finally {
                runCatching { seal?.close() }
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun vpnInterfaces(): Set<String> = runCatching {
        connectivity.allNetworks
            .filter { connectivity.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true }
            .mapNotNull { connectivity.getLinkProperties(it)?.interfaceName }
            .toSet()
    }.getOrDefault(emptySet())

    /** Waits until Android routes apps through a new VPN interface and has dropped the [previous] ones. */
    private suspend fun awaitHandover(previous: Set<String>) {
        val done = withTimeoutOrNull(HANDOVER_TIMEOUT_MS) {
            while (vpnInterfaces().let { it.isEmpty() || it.any(previous::contains) }) delay(10)
            true
        }
        if (done == null) Log.w("Kadife", "VPN handover not confirmed")
    }

    /**
     * Nobody reads this interface, so traffic routed into it waits instead of leaking.
     *
     * Its app list must differ from the tunnel's: with equal lists Android updates the VPN network in place, removing
     * the old interface first and then adding routes one by one, and connections opened meanwhile leave outside the
     * VPN. With different lists it builds a second network and drops the old one only once that is ready. The only
     * difference is this app itself, which stays outside for the fraction of a second the seal exists.
     */
    private fun sealGap(config: Config, isMetered: Boolean): ParcelFileDescriptor? = runCatching {
        val iface = config.`interface`
        val builder = activeVpnService()?.builder ?: return@runCatching null
        builder.setSession("Kadife")
        val included = iface.includedApplications - ownPackage
        if (iface.includedApplications.isEmpty()) {
            (iface.excludedApplications + ownPackage).forEach { builder.addDisallowedApplication(it) }
        } else {
            included.ifEmpty { iface.includedApplications }.forEach { builder.addAllowedApplication(it) }
        }
        iface.addresses.forEach { builder.addAddress(it.address, it.mask) }
        iface.dnsServers.forEach { builder.addDnsServer(it) }
        config.peers.flatMap { it.allowedIps }.forEach { builder.addRoute(it.address, it.mask) }
        builder.setMtu(iface.mtu.orElse(1280))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) builder.setMetered(isMetered)
        builder.establish()
    }.onFailure { Log.w("Kadife", "Gap seal failed", it) }.getOrNull()

    override suspend fun setDown(name: String) = withContext(Dispatchers.IO) {
        val tunnel = tunnelFor(name)
        if (goBackend.getState(tunnel) != Tunnel.State.DOWN) {
            goBackend.setState(tunnel, Tunnel.State.DOWN, null)
        }
        Unit
    }

    override fun getStats(name: String): TunnelStats? {
        val tunnel = tunnels[name] ?: return null
        if (goBackend.getState(tunnel) != Tunnel.State.UP) return null
        return runCatching {
            val stats = goBackend.getStatistics(tunnel)
            val latestHandshake = stats.peers()
                .mapNotNull { key -> stats.peer(key)?.latestHandshakeEpochMillis() }
                .maxOrNull() ?: 0L
            TunnelStats(
                rxBytes = stats.totalRx(),
                txBytes = stats.totalTx(),
                latestHandshakeEpochMs = latestHandshake,
            )
        }.getOrNull()
    }

    override fun isUp(name: String): Boolean {
        val tunnel = tunnels[name] ?: return false
        return runCatching { goBackend.getState(tunnel) == Tunnel.State.UP }.getOrDefault(false)
    }

    override fun setAlwaysOnCallback(cb: () -> Unit) {
        AbstractBackend.setAlwaysOnCallback { cb() }
    }

    override fun setStateChangeCallback(cb: (name: String, isUp: Boolean) -> Unit) {
        stateChangeCallback = cb
    }

    override fun isAlwaysOnActive(): Boolean? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        val svc = activeVpnService() ?: return null
        return runCatching { svc.isAlwaysOn }.getOrNull()
    }

    override fun isLockdownActive(): Boolean? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        val svc = activeVpnService() ?: return null
        return runCatching { svc.isLockdownEnabled }.getOrNull()
    }

    fun protectSocket(socket: Socket): Boolean {
        val svc = activeVpnService() ?: return false
        return runCatching { svc.protect(socket) }.getOrDefault(false)
    }

    private fun activeVpnService(): AbstractBackend.VpnService? {
        return runCatching {
            val field = AbstractBackend::class.java.getDeclaredField("vpnService")
            field.isAccessible = true
            @Suppress("UNCHECKED_CAST")
            val future = field.get(null) as? CompletableFuture<AbstractBackend.VpnService>
            if (future != null && future.isDone && !future.isCompletedExceptionally) {
                future.getNow(null)
            } else {
                null
            }
        }.getOrNull()
    }

    private companion object {
        const val HANDOVER_TIMEOUT_MS = 2_000L
    }
}
