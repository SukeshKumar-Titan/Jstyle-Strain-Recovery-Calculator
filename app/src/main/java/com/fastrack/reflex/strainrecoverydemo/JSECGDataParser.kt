package com.fastrack.reflex.strainrecoverydemo

import com.jstyle.ecgfilter.ECGFilter

private const val TAG = "JSECGDataParser"

class JSECGDataParser {

    private val filterLock = Any()

    fun initFilter() {
        synchronized(filterLock) {
            ECGFilter.InitVars()
        }
    }

    fun parse(bleData: ByteArray): Triple<Int, List<Float>, List<Float>> {
        val length = bleData.size
        if (length < 2) return Triple(0, emptyList(), emptyList())

        val packetID = bleData[1].toInt() and 0xFF
        val rawPoints = mutableListOf<Float>()
        val filteredPoints = mutableListOf<Float>()
        val count = (length - 2) / 3

        synchronized(filterLock) {
            for (i in 0 until count) {
                val index = 2 + 3 * i
                val value = (bleData[index].toInt() and 0xFF) or
                        ((bleData[index + 1].toInt() and 0xFF) shl 8) or
                        ((bleData[index + 2].toInt() and 0xFF) shl 16)

                rawPoints.add(value.toFloat())

                ECGFilter.ECG_Process(value)
                val filteredValue = ECGFilter.ECG_GetFilteredValue()

                filteredPoints.add(filteredValue.toFloat())
            }
        }

        return Triple(packetID, rawPoints, filteredPoints)
    }
}
