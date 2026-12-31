package com.monobox.vpn.net

import android.content.Context
import android.content.SharedPreferences
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class UsageSnapshot(
    val upSpeedBps: Long = 0L,
    val downSpeedBps: Long = 0L,
    val sessionUpBytes: Long = 0L,
    val sessionDownBytes: Long = 0L,
    val todayUpBytes: Long = 0L,
    val todayDownBytes: Long = 0L,
    val totalUpBytes: Long = 0L,
    val totalDownBytes: Long = 0L,
) {
    val sessionTotalBytes: Long get() = sessionUpBytes + sessionDownBytes
    val todayTotalBytes: Long get() = todayUpBytes + todayDownBytes
    val allTimeTotalBytes: Long get() = totalUpBytes + totalDownBytes
}

class UsageTracker(
    private val prefs: SharedPreferences,
    private val dateProvider: () -> String = {
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
    },
) {
    private var todayKey: String = prefs.getString(KEY_TODAY_DATE, "") ?: ""
    private var sessionUp = 0L
    private var sessionDown = 0L
    private var todayUp = prefs.getLong(KEY_TODAY_UP, 0L)
    private var todayDown = prefs.getLong(KEY_TODAY_DOWN, 0L)
    private var totalUp = prefs.getLong(KEY_TOTAL_UP, 0L)
    private var totalDown = prefs.getLong(KEY_TOTAL_DOWN, 0L)
    private var ticksSinceSave = 0

    init {
        ensureToday()
    }

    @Synchronized
    fun startNewSession(): UsageSnapshot {
        ensureToday()
        sessionUp = 0L
        sessionDown = 0L
        return current(0L, 0L)
    }

    @Synchronized
    fun recordSample(upBytesDelta: Long, downBytesDelta: Long): UsageSnapshot {
        ensureToday()
        val up = upBytesDelta.coerceAtLeast(0L)
        val down = downBytesDelta.coerceAtLeast(0L)
        sessionUp += up
        sessionDown += down
        todayUp += up
        todayDown += down
        totalUp += up
        totalDown += down
        ticksSinceSave++
        if (ticksSinceSave >= 5 || up > 0L || down > 0L) {
            persist()
            ticksSinceSave = 0
        }
        return current(up, down)
    }

    @Synchronized
    fun resetAll(): UsageSnapshot {
        todayKey = dateProvider()
        sessionUp = 0L
        sessionDown = 0L
        todayUp = 0L
        todayDown = 0L
        totalUp = 0L
        totalDown = 0L
        persist()
        return current(0L, 0L)
    }

    @Synchronized
    fun snapshot(upSpeed: Long = 0L, downSpeed: Long = 0L): UsageSnapshot {
        ensureToday()
        return current(upSpeed, downSpeed)
    }

    private fun ensureToday() {
        val nowKey = dateProvider()
        if (todayKey != nowKey) {
            todayKey = nowKey
            todayUp = 0L
            todayDown = 0L
            persist()
        }
    }

    private fun persist() {
        prefs.edit()
            .putString(KEY_TODAY_DATE, todayKey)
            .putLong(KEY_TODAY_UP, todayUp)
            .putLong(KEY_TODAY_DOWN, todayDown)
            .putLong(KEY_TOTAL_UP, totalUp)
            .putLong(KEY_TOTAL_DOWN, totalDown)
            .apply()
    }

    private fun current(upSpeed: Long, downSpeed: Long) = UsageSnapshot(
        upSpeedBps = upSpeed,
        downSpeedBps = downSpeed,
        sessionUpBytes = sessionUp,
        sessionDownBytes = sessionDown,
        todayUpBytes = todayUp,
        todayDownBytes = todayDown,
        totalUpBytes = totalUp,
        totalDownBytes = totalDown,
    )

    companion object {
        private const val PREFS_NAME = "monobox_usage"
        private const val KEY_TODAY_DATE = "today_date"
        private const val KEY_TODAY_UP = "today_up"
        private const val KEY_TODAY_DOWN = "today_down"
        private const val KEY_TOTAL_UP = "total_up"
        private const val KEY_TOTAL_DOWN = "total_down"

        fun fromContext(context: Context): UsageTracker =
            UsageTracker(context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE))
    }
}
