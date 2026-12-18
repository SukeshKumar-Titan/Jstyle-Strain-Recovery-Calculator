package com.fastrack.reflex.strainrecoverydemo

import android.content.Context
import android.util.Log
import java.io.File
import java.io.FileWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Files are written to the app's external files dir (no storage permission needed):
 *   Android/data/<package>/files/ecg/
 *
 * - ble_log_yyyyMMdd_HHmmss.txt : TX / RX bytes, connection state, device info (one per page open)
 * - ecg_yyyyMMdd_HHmmss.csv     : parsed ECG, row 1 = time of each sample, row 2 = value (one per measurement)
 */
object EcgFileStore {
    private const val TAG = "EcgFileStore"
    private val io = Executors.newSingleThreadExecutor()

    fun dir(context: Context): File =
        File(context.getExternalFilesDir(null) ?: context.filesDir, "ecg").apply { mkdirs() }

    fun fileStamp(time: Long = System.currentTimeMillis()): String =
        SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date(time))

    /** Appends timestamped lines to a txt file on a background thread. */
    class TxtLogger(context: Context) {
        val file: File = File(dir(context), "ble_log_${fileStamp()}.txt")
        private val timeFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)

        fun log(message: String) {
            val line = "${timeFormat.format(Date())}  $message\n"
            io.execute {
                runCatching { FileWriter(file, true).use { it.write(line) } }
                    .onFailure { Log.e(TAG, "Write txt failed", it) }
            }
        }
    }

    /**
     * Collects parsed ECG samples for one measurement.
     * Sample time = measurement start + index * (1000 / sampleRate) ms.
     */
    class CsvRecorder(private val sampleRate: Int) {
        val startTime: Long = System.currentTimeMillis()
        private val rawValues = ArrayList<Float>(100_000)
        private val filteredValues = ArrayList<Float>(100_000)
        private val lock = Any()

        val size: Int get() = synchronized(lock) { filteredValues.size }

        /** [raw] = before filter, [filtered] = after filter; same packet, same length. */
        fun append(raw: List<Float>, filtered: List<Float>) {
            synchronized(lock) {
                rawValues.addAll(raw)
                filteredValues.addAll(filtered)
            }
        }

        /** Writes the CSV on a background thread. [onDone] runs on that thread. */
        fun save(context: Context, onDone: (File?) -> Unit) {
            val (raw, snapshot) = synchronized(lock) { rawValues.toFloatArray() to filteredValues.toFloatArray() }
            if (snapshot.isEmpty()) {
                onDone(null)
                return
            }
            val file = File(dir(context), "ecg_${fileStamp(startTime)}.csv")
            io.execute {
                val result = runCatching {
                    val timeFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
                    val stepMs = 1000.0 / sampleRate
                    file.bufferedWriter().use { w ->
                        // One sample per row: time, before filter, after filter
                        w.write("Time,Raw,Filtered\n")
                        for (i in snapshot.indices) {
                            w.write(timeFormat.format(Date(startTime + (i * stepMs).toLong())))
                            w.write(",")
                            w.write(if (i < raw.size) raw[i].toInt().toString() else "")
                            w.write(",")
                            w.write(snapshot[i].toString())
                            w.write("\n")
                        }
                    }
                    file
                }.onFailure { Log.e(TAG, "Write csv failed", it) }
                onDone(result.getOrNull())
            }
        }
    }
}
