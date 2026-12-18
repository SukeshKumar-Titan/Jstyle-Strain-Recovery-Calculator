package com.fastrack.reflex.strainrecoverydemo

import java.io.File
import java.util.Calendar
import java.util.TreeMap

private const val STEP_RECORD_SIZE = 25
private const val STEPS_BYTES_KEY = "finaResponseBytes"

@androidx.annotation.Keep
data class JStyleStepsRecord(
    val date: Calendar,
    val steps: Int,
    val calories: Float,
    val distance: Float,
    val minuteSteps: List<Int>,
    val recordIndex: Int,
    val byteOffset: Int,
)

@androidx.annotation.Keep
data class JStyleStepsLogParseResult(
    val rawByteArrays: List<ByteArray>,
    val records: List<JStyleStepsRecord>,
    val dailySummaries: List<RJSSteps>,
    val errors: List<String>,
) {
    val totalBytes: Int = rawByteArrays.sumOf { it.size }
}

object JStyleStepLogParser {

    fun parseStepsLogFile(logFile: File): JStyleStepsLogParseResult {
        if (!logFile.exists()) {
            return JStyleStepsLogParseResult(emptyList(), emptyList(), emptyList(), listOf("Log file does not exist"))
        }
        return parseStepsLogText(logFile.readText())
    }

    fun parseStepsLogText(text: String): JStyleStepsLogParseResult {
        val errors = mutableListOf<String>()
        val arrays = extractByteArrays(text, errors)
        if (arrays.isEmpty()) {
            errors.add("No $STEPS_BYTES_KEY arrays found in the input")
            return JStyleStepsLogParseResult(emptyList(), emptyList(), emptyList(), errors)
        }

        val allRecords = mutableListOf<JStyleStepsRecord>()
        arrays.forEachIndexed { index, bytes ->
            val label = "occurrence ${index + 1}"
            val result = parseRecordsFromBytes(bytes, label)
            allRecords.addAll(result.records)
            errors.addAll(result.errors)
        }

        val dailySummaries = buildDailySummaries(allRecords)
        return JStyleStepsLogParseResult(arrays, allRecords, dailySummaries, errors)
    }

    private data class RecordParseResult(
        val records: List<JStyleStepsRecord>,
        val errors: List<String>,
    )

    private fun parseRecordsFromBytes(bytes: ByteArray, label: String): RecordParseResult {
        val errors = mutableListOf<String>()
        if (bytes.isEmpty()) {
            errors.add("$label: empty byte array")
            return RecordParseResult(emptyList(), errors)
        }

        val alignment = findBestAlignment(bytes)
        if (alignment != 0) {
            errors.add("$label: adjusted record alignment by $alignment byte(s)")
        }

        val records = mutableListOf<JStyleStepsRecord>()
        var index = alignment
        var recordIndex = 0
        while (index + STEP_RECORD_SIZE <= bytes.size) {
            val recordBytes = bytes.copyOfRange(index, index + STEP_RECORD_SIZE)
            val record = parseRecord(recordBytes, recordIndex, index, errors)
            if (record != null) {
                records.add(record)
            }
            index += STEP_RECORD_SIZE
            recordIndex++
        }

        val remainder = bytes.size - index
        if (remainder > 0) {
            errors.add("$label: ignored $remainder trailing byte(s) after full records")
        }

        return RecordParseResult(records, errors)
    }

    private fun parseRecord(
        recordBytes: ByteArray,
        recordIndex: Int,
        byteOffset: Int,
        errors: MutableList<String>,
    ): JStyleStepsRecord? {
        if (recordBytes.size < STEP_RECORD_SIZE) {
            errors.add("Record $recordIndex: expected $STEP_RECORD_SIZE bytes, found ${recordBytes.size}")
            return null
        }

        val year = parseBcd(recordBytes[3])
        val month = parseBcd(recordBytes[4])
        val day = parseBcd(recordBytes[5])
        val hour = parseBcd(recordBytes[6])
        val minute = parseBcd(recordBytes[7])
        val second = parseBcd(recordBytes[8])

        if (year == null || month == null || day == null || hour == null || minute == null || second == null) {
            errors.add("Record $recordIndex: invalid BCD timestamp at offset $byteOffset")
            return null
        }

        if (!isValidDateTime(year, month, day, hour, minute, second)) {
            errors.add("Record $recordIndex: out-of-range timestamp $year-$month-$day $hour:$minute:$second")
            return null
        }

        val date = Calendar.getInstance().setCalendar(
            2000 + year,
            month,
            day,
            hour,
            minute,
            second,
            0,
        )

        var steps = 0
        for (j in 0..1) {
            steps += getValue(recordBytes[9 + j], j)
        }

        var calories = 0f
        for (j in 0..1) {
            calories += getValue(recordBytes[11 + j], j)
        }

        var distance = 0f
        for (j in 0..1) {
            distance += getValue(recordBytes[13 + j], j)
        }

        val minuteSteps = ArrayList<Int>()
        for (j in 0 until 10) {
            minuteSteps.add(getValue(recordBytes[15 + j], 0))
        }

        return JStyleStepsRecord(
            date = date,
            steps = steps,
            calories = calories / 100,
            distance = distance,
            minuteSteps = minuteSteps,
            recordIndex = recordIndex,
            byteOffset = byteOffset,
        )
    }

