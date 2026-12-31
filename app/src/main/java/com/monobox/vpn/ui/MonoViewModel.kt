package com.monobox.vpn.ui

import android.app.Application
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.monobox.vpn.core.ClashApiClient
import com.monobox.vpn.core.ProfileItem
import com.monobox.vpn.core.ProxyMode
import com.monobox.vpn.core.SingBoxConfigFactory
import com.monobox.vpn.net.ExitIpInfo
import com.monobox.vpn.net.IpLookup
import com.monobox.vpn.net.LatencyTester
import com.monobox.vpn.net.UsageTracker
import com.monobox.vpn.parser.SubscriptionParser
import com.monobox.vpn.vpn.MonoVpnRuntime
import com.monobox.vpn.vpn.MonoVpnService
import com.monobox.vpn.vpn.VpnSnapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONArray

data class MonoUiState(
    val darkTheme: Boolean = true,
    val profiles: List<ProfileItem> = emptyList(),
    val activeProfileId: String? = null,
    val selectedNodeTag: String? = null,
    val mode: ProxyMode = ProxyMode.RULE,
    val importInput: String = "",
    val importing: Boolean = false,
    val testingLatency: Boolean = false,
    val refreshingIp: Boolean = false,
    val exitIp: ExitIpInfo? = null,
    val bannerMessage: String? = null,
) {
    val activeProfile: ProfileItem?
        get() = profiles.firstOrNull { it.id == activeProfileId } ?: profiles.firstOrNull()
}

class MonoViewModel(application: Application) : AndroidViewModel(application) {
    private val prefs = application.getSharedPreferences("monobox_store", Context.MODE_PRIVATE)
    private val usageTracker = UsageTracker.fromContext(application)
    private val clashApi = ClashApiClient()

    private val _ui = MutableStateFlow(loadInitialUi())
    val ui: StateFlow<MonoUiState> = _ui.asStateFlow()
    val vpn: StateFlow<VpnSnapshot> = MonoVpnRuntime.state

    init {
        MonoVpnRuntime.update {
            it.copy(
                mode = _ui.value.mode,
                selectedNode = _ui.value.selectedNodeTag,
                usage = usageTracker.snapshot(),
            )
        }
        refreshExitIp()
    }

    fun toggleTheme() {
        _ui.update { s ->
            val next = !s.darkTheme
            prefs.edit().putBoolean(KEY_DARK_THEME, next).apply()
            s.copy(darkTheme = next)
        }
    }

    fun updateImportInput(value: String) {
        _ui.update { it.copy(importInput = value) }
    }

    fun dismissBanner() {
        _ui.update { it.copy(bannerMessage = null) }
    }

    fun importFromInput(customName: String? = null) {
        val raw = _ui.value.importInput.trim()
        if (raw.isBlank()) {
            _ui.update { it.copy(bannerMessage = "请先粘贴订阅链接、节点链接或 sing-box JSON") }
            return
        }
        runImport(raw, customName)
    }

    fun importRawContent(content: String, name: String) {
        runImport(content, name)
    }

    private fun runImport(raw: String, customName: String?) {
        viewModelScope.launch(Dispatchers.IO) {
            _ui.update { it.copy(importing = true, bannerMessage = null) }
            try {
                val profile = SubscriptionParser.importFromInput(raw, customName, _ui.value.mode)
                val firstNode = profile.nodes.firstOrNull()?.tag
                _ui.update { s ->
                    val updated = listOf(profile) + s.profiles.filterNot {
                        it.sourceValue.isNotBlank() && it.sourceValue == profile.sourceValue
                    }
                    persistProfiles(updated, profile.id, firstNode)
                    s.copy(
                        profiles = updated,
                        activeProfileId = profile.id,
                        selectedNodeTag = firstNode,
                        importInput = "",
                        importing = false,
                        bannerMessage = "已导入「${profile.name}」(${profile.nodes.size} 个节点)",
                    )
                }
            } catch (e: Exception) {
                _ui.update {
                    it.copy(
                        importing = false,
                        bannerMessage = e.message ?: "导入失败",
                    )
                }
            }
        }
    }

