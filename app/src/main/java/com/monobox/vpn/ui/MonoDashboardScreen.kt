package com.monobox.vpn.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Contrast
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.monobox.vpn.core.ProfileItem
import com.monobox.vpn.core.ProxyMode
import com.monobox.vpn.core.ProxyNode
import com.monobox.vpn.core.SubscriptionUsage
import com.monobox.vpn.net.Formatters
import com.monobox.vpn.ui.theme.LocalMonoPalette
import com.monobox.vpn.vpn.VpnSnapshot
import kotlinx.coroutines.delay

@Composable
fun MonoDashboardScreen(
    ui: MonoUiState,
    vpn: VpnSnapshot,
    onToggleTheme: () -> Unit,
    onToggleVpn: () -> Unit,
    onSwitchMode: (ProxyMode) -> Unit,
    onResetUsage: () -> Unit,
    onRefreshIp: () -> Unit,
    onImportInputChanged: (String) -> Unit,
    onImportSubmit: () -> Unit,
    onPickJsonFile: () -> Unit,
    onSelectProfile: (String) -> Unit,
    onDeleteProfile: (String) -> Unit,
    onSelectNode: (String) -> Unit,
    onTestAllLatency: () -> Unit,
    onDismissBanner: () -> Unit,
) {
    val p = LocalMonoPalette.current
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }

    LaunchedEffect(vpn.running, vpn.connectedSinceMs) {
        while (vpn.running && vpn.connectedSinceMs > 0L) {
            nowMs = System.currentTimeMillis()
            delay(1000L)
        }
    }

    val scroll = rememberScrollState()
    val activeProfile = ui.activeProfile
    val nodes = activeProfile?.nodes.orEmpty()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(p.bg)
            .statusBarsPadding()
            .verticalScroll(scroll)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 1. TOP BAR: Original monochrome geometric box logo + MonoBox + sing-box badge + B/W invert toggle
        TopHeaderBar(
            coreVersion = vpn.coreVersion,
            darkTheme = ui.darkTheme,
            onToggleTheme = onToggleTheme,
        )

        // Optional compact status/error banner
        val notice = vpn.lastError ?: ui.bannerMessage
        if (!notice.isNullOrBlank()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(p.card)
                    .border(1.dp, p.borderStrong, RoundedCornerShape(8.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = notice,
                    color = p.ink,
                    fontSize = 12.sp,
                    modifier = Modifier.weight(1f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "关闭提示",
                    tint = p.inkMuted,
                    modifier = Modifier
                        .size(18.dp)
                        .clickable { onDismissBanner() },
                )
            }
        }

        // 2. HERO CONNECTION CARD with LARGE PROMINENT SQUARE START BUTTON
        HeroConnectionCard(
            vpn = vpn,
            ui = ui,
            nowMs = nowMs,
            onToggleVpn = onToggleVpn,
            onRefreshIp = onRefreshIp,
        )

        // 3. THREE-MODE QUICK SWITCH: 规则 | 全局 | 直连
        ModeQuickSwitchBar(
            activeMode = ui.mode,
            onSwitchMode = onSwitchMode,
        )

        // 4. DATA USAGE MONITOR CARD (Speed + Session / Today / Total + Subscription Quota Bar)
        UsageMonitorCard(
            vpn = vpn,
            subUsage = activeProfile?.subscriptionUsage,
            onResetUsage = onResetUsage,
        )

        // 5. INLINE IMPORT & PROFILE SWITCHER BAR
        ImportAndProfilesCard(
            importInput = ui.importInput,
            importing = ui.importing,
            profiles = ui.profiles,
            activeProfileId = activeProfile?.id,
            onImportInputChanged = onImportInputChanged,
            onImportSubmit = onImportSubmit,
            onPickJsonFile = onPickJsonFile,
            onSelectProfile = onSelectProfile,
            onDeleteProfile = onDeleteProfile,
        )

        // 6. INLINE NODE LIST & 1-TAP LATENCY TEST
        NodeListCard(
            nodes = nodes,
            selectedNodeTag = ui.selectedNodeTag,
            testingLatency = ui.testingLatency,
            onSelectNode = onSelectNode,
            onTestAllLatency = onTestAllLatency,
        )

        Spacer(modifier = Modifier.height(16.dp))
    }
}

