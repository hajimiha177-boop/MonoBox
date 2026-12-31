package com.monobox.vpn.vpn

import com.monobox.vpn.core.ProxyMode
import com.monobox.vpn.core.SingBoxConfigFactory
import com.monobox.vpn.net.UsageSnapshot
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class VpnSnapshot(
    val running: Boolean = false,
    val starting: Boolean = false,
    val mode: ProxyMode = ProxyMode.RULE,
    val selectorTag: String = SingBoxConfigFactory.DEFAULT_SELECTOR_TAG,
    val selectedNode: String? = null,
    val activeConfigJson: String = "",
    val connectedSinceMs: Long = 0L,
    val coreVersion: String = "sing-box 1.14.13",
    val usage: UsageSnapshot = UsageSnapshot(),
    val lastError: String? = null,
)

object MonoVpnRuntime {
    private val _state = MutableStateFlow(VpnSnapshot())
    val state: StateFlow<VpnSnapshot> = _state.asStateFlow()

    fun update(block: (VpnSnapshot) -> VpnSnapshot) {
        _state.update(block)
    }
}
