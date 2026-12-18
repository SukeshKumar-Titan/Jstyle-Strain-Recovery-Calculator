package com.fastrack.reflex.strainrecoverydemo

import android.os.Handler
import android.os.Looper
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/**
 * Port of iOS ECGDataBuffer: BLE packets are pushed into a pool,
 * and one value is emitted every 4 ms (250 Hz) on the main thread.
 */
class EcgDataBuffer(private val sampleRate: Int) {

    private val buffer = ArrayDeque<Float>()
    private val lock = Any()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var executor: ScheduledExecutorService? = null
    private var task: ScheduledFuture<*>? = null

    /** Called on the main thread for each emitted value. */
    var onOutput: ((Float) -> Unit)? = null

    fun appendDataArray(data: List<Float>) {
        if (data.isEmpty()) return
        synchronized(lock) { buffer.addAll(data) }
    }

    fun clear() {
        synchronized(lock) { buffer.clear() }
    }

    fun startOutput() {
        if (task != null) return
        val service = Executors.newSingleThreadScheduledExecutor().also { executor = it }
        // Device sample rate (256 Hz since algorithm 1109) -> one value every ~3.9 ms
        task = service.scheduleAtFixedRate({ outputOneValue() }, 0, 1_000_000L / sampleRate, TimeUnit.MICROSECONDS)
    }

    fun stopOutput() {
        task?.cancel(false)
        task = null
        executor?.shutdownNow()
        executor = null
    }

    private fun outputOneValue() {
        val value = synchronized(lock) { buffer.removeFirstOrNull() } ?: return // pool empty, wait for BLE
        mainHandler.post { onOutput?.invoke(value) }
    }
}
