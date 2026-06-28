package com.example.safestep

import android.os.Handler
import android.os.Looper
import kotlin.math.max

class UsageTimer(private val onTick: (String) -> Unit) {
    private val handler = Handler(Looper.getMainLooper())
    private var startedAt: Long? = null

    private val ticker = object : Runnable {
        override fun run() {
            onTick(format())
            handler.postDelayed(this, 1000L)
        }
    }

    fun start() {
        startedAt = System.currentTimeMillis()
        handler.removeCallbacks(ticker)
        handler.post(ticker)
    }

    fun stop() { handler.removeCallbacks(ticker) }

    fun reset() {
        stop()
        startedAt = null
        onTick(format())
    }

    fun format(): String {
        val start = startedAt ?: return "00:00"
        val totalSeconds = max(0L, (System.currentTimeMillis() - start) / 1000L)
        val hours = totalSeconds / 3600
        val minutes = (totalSeconds % 3600) / 60
        val seconds = totalSeconds % 60
        return if (hours > 0) "%d:%02d:%02d".format(hours, minutes, seconds) else "%02d:%02d".format(minutes, seconds)
    }
}