    fun selectProfile(profileId: String) {
        val target = _ui.value.profiles.firstOrNull { it.id == profileId } ?: return
        val nodeTag = target.nodes.firstOrNull()?.tag
        _ui.update {
            persistProfiles(it.profiles, target.id, nodeTag)
            it.copy(activeProfileId = target.id, selectedNodeTag = nodeTag)
        }
        if (vpn.value.running) {
            restartVpnWithCurrentProfile()
        }
    }

    fun deleteProfile(profileId: String) {
        _ui.update { s ->
            val remaining = s.profiles.filterNot { it.id == profileId }
            val nextActive = if (s.activeProfileId == profileId) remaining.firstOrNull()?.id else s.activeProfileId
            val nextNode = remaining.firstOrNull { it.id == nextActive }?.nodes?.firstOrNull()?.tag
            persistProfiles(remaining, nextActive, nextNode)
            s.copy(profiles = remaining, activeProfileId = nextActive, selectedNodeTag = nextNode)
        }
    }

    fun switchMode(mode: ProxyMode) {
        prefs.edit().putString(KEY_MODE, mode.apiValue).apply()
        _ui.update { it.copy(mode = mode) }
        MonoVpnRuntime.update { it.copy(mode = mode) }
        if (vpn.value.running) {
            val intent = Intent(getApplication(), MonoVpnService::class.java).apply {
                action = MonoVpnService.ACTION_MODE
                putExtra(MonoVpnService.EXTRA_MODE, mode.apiValue)
            }
            ContextCompat.startForegroundService(getApplication(), intent)
        }
    }

    fun selectNode(nodeTag: String) {
        val profile = _ui.value.activeProfile ?: return
        _ui.update {
            persistProfiles(it.profiles, profile.id, nodeTag)
            it.copy(selectedNodeTag = nodeTag)
        }
        MonoVpnRuntime.update { it.copy(selectedNode = nodeTag) }
        if (vpn.value.running) {
            val intent = Intent(getApplication(), MonoVpnService::class.java).apply {
                action = MonoVpnService.ACTION_SELECT
                putExtra(MonoVpnService.EXTRA_GROUP, profile.selectorTag)
                putExtra(MonoVpnService.EXTRA_NODE, nodeTag)
            }
            ContextCompat.startForegroundService(getApplication(), intent)
            refreshExitIp()
        }
    }

    fun startVpnNow() {
        val profile = _ui.value.activeProfile
        if (profile == null || profile.nodes.isEmpty()) {
            _ui.update { it.copy(bannerMessage = "请先导入订阅链接、节点或 sing-box JSON 文件") }
            return
        }
        val selected = _ui.value.selectedNodeTag ?: profile.nodes.first().tag
        val configJson = if (!profile.rawSingBoxJson.isNullOrBlank()) {
            SingBoxConfigFactory.normalizeRawSingBoxJson(profile.rawSingBoxJson, _ui.value.mode).configJson
        } else {
            SingBoxConfigFactory.buildFromNodes(profile.nodes, _ui.value.mode, selected)
        }
        MonoVpnRuntime.update {
            it.copy(
                mode = _ui.value.mode,
                selectorTag = profile.selectorTag,
                selectedNode = selected,
                activeConfigJson = configJson,
                lastError = null,
            )
        }
        val intent = Intent(getApplication(), MonoVpnService::class.java).apply {
            action = MonoVpnService.ACTION_START
        }
        ContextCompat.startForegroundService(getApplication(), intent)
    }

    fun stopVpnNow() {
        val intent = Intent(getApplication(), MonoVpnService::class.java).apply {
            action = MonoVpnService.ACTION_STOP
        }
        getApplication<Application>().startService(intent)
    }

    private fun restartVpnWithCurrentProfile() {
        stopVpnNow()
        startVpnNow()
    }