@Composable
private fun TopHeaderBar(
    coreVersion: String,
    darkTheme: Boolean,
    onToggleTheme: () -> Unit,
) {
    val p = LocalMonoPalette.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MonoBoxLogoMark(
            ink = p.ink,
            bg = p.bg,
            modifier = Modifier.size(34.dp),
        )
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "MonoBox",
                    color = p.ink,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 0.5.sp,
                )
                Spacer(modifier = Modifier.width(8.dp))
                Box(
                    modifier = Modifier
                        .border(1.dp, p.borderStrong, RoundedCornerShape(4.dp))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = coreVersion.ifBlank { "sing-box" },
                        color = p.ink,
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .border(1.dp, p.borderStrong, RoundedCornerShape(6.dp))
                .clickable { onToggleTheme() }
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Rounded.Contrast,
                contentDescription = "切换黑白主题",
                tint = p.ink,
                modifier = Modifier.size(16.dp),
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = if (darkTheme) "纯黑" else "纯白",
                color = p.ink,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

@Composable
private fun HeroConnectionCard(
    vpn: VpnSnapshot,
    ui: MonoUiState,
    nowMs: Long,
    onToggleVpn: () -> Unit,
    onRefreshIp: () -> Unit,
) {
    val p = LocalMonoPalette.current
    val infinite = rememberInfiniteTransition(label = "squarePulse")
    val pulseAlpha by infinite.animateFloat(
        initialValue = 1f,
        targetValue = 0.35f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 900),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "pulseAlpha",
    )

    val statusText = when {
        vpn.starting -> "正在启动"
        vpn.running -> "已连接"
        else -> "未连接"
    }
    val durationText = if (vpn.running && vpn.connectedSinceMs > 0L) {
        Formatters.formatDuration(nowMs - vpn.connectedSinceMs)
    } else {
        "00:00:00"
    }
    val activeNodeText = ui.selectedNodeTag ?: ui.activeProfile?.nodes?.firstOrNull()?.tag ?: "尚未导入节点"

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = p.card,
        border = BorderStroke(1.5.dp, p.borderStrong),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // LARGE PROMINENT SQUARE START/STOP BUTTON (144dp x 144dp true geometric square)
            val squareShape = RoundedCornerShape(10.dp)
            val outerBorderColor = when {
                vpn.running || vpn.starting -> p.borderStrong.copy(alpha = pulseAlpha)
                else -> p.borderStrong
            }
            Box(
                modifier = Modifier
                    .size(144.dp)
                    .border(3.dp, outerBorderColor, squareShape)
                    .padding(4.dp)
                    .clip(RoundedCornerShape(7.dp))
                    .background(if (vpn.running) p.bg else p.invertedBg)
                    .border(
                        width = if (vpn.running) 2.5.dp else 0.dp,
                        color = if (vpn.running) p.borderStrong else Color.Transparent,
                        shape = RoundedCornerShape(7.dp),
                    )
                    .clickable(enabled = !vpn.starting) { onToggleVpn() },
                contentAlignment = Alignment.Center,
            ) {
                val fg = if (vpn.running) p.ink else p.invertedInk
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PowerSettingsNew,
                        contentDescription = statusText,
                        tint = fg,
                        modifier = Modifier.size(52.dp),
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = when {
                            vpn.starting -> "启动中..."
                            vpn.running -> "点击断开"
                            else -> "启动连接"
                        },
                        color = fg,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Black,
                        letterSpacing = 1.sp,
                    )
                    Text(
                        text = if (vpn.running) "ACTIVE" else "READY",
                        color = fg.copy(alpha = 0.7f),
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }

            // Right column: Status, Timer, Active Node, Exit IP Pill
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(9.dp)
                                .background(if (vpn.running) p.ink else Color.Transparent)
                                .border(1.5.dp, p.ink),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = statusText,
                            color = p.ink,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Black,
                        )
                    }
                    Text(
                        text = durationText,
                        color = p.ink,
                        fontSize = 13.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                    )
                }

                Column {
                    Text(text = "当前节点", color = p.inkMuted, fontSize = 11.sp)
                    Text(
                        text = activeNodeText,
                        color = p.ink,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                // Exit IP + Country + Latency pill with 1-tap refresh
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(6.dp))
                        .background(p.surface)
                        .border(1.dp, p.border, RoundedCornerShape(6.dp))
                        .clickable { onRefreshIp() }
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = ui.exitIp?.ip ?: if (ui.refreshingIp) "检测出口 IP..." else "点击检测出口 IP",
                            color = p.ink,
                            fontSize = 12.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val meta = ui.exitIp?.let { info ->
                            val rtt = info.latencyMs?.let { " · ${it}ms" } ?: ""
                            "${info.country}$rtt"
                        } ?: "出口状态"
                        Text(
                            text = meta,
                            color = p.inkMuted,
                            fontSize = 10.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "刷新出口 IP",
                        tint = p.ink,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun ModeQuickSwitchBar(
    activeMode: ProxyMode,
    onSwitchMode: (ProxyMode) -> Unit,
) {
    val p = LocalMonoPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(p.card)
            .border(1.5.dp, p.borderStrong, RoundedCornerShape(8.dp))
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        ProxyMode.entries.forEach { mode ->
            val selected = mode == activeMode
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(6.dp))
                    .background(if (selected) p.invertedBg else Color.Transparent)
                    .clickable { onSwitchMode(mode) }
                    .padding(vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "${mode.label} · ${mode.apiValue.uppercase()}",
                    color = if (selected) p.invertedInk else p.ink,
                    fontSize = 12.sp,
                    fontWeight = if (selected) FontWeight.Black else FontWeight.SemiBold,
                    letterSpacing = 0.3.sp,
                )
            }
        }
    }
}

