package com.monobox.vpn.vpn

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.core.app.NotificationCompat
import com.monobox.vpn.MainActivity
import com.monobox.vpn.R
import com.monobox.vpn.core.ClashApiClient
import com.monobox.vpn.core.ProxyMode
import com.monobox.vpn.core.SingBoxConfigFactory
import com.monobox.vpn.net.UsageTracker
import hev.htproxy.TProxyService
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

class MonoVpnService : VpnService() {
    private var tunFd: ParcelFileDescriptor? = null
    private var singBoxProcess: Process? = null
    private val api = ClashApiClient()
    private val trafficRunning = AtomicBoolean(false)
    private var trafficThread: Thread? = null
    private lateinit var usageTracker: UsageTracker

    override fun onCreate() {
        super.onCreate()
        usageTracker = UsageTracker.fromContext(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopVpn()
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_MODE -> {
                val mode = ProxyMode.fromApi(intent.getStringExtra(EXTRA_MODE))
                Thread { applyMode(mode) }.start()
                return START_STICKY
            }
            ACTION_SELECT -> {
                val node = intent.getStringExtra(EXTRA_NODE).orEmpty()
                val group = intent.getStringExtra(EXTRA_GROUP).orEmpty()
                    .ifBlank { MonoVpnRuntime.state.value.selectorTag }
                Thread { applyNode(group, node) }.start()
                return START_STICKY
            }
            ACTION_RESET_USAGE -> {
                val snap = usageTracker.resetAll()
                MonoVpnRuntime.update { it.copy(usage = snap) }
                return START_STICKY
            }
            else -> {
                startForeground(NOTIFY_ID, buildNotification())
                Thread { startVpn() }.start()
                return START_STICKY
            }
        }
    }

    override fun onDestroy() {
        stopVpn()
        super.onDestroy()
    }

    override fun onRevoke() {
        stopVpn()
        super.onRevoke()
    }

    private fun startVpn() {
        MonoVpnRuntime.update { it.copy(starting = true, lastError = null) }
        try {
            val snap = MonoVpnRuntime.state.value
            val configJson = snap.activeConfigJson
            if (configJson.isBlank()) error("请先导入订阅、节点或 sing-box JSON 配置")

            val workDir = File(filesDir, "singbox").apply { mkdirs() }
            val cfgFile = File(workDir, "config.json")
            cfgFile.writeText(configJson)

            startSingBox(workDir, cfgFile)

            if (!api.waitUntilReady(10_000L)) {
                val tail = runCatching {
                    File(workDir, "singbox.log").readLines().takeLast(6).joinToString(" | ")
                }.getOrDefault("")
                error("sing-box 启动超时${if (tail.isNotBlank()) ": $tail" else ""}")
            }

            val ver = api.getVersion() ?: "sing-box 1.14.13"
            api.patchMode(snap.mode)
            snap.selectedNode?.takeIf { it.isNotBlank() }?.let { node ->
                api.selectProxy(snap.selectorTag, node)
            }

            establishTun()
            startTun2Socks()

            val freshUsage = usageTracker.startNewSession()
            MonoVpnRuntime.update {
                it.copy(
                    running = true,
                    starting = false,
                    connectedSinceMs = System.currentTimeMillis(),
                    coreVersion = ver,
                    usage = freshUsage,
                    lastError = null,
                )
            }
            startTrafficLoop()
        } catch (e: Exception) {
            MonoVpnRuntime.update {
                it.copy(
                    running = false,
                    starting = false,
                    connectedSinceMs = 0L,
                    lastError = e.message ?: "启动失败",
                )
            }
            stopVpn()
            stopSelf()
        }
    }

    private fun startSingBox(workDir: File, cfgFile: File) {
        singBoxProcess?.destroy()
        val binary = File(applicationInfo.nativeLibraryDir, "libsingbox.so")
        if (!binary.exists()) error("未找到 sing-box 内核 libsingbox.so")
        binary.setExecutable(true, false)
        val logFile = File(workDir, "singbox.log")
        singBoxProcess = ProcessBuilder(
            binary.absolutePath,
            "run",
            "-D", workDir.absolutePath,
            "-c", cfgFile.absolutePath,
        )
            .directory(workDir)
            .redirectErrorStream(true)
            .redirectOutput(logFile)
            .start()
    }