    fun resetUsage() {
        if (vpn.value.running) {
            val intent = Intent(getApplication(), MonoVpnService::class.java).apply {
                action = MonoVpnService.ACTION_RESET_USAGE
            }
            getApplication<Application>().startService(intent)
        } else {
            val snap = usageTracker.resetAll()
            MonoVpnRuntime.update { it.copy(usage = snap) }
        }
        _ui.update { it.copy(bannerMessage = "已清零累计用量") }
    }

    fun testAllLatencies() {
        val profile = _ui.value.activeProfile ?: return
        if (profile.nodes.isEmpty() || _ui.value.testingLatency) return
        viewModelScope.launch(Dispatchers.IO) {
            _ui.update { it.copy(testingLatency = true) }
            val isRunning = vpn.value.running
            val testedNodes = coroutineScope {
                profile.nodes.map { node ->
                    async {
                        val ms = if (isRunning) {
                            clashApi.testProxyDelay(node.tag) ?: LatencyTester.tcpPing(node)
                        } else {
                            LatencyTester.tcpPing(node)
                        }
                        node.copy(latencyMs = ms)
                    }
                }.awaitAll()
            }
            _ui.update { s ->
                val updatedProfiles = s.profiles.map { p ->
                    if (p.id == profile.id) p.copy(nodes = testedNodes) else p
                }
                persistProfiles(updatedProfiles, s.activeProfileId, s.selectedNodeTag)
                s.copy(profiles = updatedProfiles, testingLatency = false)
            }
        }
    }

    fun refreshExitIp() {
        if (_ui.value.refreshingIp) return
        viewModelScope.launch(Dispatchers.IO) {
            _ui.update { it.copy(refreshingIp = true) }
            val info = IpLookup.fetch(useLocalProxy = vpn.value.running)
            _ui.update { it.copy(exitIp = info, refreshingIp = false) }
        }
    }

    private fun loadInitialUi(): MonoUiState {
        val dark = prefs.getBoolean(KEY_DARK_THEME, true)
        val mode = ProxyMode.fromApi(prefs.getString(KEY_MODE, ProxyMode.RULE.apiValue))
        val activeId = prefs.getString(KEY_ACTIVE_PROFILE, null)
        val selectedNode = prefs.getString(KEY_SELECTED_NODE, null)
        val rawArr = prefs.getString(KEY_PROFILES, "[]") ?: "[]"
        val profiles = runCatching {
            val arr = JSONArray(rawArr)
            buildList {
                for (i in 0 until arr.length()) {
                    arr.optJSONObject(i)?.let { add(ProfileItem.fromJson(it)) }
                }
            }
        }.getOrDefault(emptyList())
        val resolvedActive = profiles.firstOrNull { it.id == activeId }?.id ?: profiles.firstOrNull()?.id
        val resolvedNode = selectedNode ?: profiles.firstOrNull { it.id == resolvedActive }?.nodes?.firstOrNull()?.tag
        return MonoUiState(
            darkTheme = dark,
            profiles = profiles,
            activeProfileId = resolvedActive,
            selectedNodeTag = resolvedNode,
            mode = mode,
        )
    }

    private fun persistProfiles(profiles: List<ProfileItem>, activeId: String?, selectedNode: String?) {
        val arr = JSONArray().apply { profiles.forEach { put(it.toJson()) } }
        prefs.edit()
            .putString(KEY_PROFILES, arr.toString())
            .putString(KEY_ACTIVE_PROFILE, activeId)
            .putString(KEY_SELECTED_NODE, selectedNode)
            .apply()
    }

    companion object {
        private const val KEY_DARK_THEME = "dark_theme"
        private const val KEY_MODE = "proxy_mode"
        private const val KEY_PROFILES = "profiles_json"
        private const val KEY_ACTIVE_PROFILE = "active_profile_id"
        private const val KEY_SELECTED_NODE = "selected_node_tag"
    }
}
