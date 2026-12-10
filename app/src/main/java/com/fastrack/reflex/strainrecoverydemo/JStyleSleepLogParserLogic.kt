package com.fastrack.reflex.strainrecoverydemo

import java.io.File
import java.util.Calendar
import java.util.Date
import java.util.TreeMap
import kotlin.text.toLong

private const val SLEEP_PACKET_SIZE = 130
private const val SLEEP_END_PACKET_SIZE = 132

object JStyleSleepLogParserLogic {

    private fun ByteArray.isEndPacket(): Boolean {
        return (size > 1 && this[size - 1].toInt() == -1 && this[size - 2].toInt() == 83)
    }

    /**
     * Parses a sleep log file from disk, extracts `totalSleepList=`,
     * converts hex string packets back to byte arrays, and parses them into CoreSleep objects.
     */
    fun parseSleepLogFile(logFile: File): ArrayList<CoreSleep> {
        if (!logFile.exists()) return ArrayList()
        var latestValidPackets = emptyList<ByteArray>()
        logFile.forEachLine { line ->
            if (line.contains("totalSleepList=")) {
                val jsonPart = line.substringAfter("totalSleepList=").trim()
                val occurrencePackets = mutableListOf<ByteArray>()
                try {
                    val innerRegex = """\[(.*?)\]""".toRegex()
                    innerRegex.findAll(jsonPart).forEach { match ->
                        val hexStr = match.groupValues[1].trim()
                        if (hexStr.isNotEmpty()) {
                            val byteArray = hexStr.split(",")
                                .map { it.trim().toInt(16).toByte() }
                                .toByteArray()
                            occurrencePackets.add(byteArray)
                        }
                    }
                } catch (t: Throwable) {
                    t.printStackTrace()
                }

                val hasSleepData = occurrencePackets.any {
                    it.size == SLEEP_PACKET_SIZE && !it.isEndPacket()
                }
                val endsWithTerminator = occurrencePackets.lastOrNull()?.isEndPacket() == true
                if (hasSleepData && endsWithTerminator) {
                    latestValidPackets = occurrencePackets
                }
            }
        }
        return parseSleepPackets(latestValidPackets)
    }

    private fun getDetailData(value: ByteArray): ArrayList<JSSleep> {
        val list = ArrayList<JSSleep>()
        val end = value.isEndPacket()
        if (end) {
            return list
        }

        if (value.size == SLEEP_PACKET_SIZE || (end && value.size == SLEEP_END_PACKET_SIZE)) {
            val calendar = Calendar.getInstance().setCalendar(
                "20${bcd2String(value[3])}".toInt(),
                bcd2String(value[4]).toInt(),
                bcd2String(value[5]).toInt(),
                bcd2String(value[6]).toInt(),
                bcd2String(value[7]).toInt(),
                0,
                0
            )
            val startDate = Calendar.getInstance().apply {
                time = calendar.time
            }
            val durationInMinutes = getValue(value[9], 0)
            val endDate = Calendar.getInstance().apply {
                time = calendar.time
                add(Calendar.MINUTE, durationInMinutes)
            }

            val qualityList = TreeMap<Long, Int>()
            for (j in 0 until durationInMinutes) {
                qualityList[calendar.timeInMillis] = getValue(value[10 + j], 0)
                calendar.add(Calendar.MINUTE, 1)
            }
            list.add(JSSleep(startDate, endDate, 1, qualityList))
        }
        return list
    }

    /**
     * Parses a list of raw sleep packet byte arrays (obtained from logs),
     * filters out end packets, converts them into JSSleep objects, processes them,
     * and converts them into the final CoreSleep format using translateToJStyleRetSleep.
     */
    fun parseSleepPackets(packets: List<ByteArray>): ArrayList<CoreSleep> {
        val allData = ArrayList<JSSleep>()
        for (packet in packets) {
            allData.addAll(getDetailData(packet))
        }
        val processed = processJStyleSleepData(allData)
        return translateToJStyleRetSleep(processed)
    }

    fun parseSleepPacketsFromText(text: String): ArrayList<CoreSleep> {
        val totalSleepLines = text.lineSequence()
            .filter { it.contains("totalSleepList=") }
            .map { it.substringAfter("totalSleepList=").trim() }
            .toList()
        val occurrences = if (totalSleepLines.isEmpty()) listOf(text) else totalSleepLines

        var latestPacketsWithData = emptyList<ByteArray>()
        var latestCompletePackets = emptyList<ByteArray>()
        occurrences.forEach { occurrence ->
            val occurrencePackets = extractPacketArrays(occurrence)
            val hasSleepData = occurrencePackets.any {
                it.size == SLEEP_PACKET_SIZE && !it.isEndPacket()
            }
            if (hasSleepData) {
                latestPacketsWithData = occurrencePackets
                if (occurrencePackets.lastOrNull()?.isEndPacket() == true) {
                    latestCompletePackets = occurrencePackets
                }
            }
        }

        val packets = latestCompletePackets.ifEmpty { latestPacketsWithData }
        return parseSleepPackets(packets)
    }

    private fun extractPacketArrays(text: String): List<ByteArray> {
        val packetRegex = """\[([^\[\]]*)\]""".toRegex()
        return packetRegex.findAll(text).mapNotNull { match ->
            val values = match.groupValues[1].split(',').map { it.trim() }
            if (values.isEmpty() || values.any { !it.matches(Regex("[0-9A-Fa-f]{1,2}")) }) {
                null
            } else {
                values.map { it.toInt(16).toByte() }.toByteArray()
            }
        }.toList()
    }
}


data class JStyleSleep(
    val date: Date,
    val endHour: Int,
    val endMinute: Int,
    val sleepStartingTime: Long,
    val sleepEndingTime: Long,
    val totalMin: Int,
    val sleepSlotSize: Int,
    val packets: Int,
    val lightCount: Int,
    val deepCount: Int,
    val awakeCount: Int,
    val lightMinutes: Long,
    val deepMinutes: Long,
    val remMinutes: Long,
    var details: TreeMap<Long, JStyleSleepItem>,
) : CoreSleep



data class JSSleep(
    val startTime: Calendar,
    val endTime: Calendar,
    val unitLength: Int,
    val sleepQuality: TreeMap<Long, Int>,
)

fun Calendar.setCalendar(
    year: Int,
    month: Int = 1,
    day: Int = 1,
    hourOfDay: Int = 0,
    min: Int = 0,
    sec: Int = 0,
    ms: Int = 0
): Calendar {
    set(year, month - 1, day, hourOfDay, min, sec)
    set(Calendar.MILLISECOND, ms)
    return this
}


@androidx.annotation.Keep
interface CoreSleep
