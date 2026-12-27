package app.perde.vpn.core.tunnel

import android.content.Context
import android.os.Build
import android.os.ParcelFileDescriptor
import android.util.Log
import app.perde.vpn.core.filter.NativeFilter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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

    @Volatile
    private var lastConfig: Config? = null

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
        val tunnel = tunnelFor(name)
        val previous = lastConfig.takeIf { goBackend.getState(tunnel) == Tunnel.State.UP }
        val request = previous?.takeIf { tunnel.metered == isMetered }?.let { YerindeYol.istek(it, config) }
        if (request != null && dumpIfStuck("route change") { NativeFilter.yolDegistir(request, ::protectFd) }) {
            rememberConfig(config)
            return@withContext
        }

        // AbstractBackend.setState(UP, newConfig) keeps the service alive but internally goes DOWN -> UP: the old
        // interface closes before the new one exists, so for about a second apps would leave with the real IP and
        // without the ad filter. A sealed interface with the same apps and routes covers most of that gap. Android
        // still re-adds the routes one by one (20-50 ms), so route changes must take the in-place path above.
        tunnel.metered = isMetered
        val seal = if (previous != null) sealGap(config, isMetered) else null
        try {
            goBackend.setState(tunnel, Tunnel.State.UP, config)
            lastConfig = config
        } finally {
            runCatching { seal?.close() }
        }
        Unit
    }

    /** The core has no timeouts of its own; if a call hangs, logcat shows what every goroutine is waiting for. */
    private suspend fun <T> dumpIfStuck(what: String, call: () -> T): T = coroutineScope {
        val watchdog = launch(Dispatchers.Default) {
            delay(STUCK_CALL_MS)
            Log.e("Kadife", "Tunnel $what is stuck")
            NativeFilter.yiginYaz()
        }
        try {
            call()
        } finally {
            watchdog.cancel()
        }
    }

    /** Keeps the library's own copy current: it is what a failed swap rolls back to. */
    private fun rememberConfig(config: Config) {
        lastConfig = config
        runCatching {
            AbstractBackend::class.java.getDeclaredField("currentConfig").apply { isAccessible = true }.set(goBackend, config)
        }.onFailure { Log.w("Kadife", "Rollback config not updated", it) }
    }

    /** Nobody reads this interface, so traffic routed into it waits instead of leaking. */
    private fun sealGap(config: Config, isMetered: Boolean): ParcelFileDescriptor? = runCatching {
        val iface = config.`interface`
        val builder = activeVpnService()?.builder ?: return@runCatching null
        builder.setSession("Kadife")
        iface.excludedApplications.forEach { builder.addDisallowedApplication(it) }
        iface.includedApplications.forEach { builder.addAllowedApplication(it) }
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
            dumpIfStuck("shutdown") { goBackend.setState(tunnel, Tunnel.State.DOWN, null) }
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

    private fun protectFd(fd: Int): Boolean = runCatching { activeVpnService()?.protect(fd) }.getOrNull() == true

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
        const val STUCK_CALL_MS = 5_000L
    }
}