    private fun buildDailySummaries(records: List<JStyleStepsRecord>): List<RJSSteps> {
        return records.groupBy { it.date.time.atStartOfDay() }
            .toSortedMap()
            .map { (day, dayRecords) ->
                RJSSteps(
                    date = day.atStartOfDay(),
                    offset = 0,
                    slotDuration = 10,
                    totalSteps = dayRecords.sumOf { it.steps }.toLong(),
                    totalCalories = dayRecords.sumOf { it.calories.toDouble() }.toLong(),
                    totalDistance = dayRecords.sumOf { it.distance.toDouble() }.toLong(),
                    totalActiveTime = 0,
                    stepsDetails = buildSlotDetails(dayRecords),
                )
            }
    }

    private fun buildSlotDetails(records: List<JStyleStepsRecord>): TreeMap<Long, StepsSlotData> {
        return TreeMap<Long, StepsSlotData>().apply {
            records.sortedBy { it.date.timeInMillis }.forEach { record ->
                put(
                    record.date.timeInMillis,
                    StepsSlotData(
                        mode = SportsMode.NONE,
                        steps = record.steps.toLong(),
                        activeTime = 0,
                        calories = record.calories.toLong(),
                        distance = record.distance.toLong(),
                        isBandWorn = true,
                    )
                )
            }
        }
    }

    private fun extractByteArrays(text: String, errors: MutableList<String>): List<ByteArray> {
        val arrays = mutableListOf<ByteArray>()
        var searchIndex = 0
        while (true) {
            val keyIndex = text.indexOf(STEPS_BYTES_KEY, searchIndex, ignoreCase = true)
            if (keyIndex == -1) break
            val bracketIndex = text.indexOf('[', keyIndex)
            if (bracketIndex == -1) {
                errors.add("Found $STEPS_BYTES_KEY but could not locate '['")
                break
            }
            val endIndex = findMatchingBracket(text, bracketIndex)
            if (endIndex == -1) {
                errors.add("Could not find closing ']' for $STEPS_BYTES_KEY at index $bracketIndex")
                break
            }
            val content = text.substring(bracketIndex + 1, endIndex)
            val parsed = parseByteArray(content, errors)
            if (parsed.isNotEmpty()) {
                arrays.add(parsed)
            }
            searchIndex = endIndex + 1
        }

        if (arrays.isEmpty()) {
            val fallbackBracket = text.indexOf('[')
            if (fallbackBracket >= 0) {
                val fallbackEnd = findMatchingBracket(text, fallbackBracket)
                if (fallbackEnd > fallbackBracket) {
                    val content = text.substring(fallbackBracket + 1, fallbackEnd)
                    val parsed = parseByteArray(content, errors)
                    if (parsed.isNotEmpty()) {
                        arrays.add(parsed)
                    }
                }
            }
        }

        return arrays
    }

    private fun parseByteArray(content: String, errors: MutableList<String>): ByteArray {
        val values = content.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        if (values.isEmpty()) return ByteArray(0)
        val bytes = ArrayList<Byte>(values.size)
        values.forEachIndexed { index, token ->
            val number = token.toIntOrNull()
            if (number == null) {
                errors.add("Invalid byte value '$token' at position $index")
            } else {
                bytes.add(number.toByte())
            }
        }
        return bytes.toByteArray()
    }

    private fun findMatchingBracket(text: String, startIndex: Int): Int {
        if (startIndex !in text.indices || text[startIndex] != '[') return -1
        var depth = 0
        for (i in startIndex until text.length) {
            when (text[i]) {
                '[' -> depth++
                ']' -> {
                    depth--
                    if (depth == 0) return i
                }
            }
        }
        return -1
    }

    private fun findBestAlignment(bytes: ByteArray): Int {
        val maxOffset = minOf(STEP_RECORD_SIZE - 1, bytes.size - STEP_RECORD_SIZE)
        var bestOffset = 0
        var bestScore = -1
        for (offset in 0..maxOffset) {
            var score = 0
            var index = offset
            while (index + STEP_RECORD_SIZE <= bytes.size) {
                if (isLikelyRecord(bytes, index)) score++
                index += STEP_RECORD_SIZE
            }
            if (score > bestScore) {
                bestScore = score
                bestOffset = offset
            }
        }
        return bestOffset
    }

    private fun isLikelyRecord(bytes: ByteArray, start: Int): Boolean {
        if (bytes[start].toInt() != 0x52) return false
        val year = parseBcd(bytes[start + 3]) ?: return false
        val month = parseBcd(bytes[start + 4]) ?: return false
        val day = parseBcd(bytes[start + 5]) ?: return false
        val hour = parseBcd(bytes[start + 6]) ?: return false
        val minute = parseBcd(bytes[start + 7]) ?: return false
        val second = parseBcd(bytes[start + 8]) ?: return false
        return isValidDateTime(year, month, day, hour, minute, second)
    }

    private fun parseBcd(value: Byte): Int? {
        val hex = byteToHexString(value)
        val cleaned = if (hex.length > 2) hex.takeLast(2) else hex
        return cleaned.toIntOrNull()
    }

    private fun isValidDateTime(
        year: Int,
        month: Int,
        day: Int,
        hour: Int,
        minute: Int,
        second: Int,
    ): Boolean {
        return year in 0..99 &&
                month in 1..12 &&
                day in 1..31 &&
                hour in 0..23 &&
                minute in 0..59 &&
                second in 0..59
    }
}