@Composable
private fun UsageMonitorCard(
    vpn: VpnSnapshot,
    subUsage: SubscriptionUsage?,
    onResetUsage: () -> Unit,
) {
    val p = LocalMonoPalette.current
    val u = vpn.usage

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        color = p.card,
        border = BorderStroke(1.dp, p.border),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Header + Reset button
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "流量与用量监控",
                    color = p.ink,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Black,
                )
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .border(1.dp, p.border, RoundedCornerShape(4.dp))
                        .clickable { onResetUsage() }
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(text = "清零累计", color = p.inkMuted, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            }

            // Live Upload / Download speed row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SpeedBox(
                    label = "↑ 上传速度",
                    value = Formatters.formatSpeed(u.upSpeedBps),
                    modifier = Modifier.weight(1f),
                )
                SpeedBox(
                    label = "↓ 下载速度",
                    value = Formatters.formatSpeed(u.downSpeedBps),
                    modifier = Modifier.weight(1f),
                )
            }

            // 3-column metrics: 本次用量 | 今日用量 | 累计总用量
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                UsageMetricCell(
                    label = "本次用量",
                    value = Formatters.formatBytes(u.sessionTotalBytes),
                    modifier = Modifier.weight(1f),
                )
                UsageMetricCell(
                    label = "今日用量",
                    value = Formatters.formatBytes(u.todayTotalBytes),
                    modifier = Modifier.weight(1f),
                )
                UsageMetricCell(
                    label = "累计总用量",
                    value = Formatters.formatBytes(u.allTimeTotalBytes),
                    modifier = Modifier.weight(1f),
                )
            }

            // Subscription quota progress bar (if Subscription-Userinfo present)
            if (subUsage != null && subUsage.totalBytes > 0L) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "订阅套餐：${Formatters.formatBytes(subUsage.usedBytes)} / ${Formatters.formatBytes(subUsage.totalBytes)}",
                            color = p.ink,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "到期 ${Formatters.formatExpireDate(subUsage.expireEpochSec)}",
                            color = p.inkMuted,
                            fontSize = 11.sp,
                        )
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(p.trackBg)
                            .border(1.dp, p.border, RoundedCornerShape(3.dp)),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(subUsage.usedFraction.coerceIn(0.02f, 1f))
                                .height(8.dp)
                                .background(p.ink),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SpeedBox(label: String, value: String, modifier: Modifier = Modifier) {
    val p = LocalMonoPalette.current
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(p.surface)
            .border(1.dp, p.border, RoundedCornerShape(6.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp),
    ) {
        Text(text = label, color = p.inkMuted, fontSize = 11.sp)
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = value,
            color = p.ink,
            fontSize = 15.sp,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Black,
            maxLines = 1,
        )
    }
}

