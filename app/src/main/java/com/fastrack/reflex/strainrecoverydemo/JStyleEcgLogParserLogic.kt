package com.fastrack.reflex.strainrecoverydemo

/** Extracts decimal ByteArray entries from the finalEcgData field in a JStyle ECG log. */
object JStyleEcgLogParserLogic {
    private const val ECG_DATA_KEY = "finalEcgData="
    private val packetRegex = Regex("\\[((?:\\s*-?\\d+\\s*,)*\\s*-?\\d+\\s*)]")

    fun parsePackets(text: String): List<ByteArray> {
        val payload = text.lineSequence()
            .mapNotNull { line ->
                val keyIndex = line.indexOf(ECG_DATA_KEY)
                if (keyIndex < 0) null else line.substring(keyIndex + ECG_DATA_KEY.length)
            }
            .lastOrNull()
            ?: text

        val packetValues = packetRegex.findAll(payload)
            .map { match -> match.groupValues[1] }
            .toList()
        require(packetValues.isNotEmpty()) { "No finalEcgData byte arrays found" }

        return packetValues.mapIndexed { packetIndex, valueList ->
            val values = valueList.split(',').map { token ->
                val value = token.trim().toIntOrNull()
                    ?: error("Invalid byte in ECG packet ${packetIndex + 1}")
                require(value in -128..255) { "Byte value $value is out of range" }
                value.toByte()
            }
            ByteArray(values.size) { values[it] }
        }
    }
}
