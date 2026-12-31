package com.monobox.vpn

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.monobox.vpn.ui.MonoDashboardScreen
import com.monobox.vpn.ui.MonoViewModel
import com.monobox.vpn.ui.theme.MonoBoxTheme

class MainActivity : ComponentActivity() {
    private val viewModel: MonoViewModel by viewModels()

    private val vpnPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            viewModel.startVpnNow()
        }
    }

    private val jsonFileLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@registerForActivityResult
        runCatching {
            val text = contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }.orEmpty()
            val name = uri.lastPathSegment?.substringAfterLast('/')?.substringBeforeLast('.') ?: "本地配置"
            if (text.isNotBlank()) {
                viewModel.importRawContent(text, name)
            }
        }
    }

    private val notifyPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                notifyPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }

        setContent {
            val ui by viewModel.ui.collectAsStateWithLifecycle()
            val vpn by viewModel.vpn.collectAsStateWithLifecycle()
            MonoBoxTheme(darkTheme = ui.darkTheme) {
                MonoDashboardScreen(
                    ui = ui,
                    vpn = vpn,
                    onToggleTheme = { viewModel.toggleTheme() },
                    onToggleVpn = { handleToggleVpn() },
                    onSwitchMode = { viewModel.switchMode(it) },
                    onResetUsage = { viewModel.resetUsage() },
                    onRefreshIp = { viewModel.refreshExitIp() },
                    onImportInputChanged = { viewModel.updateImportInput(it) },
                    onImportSubmit = { viewModel.importFromInput() },
                    onPickJsonFile = { jsonFileLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) },
                    onSelectProfile = { viewModel.selectProfile(it) },
                    onDeleteProfile = { viewModel.deleteProfile(it) },
                    onSelectNode = { viewModel.selectNode(it) },
                    onTestAllLatency = { viewModel.testAllLatencies() },
                    onDismissBanner = { viewModel.dismissBanner() },
                )
            }
        }
    }

    private fun handleToggleVpn() {
        if (viewModel.vpn.value.running) {
            viewModel.stopVpnNow()
            return
        }
        val prep: Intent? = VpnService.prepare(this)
        if (prep != null) {
            vpnPermissionLauncher.launch(prep)
        } else {
            viewModel.startVpnNow()
        }
    }
}