@Composable
private fun UsageMetricCell(label: String, value: String, modifier: Modifier = Modifier) {
    val p = LocalMonoPalette.current
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(p.surface)
            .border(1.dp, p.border, RoundedCornerShape(6.dp))
            .padding(horizontal = 8.dp, vertical = 7.dp),
    ) {
        Text(text = label, color = p.inkMuted, fontSize = 10.sp)
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = value,
            color = p.ink,
            fontSize = 13.sp,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
    }
}

@Composable
private fun ImportAndProfilesCard(
    importInput: String,
    importing: Boolean,
    profiles: List<ProfileItem>,
    activeProfileId: String?,
    onImportInputChanged: (String) -> Unit,
    onImportSubmit: () -> Unit,
    onPickJsonFile: () -> Unit,
    onSelectProfile: (String) -> Unit,
    onDeleteProfile: (String) -> Unit,
) {
    val p = LocalMonoPalette.current
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        color = p.card,
        border = BorderStroke(1.dp, p.border),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "订阅与配置导入",
                color = p.ink,
                fontSize = 13.sp,
                fontWeight = FontWeight.Black,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(6.dp))
                        .background(p.surface)
                        .border(1.dp, p.border, RoundedCornerShape(6.dp))
                        .padding(horizontal = 10.dp, vertical = 9.dp),
                ) {
                    if (importInput.isEmpty()) {
                        Text(
                            text = "粘贴订阅链接 / 节点 URI / sing-box JSON",
                            color = p.inkMuted,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    BasicTextField(
                        value = importInput,
                        onValueChange = onImportInputChanged,
                        singleLine = true,
                        textStyle = TextStyle(color = p.ink, fontSize = 12.sp, fontFamily = FontFamily.Monospace),
                        cursorBrush = SolidColor(p.ink),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(p.invertedBg)
                        .clickable(enabled = !importing) { onImportSubmit() }
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.Download,
                            contentDescription = "导入",
                            tint = p.invertedInk,
                            modifier = Modifier.size(15.dp),
                        )
                        Spacer(modifier = Modifier.width(3.dp))
                        Text(
                            text = if (importing) "导入中" else "导入",
                            color = p.invertedInk,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Black,
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .border(1.dp, p.borderStrong, RoundedCornerShape(6.dp))
                        .clickable { onPickJsonFile() }
                        .padding(horizontal = 9.dp, vertical = 9.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.FolderOpen,
                        contentDescription = "本地 JSON 文件",
                        tint = p.ink,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }

            if (profiles.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    profiles.forEach { prof ->
                        val active = prof.id == activeProfileId
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (active) p.invertedBg else p.surface)
                                .border(1.dp, if (active) p.borderStrong else p.border, RoundedCornerShape(6.dp))
                                .clickable { onSelectProfile(prof.id) }
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "${prof.name} (${prof.nodes.size})",
                                color = if (active) p.invertedInk else p.ink,
                                fontSize = 11.sp,
                                fontWeight = if (active) FontWeight.Black else FontWeight.Medium,
                                maxLines = 1,
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = "删除配置",
                                tint = if (active) p.invertedInk else p.inkMuted,
                                modifier = Modifier
                                    .size(14.dp)
                                    .clickable { onDeleteProfile(prof.id) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NodeListCard(
    nodes: List<ProxyNode>,
    selectedNodeTag: String?,
    testingLatency: Boolean,
    onSelectNode: (String) -> Unit,
    onTestAllLatency: () -> Unit,
) {
    val p = LocalMonoPalette.current
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        color = p.card,
        border = BorderStroke(1.dp, p.border),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "节点列表 (${nodes.size})",
                    color = p.ink,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Black,
                )
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .border(1.dp, p.borderStrong, RoundedCornerShape(6.dp))
                        .clickable(enabled = !testingLatency && nodes.isNotEmpty()) { onTestAllLatency() }
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Speed,
                        contentDescription = "一键测速",
                        tint = p.ink,
                        modifier = Modifier.size(14.dp),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = if (testingLatency) "测速中..." else "一键测速",
                        color = p.ink,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }

            if (nodes.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(6.dp))
                        .background(p.surface)
                        .border(1.dp, p.border, RoundedCornerShape(6.dp))
                        .padding(vertical = 22.dp, horizontal = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "暂无节点 — 请在上方粘贴订阅链接、节点 URI 或导入本地 sing-box JSON",
                        color = p.inkMuted,
                        fontSize = 12.sp,
                    )
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    nodes.forEach { node ->
                        val active = node.tag == selectedNodeTag
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (active) p.invertedBg else p.surface)
                                .border(1.dp, if (active) p.borderStrong else p.border, RoundedCornerShape(6.dp))
                                .clickable { onSelectNode(node.tag) }
                                .padding(horizontal = 10.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .background(if (active) p.invertedInk else Color.Transparent)
                                    .border(1.dp, if (active) p.invertedInk else p.inkMuted),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = node.tag,
                                    color = if (active) p.invertedInk else p.ink,
                                    fontSize = 13.sp,
                                    fontWeight = if (active) FontWeight.Black else FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (node.server.isNotBlank()) {
                                    Text(
                                        text = "${node.server}:${node.port}",
                                        color = if (active) p.invertedInk.copy(alpha = 0.7f) else p.inkMuted,
                                        fontSize = 10.sp,
                                        fontFamily = FontFamily.Monospace,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.width(6.dp))
                            Box(
                                modifier = Modifier
                                    .border(
                                        1.dp,
                                        if (active) p.invertedInk else p.border,
                                        RoundedCornerShape(4.dp),
                                    )
                                    .padding(horizontal = 5.dp, vertical = 2.dp),
                            ) {
                                Text(
                                    text = node.protocolBadge,
                                    color = if (active) p.invertedInk else p.inkMuted,
                                    fontSize = 10.sp,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Rounded.Bolt,
                                    contentDescription = null,
                                    tint = if (active) p.invertedInk else p.inkMuted,
                                    modifier = Modifier.size(13.dp),
                                )
                                Text(
                                    text = node.latencyMs?.let { "${it}ms" } ?: "--",
                                    color = if (active) p.invertedInk else p.ink,
                                    fontSize = 12.sp,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun MonoBoxLogoMark(
    ink: Color,
    bg: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val cx = w * 0.5f
        val top = Path().apply {
            moveTo(cx, h * 0.08f)
            lineTo(w * 0.90f, h * 0.30f)
            lineTo(cx, h * 0.52f)
            lineTo(w * 0.10f, h * 0.30f)
            close()
        }
        val left = Path().apply {
            moveTo(w * 0.10f, h * 0.30f)
            lineTo(cx, h * 0.52f)
            lineTo(cx, h * 0.92f)
            lineTo(w * 0.10f, h * 0.70f)
            close()
        }
        val right = Path().apply {
            moveTo(w * 0.90f, h * 0.30f)
            lineTo(cx, h * 0.52f)
            lineTo(cx, h * 0.92f)
            lineTo(w * 0.90f, h * 0.70f)
            close()
        }
        drawPath(top, color = ink)
        drawPath(left, color = bg)
        drawPath(right, color = ink.copy(alpha = 0.25f))
        val stroke = Stroke(width = w * 0.06f)
        drawPath(left, color = ink, style = stroke)
        drawPath(right, color = ink, style = stroke)
        drawLine(ink, Offset(cx, h * 0.52f), Offset(cx, h * 0.92f), strokeWidth = w * 0.06f)
    }
}
