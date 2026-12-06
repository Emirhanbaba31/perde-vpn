package app.perde.vpn.core.tunnel

import org.amnezia.awg.config.Config

interface TunnelBackend {
    suspend fun setUp(name: String, config: Config, isMetered: Boolean)
    suspend fun setDown(name: String)
    fun getStats(name: String): TunnelStats?
    fun isUp(name: String): Boolean
    fun setAlwaysOnCallback(cb: () -> Unit)
    fun setStateChangeCallback(cb: (name: String, isUp: Boolean) -> Unit) = Unit
    fun isAlwaysOnActive(): Boolean?
    fun isLockdownActive(): Boolean?
}
