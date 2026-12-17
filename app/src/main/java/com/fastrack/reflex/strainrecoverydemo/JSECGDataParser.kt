package com.fastrack.reflex.strainrecoverydemo

import com.jstyle.ecg.EcgWaveFilter

private const val TAG = "JSECGDataParser"

/**
 * One parsed ECG packet.
 * [heartRate] = last value from processSample() in this packet that is not INVALID_VALUE (-100),
 * or INVALID_VALUE if the packet produced none. QUALITY_BAD (-1000) is passed through.
 */
data class EcgPacket(
    val packetId: Int,
    val rawPoints: List<Float>,
    val filteredPoints: List<Float>,
    val heartRate: Int
)

class JSECGDataParser {

    private val filterLock = Any()

    fun initFilter() {
        synchronized(filterLock) {
            EcgWaveFilter.reset()
        }
    }

    fun parse(bleData: ByteArray): EcgPacket {
        val length = bleData.size
        //length>16
        if (length <= 16) return EcgPacket(0, emptyList(), emptyList(), EcgWaveFilter.INVALID_VALUE)

        val packetID = bleData[1].toInt() and 0xFF
        val rawPoints = mutableListOf<Float>()
        val filteredPoints = mutableListOf<Float>()
        var heartRate = EcgWaveFilter.INVALID_VALUE
        val count = (length - 2) / 3

        synchronized(filterLock) {
            for (i in 0 until count) {
                val index = 2 + 3 * i
                val value = (bleData[index].toInt() and 0xFF) or
                        ((bleData[index + 1].toInt() and 0xFF) shl 8) or
                        ((bleData[index + 2].toInt() and 0xFF) shl 16)

                // before filter
                rawPoints.add(value.toFloat())

                // processSample() returns the heart rate, -100 = no new value
                val hr = EcgWaveFilter.processSample(value)
                if (EcgWaveFilter.INVALID_VALUE != hr) {
                    heartRate = hr
                }

                // after filter
                filteredPoints.add(EcgWaveFilter.filteredValue.toFloat())
            }
        }

        return EcgPacket(packetID, rawPoints, filteredPoints, heartRate)
    }
}
