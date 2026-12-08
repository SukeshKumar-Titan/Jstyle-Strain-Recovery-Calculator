package com.fastrack.reflex.strainrecoverydemo

import java.util.Calendar
import java.util.TreeMap

fun processJStyleSleepData(unprocessedData: ArrayList<JSSleep>): ArrayList<JSSleep> {
    return ArrayList<JSSleep>().apply {
        if (unprocessedData.isNotEmpty()) {
            val sortedDataList = unprocessedData.sortedBy { it.startTime.timeInMillis }

            var currentBatch = mutableListOf<JSSleep>()
            var currentEndTime = sortedDataList.first().endTime

            sortedDataList.forEachIndexed { index, data ->
                val dataEndTime = data.endTime
                if (index > 0) {
                    val gapInMinutes = differenceInMinutes(currentEndTime.time, data.startTime.time)
                    if (gapInMinutes > 30) {
                        if (currentBatch.isNotEmpty()) {
                            add(mergeJStyleSleepData(currentBatch))
                        }
                        currentBatch = mutableListOf()
                    } else if (gapInMinutes > 0) {
                        val fillerIntList = TreeMap<Long, Int>()
                        val startTimeCal = currentEndTime.clone() as Calendar
                        val endTimeCal = Calendar.getInstance().apply {
                            time = startTimeCal.time
                            add(Calendar.MINUTE, gapInMinutes)
                        }
                        val fillerStartTime = currentEndTime.clone() as Calendar
                        for (i in 1..gapInMinutes) {
                            fillerStartTime.add(Calendar.MINUTE, 1)
                            fillerIntList[fillerStartTime.timeInMillis] = 4
                        }
                        currentBatch.add(JSSleep(startTimeCal, endTimeCal, gapInMinutes, fillerIntList))
                    }
                }
                currentBatch.add(data)
                currentEndTime = maxOf(currentEndTime, dataEndTime)
            }

            if (currentBatch.isNotEmpty()) {
                add(mergeJStyleSleepData(currentBatch))
            }
        }
    }
}

fun translateToJStyleRetSleep(processedData: ArrayList<JSSleep>): ArrayList<CoreSleep> {
    return ArrayList<CoreSleep>().apply {
        processedData.forEach {
            add(
                JStyleSleep(
                    it.endTime.time.atStartOfDay(),
                    it.endTime.hour(),
                    it.endTime.min(),
                    it.startTime.timeInMillis,
                    it.endTime.timeInMillis,
                    it.sleepQuality.size,
                    1,
                    0,
                    it.sleepQuality.values.count { sq -> sq == 2 },
                    it.sleepQuality.values.count { sq -> sq == 1 },
                    it.sleepQuality.values.count { sq -> sq != 1 && sq != 2 && sq != 3 },
                    it.sleepQuality.values.count { sq -> sq == 2 }.toLong(),
                    it.sleepQuality.values.count { sq -> sq == 1 }.toLong(),
                    it.sleepQuality.values.count { sq -> sq != 1 && sq != 2 && sq != 3 }.toLong(),
                    getAccumulatedJStyleSleepSlotDetails(it.sleepQuality),
                ),
            )
        }
    }
}

private fun mergeJStyleSleepData(sleepDataList: List<JSSleep>): JSSleep {
    val startTimestamp = sleepDataList.first().startTime
    val endTimestamp = sleepDataList.last().startTime.clone() as Calendar
    endTimestamp.add(Calendar.MINUTE, sleepDataList.last().sleepQuality.size)
    val totalLength = sleepDataList.sumOf { it.sleepQuality.size }
    val combinedIntList = TreeMap<Long, Int>().apply {
        sleepDataList.forEach { putAll(it.sleepQuality) }
    }
    return JSSleep(startTimestamp, endTimestamp, totalLength, combinedIntList)
}

private fun getAccumulatedJStyleSleepSlotDetails(
    list: TreeMap<Long, Int>,
): TreeMap<Long, JStyleSleepItem> {
    val result = TreeMap<Long, JStyleSleepItem>()

    var prevTime = list.firstKey()
    var prevSleepStatus = list[prevTime] ?: 0
    var prevDuration = 1

    list.entries.drop(1).forEach { (currentTimeStamp, currentSleepStatus) ->
        if (currentSleepStatus == prevSleepStatus) {
            prevDuration++
        } else {
            result[prevTime] = JStyleSleepItem(
                duration = prevDuration,
                sleepMode = CoreSleepMode.jsConversion(prevSleepStatus),
            )

            prevDuration = 1
            prevTime = currentTimeStamp
            prevSleepStatus = currentSleepStatus
        }
    }

    result[prevTime] = JStyleSleepItem(
        duration = prevDuration,
        sleepMode = CoreSleepMode.jsConversion(prevSleepStatus),
    )

    return result
}


