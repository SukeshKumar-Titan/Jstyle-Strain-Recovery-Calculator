package com.fastrack.reflex.strainrecoverydemo

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.util.Log
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.fastrack.reflex.strainrecoverydemo.databinding.ActivityMainBinding
import com.jstyle.strainrecovery.NightlySample
import com.jstyle.strainrecovery.SportActivity
import com.jstyle.strainrecovery.StrainRecovery
import com.jstyle.strainrecovery.StrainRecoveryResult
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private var selectedUri: Uri? = null

    private val pickLogFile = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        selectedUri = uri
        if (uri != null) {
            kotlin.runCatching {
                contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
        }
        updateFilePath()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.version.text = "SDK Version: ${StrainRecovery.version()}"
        binding.pickFileButton.setOnClickListener { pickLogFile.launch(arrayOf("text/*", "*/*")) }
        binding.runButton.setOnClickListener { runCalculation() }

        updateFilePath()
    }

    private fun updateFilePath() {
        binding.filePath.text = selectedUri?.toString() ?: "No file selected"
    }

    private fun runCalculation() {
        val uri = selectedUri
        if (uri == null) {
            binding.status.text = "Status: Please pick a log file"
            return
        }
        binding.status.text = "Status: Parsing log..."
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) { parseLog(uri) }
            if (result == null) {
                binding.status.text = "Status: Failed to parse log"
                return@launch
            }
            binding.status.text = "Status: Running calculation..."
            val srResult = StrainRecovery.calculateWithSleepRaw(
                sleepRaw = result.sleepRaw,
                lastNightHrvArray = result.lastNightHrvArray,
                lastNightHrArray = result.lastNightHrArray,
                dynamicHrArray = result.dynamicHrArray,
                staticHrArray = result.staticHrArray,
                birthday = result.birthday,
                history = result.history,
                activities = result.activities,
                dynamicHrSeconds = result.dynamicHrSeconds,
                staticHrSeconds = result.staticHrSeconds
            )

            val output = buildOutputJson(result, srResult)
            binding.summary.text = buildSummary(result, srResult)
            binding.inputs.text = result.toDisplayString()
            binding.output.text = output
            binding.status.text = "Status: Done"
            logResult(result, srResult, output)
        }
    }

    private fun parseLog(uri: Uri): StrainInputs? {
        val lines = readAllLines(uri)
        val strainLines = lines.filter {
            it.contains("Strain inputs", ignoreCase = true) || it.contains("(part")
        }
        if (strainLines.isEmpty()) return null

        val combined = StringBuilder()
        strainLines.forEach { line ->
            val cleaned = line.substringAfter("Strain inputs ->", line)
                .replace("(part", "")
                .replace("/18)", "")
            combined.append(cleaned)
            combined.append(' ')
        }

        val text = combined.toString()
        val sleepRaw = parseIntArray(text, "sleepRaw")
        val lastNightHrvArray = parseIntArray(text, "lastNightHrvArray")
        val lastNightHrArray = parseIntArray(text, "lastNightHrArray")
        val dynamicHrArray = parseIntArray(text, "dynamicHrArray")
        val staticHrArray = parseIntArray(text, "staticHrArray")
        val birthday = parseStringValue(text, "birthday") ?: "1999-08-13"
        val history = parseHistory(text)
        val activities = parseActivities(text)

        if (sleepRaw == null || lastNightHrvArray == null || lastNightHrArray == null ||
            dynamicHrArray == null || staticHrArray == null
        ) {
            return null
        }

        return StrainInputs(
            sleepRaw = sleepRaw,
            lastNightHrvArray = lastNightHrvArray,
            lastNightHrArray = lastNightHrArray,
            dynamicHrArray = dynamicHrArray,
            staticHrArray = staticHrArray,
            birthday = birthday,
            history = history,
            activities = activities,
            dynamicHrSeconds = 1.0,
            staticHrSeconds = 60.0
        )
    }

    private fun readAllLines(uri: Uri): List<String> {
        contentResolver.openInputStream(uri).use { inputStream ->
            if (inputStream == null) return emptyList()
            val reader = BufferedReader(InputStreamReader(inputStream))
            return reader.readLines()
        }
    }

    private fun parseIntArray(text: String, key: String): IntArray? {
        val startIndex = text.indexOf("$key=")
        if (startIndex == -1) return null
        val bracketStart = text.indexOf('[', startIndex)
        val bracketEnd = findMatchingBracket(text, bracketStart)
        if (bracketStart == -1 || bracketEnd == -1) return null
        val content = text.substring(bracketStart + 1, bracketEnd)
        val values = content.split(',')
            .mapNotNull { it.trim().takeIf { value -> value.isNotEmpty() }?.toIntOrNull() }
        return values.toIntArray()
    }

    private fun parseStringValue(text: String, key: String): String? {
        val startIndex = text.indexOf("$key=")
        if (startIndex == -1) return null
        val afterKey = text.substring(startIndex + key.length + 1)
        val endIndex = afterKey.indexOf(',').takeIf { it >= 0 } ?: afterKey.length
        return afterKey.substring(0, endIndex).trim().trim('"')
    }

    private fun parseHistory(text: String): List<NightlySample> {
        val startIndex = text.indexOf("history=")
        if (startIndex == -1) return emptyList()
        val bracketStart = text.indexOf('[', startIndex)
        val bracketEnd = findMatchingBracket(text, bracketStart)
        if (bracketStart == -1 || bracketEnd == -1) return emptyList()
        val content = text.substring(bracketStart + 1, bracketEnd)
        if (content.isBlank()) return emptyList()

        val items = mutableListOf<NightlySample>()
        val objectRegex = Regex("\\{[^}]*\\}")
        val dateRegex = Regex("date\\s*[:=]\\s*\"?([0-9\\-\\.]+)\"?")
        val hrvRegex = Regex("hrvAvg\\s*[:=]\\s*([0-9.\\-]+)")
        val minHrRegex = Regex("minHr\\s*[:=]\\s*([0-9.\\-]+)")

        objectRegex.findAll(content).forEach { match ->
            val obj = match.value
            val dateValue = dateRegex.find(obj)?.groupValues?.get(1)?.replace('-', '.') ?: return@forEach
            val hrvAvg = hrvRegex.find(obj)?.groupValues?.get(1)?.toDoubleOrNull() ?: 0.0
            val minHr = minHrRegex.find(obj)?.groupValues?.get(1)?.toDoubleOrNull() ?: 0.0
            items.add(NightlySample(date = dateValue, hrvAvg = hrvAvg, minHr = minHr))
        }
        return items
    }

    private fun parseActivities(text: String): List<SportActivity> {
        val startIndex = text.indexOf("activities=")
        if (startIndex == -1) return emptyList()
        val bracketStart = text.indexOf('[', startIndex)
        val bracketEnd = findMatchingBracket(text, bracketStart)
        if (bracketStart == -1 || bracketEnd == -1) return emptyList()
        val content = text.substring(bracketStart + 1, bracketEnd).trim()
        if (content.isBlank()) return emptyList()

        val items = mutableListOf<SportActivity>()
        val objectRegex = Regex("\\{[^}]*\\}")
        objectRegex.findAll(content).forEach { match ->
            val obj = match.value
            val hrSamples = parseIntArray(obj, "hrSamples") ?: intArrayOf()
            val startTime = parseStringValue(obj, "startTime") ?: ""
            val endTime = parseStringValue(obj, "endTime") ?: ""
            val sampleSeconds = parseNumberValue(obj, "sampleSeconds") ?: 1.0
            items.add(
                SportActivity(
                    hrSamples = hrSamples,
                    startTime = startTime,
                    endTime = endTime,
                    sampleSeconds = sampleSeconds
                )
            )
        }
        return items
    }

    private fun parseNumberValue(text: String, key: String): Double? {
        val startIndex = text.indexOf("$key=")
        if (startIndex == -1) return null
        val afterKey = text.substring(startIndex + key.length + 1)
        val endIndex = afterKey.indexOf(',').takeIf { it >= 0 } ?: afterKey.length
        return afterKey.substring(0, endIndex).trim().toDoubleOrNull()
    }

    private fun findMatchingBracket(text: String, startIndex: Int): Int {
        if (startIndex == -1 || text[startIndex] != '[') return -1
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

    private fun buildSummary(inputs: StrainInputs, result: StrainRecoveryResult): String {
        val sleepStages = StrainRecovery.resolveSleepStages(inputs.sleepRaw)
        return buildString {
            appendLine("Strain: ${"%.6f".format(Locale.US, result.strain)}")
            appendLine("Recovery: ${"%.2f".format(Locale.US, result.recoveryPct)}%")
            appendLine("Sleep Start: ${sleepStages.startTime}")
            appendLine("Sleep End: ${sleepStages.endTime}")
            appendLine("Deep Minutes: ${sleepStages.deepMinutes}")
            appendLine("Light Minutes: ${sleepStages.lightMinutes}")
            appendLine("REM Minutes: ${sleepStages.remMinutes}")
            appendLine("Awake Minutes: ${sleepStages.awakeMinutes}")
        }
    }

    private fun buildOutputJson(inputs: StrainInputs, result: StrainRecoveryResult): String {
        val sleepStages = StrainRecovery.resolveSleepStages(inputs.sleepRaw)
        return buildString {
            appendLine("{")
            appendLine("  \"inputs\": {")
            appendLine("    \"sleepRawSize\": ${inputs.sleepRaw.size},")
            appendLine("    \"lastNightHrvSize\": ${inputs.lastNightHrvArray.size},")
            appendLine("    \"lastNightHrSize\": ${inputs.lastNightHrArray.size},")
            appendLine("    \"dynamicHrSize\": ${inputs.dynamicHrArray.size},")
            appendLine("    \"staticHrSize\": ${inputs.staticHrArray.size},")
            appendLine("    \"birthday\": \"${inputs.birthday}\",")
            appendLine("    \"historyCount\": ${inputs.history.size},")
            appendLine("    \"activitiesCount\": ${inputs.activities.size},")
            appendLine("    \"dynamicHrSeconds\": ${inputs.dynamicHrSeconds},")
            appendLine("    \"staticHrSeconds\": ${inputs.staticHrSeconds}")
            appendLine("  },")
            appendLine("  \"sleepStages\": {")
            appendLine("    \"startTime\": \"${sleepStages.startTime}\",")
            appendLine("    \"endTime\": \"${sleepStages.endTime}\",")
            appendLine("    \"deepMinutes\": ${sleepStages.deepMinutes},")
            appendLine("    \"lightMinutes\": ${sleepStages.lightMinutes},")
            appendLine("    \"remMinutes\": ${sleepStages.remMinutes},")
            appendLine("    \"awakeMinutes\": ${sleepStages.awakeMinutes}")
            appendLine("  },")
            appendLine("  \"result\": {")
            appendLine("    \"strain\": ${result.strain},")
            appendLine("    \"recoveryPct\": ${result.recoveryPct}")
            appendLine("  }")
            appendLine("}")
        }
    }

    private fun logResult(inputs: StrainInputs, result: StrainRecoveryResult, output: String) {
        Log.d(TAG, "Inputs: ${inputs.toDisplayString()}")
        Log.d(TAG, "Result strain=${result.strain}, recoveryPct=${result.recoveryPct}")
        Log.d(TAG, "Output JSON: $output")
    }

    private data class StrainInputs(
        val sleepRaw: IntArray,
        val lastNightHrvArray: IntArray,
        val lastNightHrArray: IntArray,
        val dynamicHrArray: IntArray,
        val staticHrArray: IntArray,
        val birthday: String,
        val history: List<NightlySample>,
        val activities: List<SportActivity>,
        val dynamicHrSeconds: Double,
        val staticHrSeconds: Double
    ) {
        fun toDisplayString(): String {
            return buildString {
                appendLine("sleepRaw=${sleepRaw.size} samples")
                appendLine("lastNightHrvArray=${lastNightHrvArray.size} samples")
                appendLine("lastNightHrArray=${lastNightHrArray.size} samples")
                appendLine("dynamicHrArray=${dynamicHrArray.size} samples")
                appendLine("staticHrArray=${staticHrArray.size} samples")
                appendLine("birthday=$birthday")
                appendLine("historyCount=${history.size}")
                appendLine("activitiesCount=${activities.size}")
                appendLine("dynamicHrSeconds=$dynamicHrSeconds")
                appendLine("staticHrSeconds=$staticHrSeconds")
            }
        }
    }

    private companion object {
        private const val TAG = "StrainRecoveryDemo"
    }
}
