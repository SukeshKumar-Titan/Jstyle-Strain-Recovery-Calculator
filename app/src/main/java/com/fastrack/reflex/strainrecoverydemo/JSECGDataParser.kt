package com.fastrack.reflex.strainrecoverydemo

import com.jstyle.ecg.EcgWaveFilter

private const val TAG = "JSECGDataParser"

/**
 * One parsed ECG packet.
 * [heartRate] = last value from processSample() in this packet that is > 0, or INVALID_VALUE (-100).
 * [qualityBad] = processSample() returned QUALITY_BAD (-1000) for some point in this packet.
 */
data class EcgPacket(
    val packetId: Int,
    val rawPoints: List<Float>,
    val filteredPoints: List<Float>,
    val heartRate: Int,
    val qualityBad: Boolean = false
)

/**
 * Algorithm 1109 (see ECG算法说明.md):
 * - Pass the device's raw 24-bit ADC value; never invert it for the right hand, reset(isRightHand) does that.
 * - Single thread, in sample order. Read filteredValue right after each processSample().
 */
class JSECGDataParser {

    private val filterLock = Any()

    /** Call before every measurement, including a re-measurement after -1000. */
    fun initFilter(isRightHand: Boolean = false) {
        synchronized(filterLock) {
            EcgWaveFilter.reset(isRightHand)
        }
    }

    /** Whole-measurement heart rate (V8_HR_Result_Output). Call once when the measurement ends. -100 = none. */
    fun outputHeartRate(): Int = synchronized(filterLock) { EcgWaveFilter.outputHeartRate() }

    fun parse(bleData: ByteArray): EcgPacket {
        val length = bleData.size
        //length>16
        if (length <= 16) return EcgPacket(0, emptyList(), emptyList(), EcgWaveFilter.INVALID_VALUE)

        val packetID = bleData[1].toInt() and 0xFF
        val rawPoints = mutableListOf<Float>()
        val filteredPoints = mutableListOf<Float>()
        var heartRate = EcgWaveFilter.INVALID_VALUE
        var qualityBad = false
        val count = (length - 2) / 3

        synchronized(filterLock) {
            for (i in 0 until count) {
                val index = 2 + 3 * i
                val value = (bleData[index].toInt() and 0xFF) or
                        ((bleData[index + 1].toInt() and 0xFF) shl 8) or
                        ((bleData[index + 2].toInt() and 0xFF) shl 16)

                // before filter
                rawPoints.add(value.toFloat())

                // processSample() returns heart rate / -100 / -1000
                val hr = EcgWaveFilter.processSample(value)
                when {
                    hr == EcgWaveFilter.QUALITY_BAD -> qualityBad = true
                    hr > 0 -> heartRate = hr
                }

                // after filter: read right after processSample()
                filteredPoints.add(EcgWaveFilter.filteredValue.toFloat())
            }
        }

        return EcgPacket(packetID, rawPoints, filteredPoints, heartRate, qualityBad)
    }
}