    private fun establishTun() {
        tunFd?.close()
        val builder = Builder()
            .setSession("MonoBox")
            .setMtu(8500)
            .addAddress("10.10.0.2", 32)
            .addRoute("0.0.0.0", 0)
            .addDnsServer("1.1.1.1")
            .addDnsServer("8.8.8.8")
        try {
            builder.addDisallowedApplication(packageName)
        } catch (_: Exception) {
        }
        tunFd = builder.establish() ?: error("无法建立系统 VPN 隧道")
    }

    private fun startTun2Socks() {
        val fd = tunFd ?: error("TUN 接口未就绪")
        val conf = File(filesDir, "hev-socks5-tunnel.yaml")
        conf.writeText(
            """
            tunnel:
              mtu: 8500
              ipv4: 10.10.0.2
            socks5:
              port: ${SingBoxConfigFactory.MIXED_PORT}
              address: 127.0.0.1
              udp: udp
            misc:
              log-level: warn
            """.trimIndent(),
        )
        TProxyService.TProxyStartService(conf.absolutePath, fd.fd)
    }

    private fun startTrafficLoop() {
        trafficRunning.set(true)
        trafficThread?.interrupt()
        trafficThread = Thread {
            while (trafficRunning.get()) {
                api.streamTraffic(
                    shouldContinue = { trafficRunning.get() },
                    onSample = { up, down ->
                        val updated = usageTracker.recordSample(up, down)
                        MonoVpnRuntime.update { it.copy(usage = updated) }
                    },
                )
                if (trafficRunning.get()) {
                    try {
                        Thread.sleep(1000)
                    } catch (_: InterruptedException) {
                        break
                    }
                }
            }
        }.apply {
            isDaemon = true
            start()
        }
    }

    private fun applyMode(mode: ProxyMode) {
        try {
            if (MonoVpnRuntime.state.value.running) {
                api.patchMode(mode)
            }
            MonoVpnRuntime.update { it.copy(mode = mode, lastError = null) }
        } catch (e: Exception) {
            MonoVpnRuntime.update { it.copy(lastError = e.message) }
        }
    }

    private fun applyNode(group: String, node: String) {
        if (node.isBlank()) return
        try {
            if (MonoVpnRuntime.state.value.running) {
                api.selectProxy(group, node)
            }
            MonoVpnRuntime.update { it.copy(selectedNode = node, lastError = null) }
        } catch (e: Exception) {
            MonoVpnRuntime.update { it.copy(lastError = e.message) }
        }
    }

    private fun stopVpn() {
        trafficRunning.set(false)
        trafficThread?.interrupt()
        trafficThread = null
        try {
            TProxyService.TProxyStopService()
        } catch (_: Throwable) {
        }
        try {
            tunFd?.close()
        } catch (_: Exception) {
        }
        tunFd = null
        try {
            singBoxProcess?.destroy()
        } catch (_: Exception) {
        }
        singBoxProcess = null
        val zeroSpeed = usageTracker.snapshot(0L, 0L)
        MonoVpnRuntime.update {
            it.copy(
                running = false,
                starting = false,
                connectedSinceMs = 0L,
                usage = zeroSpeed,
            )
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
    }

    private fun buildNotification(): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, getString(R.string.vpn_channel), NotificationManager.IMPORTANCE_LOW),
            )
        }
        val pi = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(getString(R.string.vpn_running))
            .setSmallIcon(R.drawable.ic_stat_vpn)
            .setContentIntent(pi)
            .setOngoing(true)
            .build()
    }

    companion object {
        const val ACTION_START = "com.monobox.vpn.START"
        const val ACTION_STOP = "com.monobox.vpn.STOP"
        const val ACTION_MODE = "com.monobox.vpn.MODE"
        const val ACTION_SELECT = "com.monobox.vpn.SELECT"
        const val ACTION_RESET_USAGE = "com.monobox.vpn.RESET_USAGE"
        const val EXTRA_MODE = "mode"
        const val EXTRA_NODE = "node"
        const val EXTRA_GROUP = "group"
        private const val CHANNEL = "monobox_vpn"
        private const val NOTIFY_ID = 14
    }
}