/**
 * Filters short intermediate sleep stage noise (< 3 minutes duration) from a list of [JSSleep] objects.
 *
 * Rules:
 * - Collects minute-level entries from each [JSSleep]'s qualityList.
 * - Sorts entries chronologically by epoch timestamp.
 * - Partitions entries into contiguous 1-minute blocks (diff == 60_000 ms).
 * - For intermediate stages surrounded by the same sleep status:
 *   - If intermediate stage(s) duration is strictly less than 3 minutes, replaces intermediate status with surrounding status.
 * - Rebuilds [JSSleep] objects with updated sleepQuality maps while preserving original startTime, endTime, unitLength, and timestamps.
 */
fun filterSleepStageNoise(sleepDataList: List<JSSleep>): ArrayList<JSSleep> {
    if (sleepDataList.isEmpty()) return ArrayList()

    val allEntries = ArrayList<Pair<Long, Int>>()
    for (jsSleep in sleepDataList) {
        for ((timestamp, status) in jsSleep.sleepQuality) {
            allEntries.add(Pair(timestamp, status))
        }
    }

    if (allEntries.isEmpty()) return ArrayList(sleepDataList)

    val sortedEntries = allEntries.sortedBy { it.first }

    val contiguousBlocks = mutableListOf<MutableList<Pair<Long, Int>>>()
    var currentBlock = mutableListOf<Pair<Long, Int>>()

    for (entry in sortedEntries) {
        if (currentBlock.isEmpty()) {
            currentBlock.add(entry)
        } else {
            val prevTimestamp = currentBlock.last().first
            if (entry.first - prevTimestamp == 60_000L) {
                currentBlock.add(entry)
            } else {
                contiguousBlocks.add(currentBlock)
                currentBlock = mutableListOf(entry)
            }
        }
    }
    if (currentBlock.isNotEmpty()) {
        contiguousBlocks.add(currentBlock)
    }

    val filteredEntriesMap = HashMap<Long, Int>()
    for (block in contiguousBlocks) {
        val filteredBlock = filterContiguousBlock(block)
        for (pair in filteredBlock) {
            filteredEntriesMap[pair.first] = pair.second
        }
    }

    val resultList = ArrayList<JSSleep>()
    for (jsSleep in sleepDataList) {
        val updatedQualityList = TreeMap<Long, Int>()
        for ((timestamp, originalStatus) in jsSleep.sleepQuality) {
            val newStatus = filteredEntriesMap[timestamp] ?: originalStatus
            updatedQualityList[timestamp] = newStatus
        }
        resultList.add(
            JSSleep(
                startTime = jsSleep.startTime,
                endTime = jsSleep.endTime,
                unitLength = jsSleep.unitLength,
                sleepQuality = updatedQualityList
            )
        )
    }

    return resultList
}

private data class SleepSegment(
    val status: Int,
    val startIndex: Int,
    val endIndex: Int,
    val duration: Int
)

private fun filterContiguousBlock(block: List<Pair<Long, Int>>): List<Pair<Long, Int>> {
    if (block.size < 3) return block

    val statuses = block.map { it.second }.toMutableList()

    var modified = true
    while (modified) {
        modified = false
        val segments = mutableListOf<SleepSegment>()
        var start = 0
        var currentStatus = statuses[0]

        for (i in 1 until statuses.size) {
            if (statuses[i] != currentStatus) {
                segments.add(SleepSegment(currentStatus, start, i - 1, i - start))
                start = i
                currentStatus = statuses[i]
            }
        }
        segments.add(SleepSegment(currentStatus, start, statuses.size - 1, statuses.size - start))

        if (segments.size < 3) break

        for (i in 1 until segments.size - 1) {
            val prevStatus = segments[i - 1].status
            var totalDuration = 0
            for (j in i until segments.size - 1) {
                totalDuration += segments[j].duration
                if (totalDuration >= 3) break

                val nextStatus = segments[j + 1].status
                if (prevStatus == nextStatus) {
                    val fromIdx = segments[i].startIndex
                    val toIdx = segments[j].endIndex
                    for (k in fromIdx..toIdx) {
                        statuses[k] = prevStatus
                    }
                    modified = true
                    break
                }
            }
            if (modified) break
        }
    }

    return block.mapIndexed { index, pair -> Pair(pair.first, statuses[index]) }
}

