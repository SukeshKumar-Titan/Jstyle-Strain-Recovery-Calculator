package com.fastrack.reflex.strainrecoverydemo

import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader
import java.io.File
import java.util.Calendar
import java.util.Locale
import java.util.TreeMap

/** Reads the `totalSleepList=` packet line written by JSDataSyncCommand. */
object JStyleSleepLogParser {
    private const val SLEEP_PACKET_SIZE = 130
    private val packetRegex = Regex("\\[([^\\[\\]]*)\\]")

    data class SleepSession(
        val startTime: Calendar,
        val endTime: Calendar,
        val deepMinutes: Int,
        val lightMinutes: Int,
        val remMinutes: Int,
        val awakeMinutes: Int
    ) {
        val totalMinutes: Int get() = deepMinutes + lightMinutes + remMinutes + awakeMinutes
    }

    data class SleepLogResult(val sessions: List<SleepSession>, val packetCount: Int) {
        val totalMinutes: Int get() = sessions.sumOf { it.totalMinutes }
    }

    fun parseSleepLogFile(logFile: File): ArrayList<SleepSession> {
        if (!logFile.exists()) return arrayListOf()
        return logFile.inputStream().use { parseSleepLogFile(it).sessions.toCollection(arrayListOf()) }
    }

    fun parseSleepLogFile(input: InputStream): SleepLogResult {
        val packets = mutableListOf<ByteArray>()
        BufferedReader(InputStreamReader(input)).useLines { lines ->
            lines.filter { it.contains("totalSleepList=") }.forEach { line ->
                val data = line.substringAfter("totalSleepList=")
                packetRegex.findAll(data).forEach { match ->
                    val bytes = match.groupValues[1].split(',')
                        .mapNotNull { token ->
                            val hex = token.trim().removePrefix("0x").removePrefix("0X")
                            hex.takeIf { it.isNotEmpty() && it.matches(Regex("[0-9a-fA-F]{1,2}")) }
                                ?.toInt(16)?.toByte()
                        }
                    if (bytes.size == SLEEP_PACKET_SIZE) packets.add(bytes.toByteArray())
                }
            }
        }
        return SleepLogResult(parseSleepPackets(packets), packets.size)
    }

    fun parseSleepPackets(packets: List<ByteArray>): ArrayList<SleepSession> {
        val minutes = TreeMap<Long, Int>()
        packets.forEach { packet ->
            // The final response packet ends in 53 FF and is not a sleep sample packet.
            if (packet.size < SLEEP_PACKET_SIZE ||
                (packet[packet.lastIndex].toInt() == -1 && packet[packet.lastIndex - 1].toInt() == 83)
            ) return@forEach

            val start = Calendar.getInstance().apply {
                set(
                    2000 + bcd(packet[3]), bcd(packet[4]) - 1, bcd(packet[5]),
                    bcd(packet[6]), bcd(packet[7]), 0
                )
                set(Calendar.MILLISECOND, 0)
            }
            val duration = packet[9].toInt() and 0xFF
            if (duration !in 1..120 || 10 + duration > packet.size) return@forEach
            repeat(duration) { index ->
                val timestamp = start.timeInMillis + index * 60_000L
                minutes[timestamp] = packet[10 + index].toInt() and 0xFF
            }
        }
        if (minutes.isEmpty()) return arrayListOf()

        val sessions = mutableListOf<SleepSession>()
        var sessionStart = minutes.firstKey()
        var previousTimestamp = sessionStart
        var counts = StageCounts()
        fun finishSession(endExclusive: Long) {
            if (counts.total > 0) {
                sessions += SleepSession(
                    Calendar.getInstance().apply { timeInMillis = sessionStart },
                    Calendar.getInstance().apply { timeInMillis = endExclusive },
                    counts.deep, counts.light, counts.rem, counts.awake
                )
            }
        }

        minutes.forEach { (timestamp, stage) ->
            val gap = ((timestamp - previousTimestamp) / 60_000L).toInt()
            if (timestamp != sessionStart && gap > 30) {
                finishSession(previousTimestamp + 60_000L)
                sessionStart = timestamp
                counts = StageCounts()
            } else if (gap in 2..30) {
                repeat(gap - 1) { counts.awake++ }
            }
            counts.add(stage)
            previousTimestamp = timestamp
        }
        finishSession(previousTimestamp + 60_000L)
        return ArrayList(sessions)
    }

    private fun bcd(value: Byte): Int {
        val unsigned = value.toInt() and 0xFF
        return ((unsigned ushr 4) * 10) + (unsigned and 0x0F)
    }

    private class StageCounts {
        var deep = 0
        var light = 0
        var rem = 0
        var awake = 0
        val total: Int get() = deep + light + rem + awake

        fun add(stage: Int) {
            when (stage) {
                1 -> deep++
                2 -> light++
                3 -> rem++
                else -> awake++
            }
        }
    }

    fun formatSession(session: SleepSession): String = buildString {
        appendLine("Sleep: ${time(session.startTime)} – ${time(session.endTime)}")
        appendLine("Duration: ${session.totalMinutes} min")
        appendLine("Deep: ${session.deepMinutes} min")
        appendLine("Light: ${session.lightMinutes} min")
        appendLine("REM: ${session.remMinutes} min")
        append("Awake: ${session.awakeMinutes} min")
    }

    private fun time(calendar: Calendar): String = String.format(
        Locale.getDefault(), "%02d:%02d", calendar.get(Calendar.HOUR_OF_DAY), calendar.get(Calendar.MINUTE)
    )
}
