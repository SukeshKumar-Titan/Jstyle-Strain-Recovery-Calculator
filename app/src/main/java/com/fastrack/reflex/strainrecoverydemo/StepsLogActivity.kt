package com.fastrack.reflex.strainrecoverydemo

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class StepsLogActivity : AppCompatActivity() {
    private var selectedUri by mutableStateOf<Uri?>(null)
    private var selectedFile by mutableStateOf<String?>(null)
    private var statusText by mutableStateOf("")
    private var stepsResult by mutableStateOf<JStyleStepsLogParseResult?>(null)
    private var pastedBytes by mutableStateOf("")
    private var previewText by mutableStateOf("")
    private var showLogPreview by mutableStateOf(false)

    private val pickStepsLog = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            runCatching { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            selectedUri = uri
            selectedFile = uri.lastPathSegment ?: uri.toString()
            statusText = "File selected. Choose how you want to use it."
            stepsResult = null
        } else {
            statusText = "No file selected"
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            StepsLogScreen(
                selectedFile = selectedFile,
                statusText = statusText,
                result = stepsResult,
                pastedBytes = pastedBytes,
                previewText = previewText,
                showLogPreview = showLogPreview,
                onBack = { finish() },
                onPickFile = { pickStepsLog.launch(arrayOf("text/plain", "text/*")) },
                onUseUploadedFile = { parseUploadedFile() },
                onPreviewFile = { previewUploadedFile() },
                onPastedBytesChange = { pastedBytes = it },
                onParsePastedBytes = { parsePastedBytes() },
                onClosePreview = { showLogPreview = false },
                onNext = {
                    statusText = if (selectedFile == null && pastedBytes.isBlank()) {
                        "Choose a steps log file or paste packet bytes"
                    } else {
                        "Ready for the next step"
                    }
                }
            )
        }
    }

    private fun parseUploadedFile() {
        val uri = selectedUri ?: return
        parseStepsLog {
            val logFile = File.createTempFile("steps-log-", ".txt", cacheDir)
            try {
                val input = contentResolver.openInputStream(uri) ?: error("Unable to open selected file")
                input.use { source -> logFile.outputStream().use { target -> source.copyTo(target) } }
                JStyleStepLogParser.parseStepsLogFile(logFile)
            } finally {
                logFile.delete()
            }
        }
    }

    private fun previewUploadedFile() {
        val uri = selectedUri ?: return
        statusText = "Loading log preview…"
        lifecycleScope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                        ?: error("Unable to open selected file")
                }
            }
            result.onSuccess {
                previewText = it
                showLogPreview = true
                statusText = "Select and copy packet bytes, then paste them below."
            }.onFailure {
                statusText = "Could not preview the selected log file"
            }
        }
    }

    private fun parsePastedBytes() {
        if (pastedBytes.isBlank()) {
            statusText = "Paste packet bytes first"
            return
        }
        parseStepsLog {
            JStyleStepLogParser.parseStepsLogText(pastedBytes)
        }
    }

    private fun parseStepsLog(parse: () -> JStyleStepsLogParseResult) {
        statusText = "Parsing steps log…"
        stepsResult = null
        lifecycleScope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    parse()
                }
            }
            result.onSuccess { parsed ->
                if (parsed.records.isEmpty()) {
                    statusText = "No valid steps records found in this input"
                } else {
                    statusText = "Parsed ${parsed.records.size} steps record${if (parsed.records.size == 1) "" else "s"}"
                    stepsResult = parsed
                }
            }.onFailure {
                statusText = "Could not parse steps data"
            }
        }
    }
}

@Composable
fun StepsLogScreen(
    selectedFile: String?,
    statusText: String,
    result: JStyleStepsLogParseResult?,
    pastedBytes: String,
    previewText: String,
    showLogPreview: Boolean,
    onBack: () -> Unit,
    onPickFile: () -> Unit,
    onUseUploadedFile: () -> Unit,
    onPreviewFile: () -> Unit,
    onPastedBytesChange: (String) -> Unit,
    onParsePastedBytes: () -> Unit,
    onClosePreview: () -> Unit,
    onNext: () -> Unit,
) {
    val ink = Color(0xFF17231F)
    val muted = Color(0xFF73817B)
    val leaf = Color(0xFF35765D)
    MaterialTheme(colorScheme = lightColorScheme(primary = leaf, background = Color(0xFFF5F7F4))) {
        Column(
            Modifier.fillMaxSize().background(Color(0xFFF5F7F4)).systemBarsPadding()
                .verticalScroll(rememberScrollState()).padding(24.dp)
        ) {
            TextButton(onClick = onBack, contentPadding = PaddingValues(0.dp)) {
                Text("‹  START OVER", color = leaf, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
            }
            Spacer(Modifier.height(28.dp))
            Text("STEPS", color = leaf, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
            Spacer(Modifier.height(12.dp))
            Text("Let’s review\nyour movement.", color = ink, fontSize = 32.sp, lineHeight = 38.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(10.dp))
            Text("Choose a log file or paste packet bytes.", color = muted, fontSize = 15.sp)
            Spacer(Modifier.height(28.dp))
            Surface(shape = RoundedCornerShape(24.dp), color = Color.White, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(20.dp)) {
                    Text("1 · USE A LOG FILE", color = muted, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
                    Spacer(Modifier.height(14.dp))
                    Surface(color = Color(0xFFF5F7F4), shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("TXT", color = leaf, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.height(8.dp))
                            Text(selectedFile ?: "No file selected", color = ink, fontSize = 14.sp, maxLines = 2)
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                    Button(onClick = onPickFile, modifier = Modifier.fillMaxWidth().height(52.dp), shape = RoundedCornerShape(14.dp)) {
                        Text(if (selectedFile == null) "Choose TXT file" else "Choose another file")
                    }
                    Spacer(Modifier.height(10.dp))
                    Button(
                        onClick = onUseUploadedFile,
                        enabled = selectedFile != null,
                        modifier = Modifier.fillMaxWidth().height(52.dp),
                        shape = RoundedCornerShape(14.dp)
                    ) { Text("Use uploaded file") }
                }
            }
            Spacer(Modifier.height(14.dp))
            Surface(shape = RoundedCornerShape(24.dp), color = Color.White, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(20.dp)) {
                    Text("2 · PREVIEW AND PASTE BYTES", color = muted, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
                    Spacer(Modifier.height(8.dp))
                    Text("Preview the selected log, copy its packet arrays, and paste them below.", color = muted, fontSize = 13.sp)
                    Spacer(Modifier.height(14.dp))
                    OutlinedButton(
                        onClick = onPreviewFile,
                        enabled = selectedFile != null,
                        modifier = Modifier.fillMaxWidth().height(50.dp),
                        shape = RoundedCornerShape(14.dp)
                    ) { Text("Preview log file") }
                    Spacer(Modifier.height(14.dp))
                    OutlinedTextField(
                        value = pastedBytes,
                        onValueChange = onPastedBytesChange,
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 4,
                        maxLines = 8,
                        shape = RoundedCornerShape(14.dp),
                        label = { Text("Paste packet bytes") },
                        placeholder = { Text("[82, 0, ...]") }
                    )
                    Spacer(Modifier.height(12.dp))
                    Button(
                        onClick = onParsePastedBytes,
                        enabled = pastedBytes.isNotBlank(),
                        modifier = Modifier.fillMaxWidth().height(52.dp),
                        shape = RoundedCornerShape(14.dp)
                    ) { Text("Use pasted bytes") }
                }
            }
            if (statusText.isNotEmpty()) {
                Spacer(Modifier.height(14.dp))
                Text(statusText, color = leaf, fontSize = 14.sp)
            }
            result?.let { parsed ->
                if (parsed.dailySummaries.isNotEmpty()) {
                    Spacer(Modifier.height(16.dp))
                    Surface(shape = RoundedCornerShape(20.dp), color = Color.White, modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(18.dp)) {
                            Text("DAILY STEPS", color = leaf, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
                            Spacer(Modifier.height(8.dp))
                            StepsDailyBarChart(parsed.dailySummaries)
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    parsed.dailySummaries.forEachIndexed { index, summary ->
                        Surface(shape = RoundedCornerShape(20.dp), color = Color.White, modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(18.dp)) {
                                Text("DAY ${index + 1}", color = leaf, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
                                Spacer(Modifier.height(8.dp))
                                Text(formatStepsSummary(summary), color = ink, fontSize = 14.sp, lineHeight = 21.sp)
                                if (summary.stepsDetails.isNotEmpty()) {
                                    Spacer(Modifier.height(12.dp))
                                    Text("SLOTS", color = muted, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
                                    Spacer(Modifier.height(8.dp))
                                    StepsSlotBarChart(summary)
                                }
                            }
                        }
                        if (index != parsed.dailySummaries.lastIndex) Spacer(Modifier.height(12.dp))
                    }
                }

                if (parsed.records.isNotEmpty()) {
                    Spacer(Modifier.height(16.dp))
                    Surface(shape = RoundedCornerShape(20.dp), color = Color.White, modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(18.dp)) {
                            Text("RECORDS", color = leaf, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
                            Spacer(Modifier.height(8.dp))
                            SelectionContainer {
                                Text(
                                    buildRecordsPreview(parsed.records),
                                    color = ink,
                                    fontSize = 12.sp,
                                    fontFamily = FontFamily.Monospace,
                                    lineHeight = 18.sp,
                                )
                            }
                        }
                    }
                }

                if (parsed.errors.isNotEmpty()) {
                    Spacer(Modifier.height(16.dp))
                    Surface(shape = RoundedCornerShape(20.dp), color = Color.White, modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(18.dp)) {
                            Text("WARNINGS", color = leaf, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
                            Spacer(Modifier.height(8.dp))
                            SelectionContainer {
                                Text(parsed.errors.joinToString(separator = "\n"), color = Color(0xFF8C4B2D), fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
            Button(onClick = onNext, enabled = selectedFile != null || pastedBytes.isNotBlank(), modifier = Modifier.fillMaxWidth().height(56.dp), shape = RoundedCornerShape(16.dp)) {
                Text("Next", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        if (showLogPreview) {
            AlertDialog(
                onDismissRequest = onClosePreview,
                title = { Text("Steps log preview") },
                text = {
                    Column(Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState())) {
                        SelectionContainer {
                            Text(previewText, fontFamily = FontFamily.Monospace, fontSize = 11.sp, lineHeight = 15.sp)
                        }
                    }
                },
                confirmButton = { TextButton(onClick = onClosePreview) { Text("Done") } }
            )
        }
    }
}

@Composable
private fun StepsDailyBarChart(dailySummaries: List<RJSSteps>) {
    val maxSteps = dailySummaries.maxOfOrNull { it.totalSteps }?.coerceAtLeast(1L) ?: 1L
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        dailySummaries.forEach { summary ->
            val label = SimpleDateFormat("dd MMM", Locale.getDefault()).format(Date(summary.date.time))
            StepsBarRow(label = label, value = summary.totalSteps.toFloat(), maxValue = maxSteps.toFloat())
        }
    }
}

@Composable
private fun StepsSlotBarChart(summary: RJSSteps) {
    val slots = summary.stepsDetails.toList().sortedBy { it.first }
    val maxSteps = slots.maxOfOrNull { it.second.steps }?.coerceAtLeast(1L) ?: 1L
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        slots.take(24).forEach { (timestamp, slot) ->
            val label = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(timestamp))
            StepsBarRow(label = label, value = slot.steps.toFloat(), maxValue = maxSteps.toFloat())
        }
        if (slots.size > 24) {
            Text("…and ${slots.size - 24} more slots", color = Color(0xFF73817B), fontSize = 11.sp)
        }
    }
}

@Composable
private fun StepsBarRow(label: String, value: Float, maxValue: Float) {
    val barFraction = if (maxValue <= 0f) 0f else (value / maxValue).coerceIn(0f, 1f)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = Color(0xFF17231F), fontSize = 12.sp, modifier = Modifier.width(64.dp))
        Spacer(Modifier.width(8.dp))
        Box(
            modifier = Modifier
                .height(10.dp)
                .weight(1f)
                .background(Color(0xFFF3F5F2), RoundedCornerShape(6.dp))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(barFraction)
                    .background(Color(0xFF35765D), RoundedCornerShape(6.dp))
            )
        }
        Spacer(Modifier.width(8.dp))
        Text(value.toLong().toString(), color = Color(0xFF17231F), fontSize = 11.sp)
    }
}

private fun formatStepsSummary(summary: RJSSteps): String {
    val clock = SimpleDateFormat("dd MMM yyyy", Locale.getDefault())
    return buildString {
        appendLine("Date: ${clock.format(Date(summary.date.time))}")
        appendLine("Total Steps: ${summary.totalSteps}")
        appendLine("Calories: ${summary.totalCalories}")
        appendLine("Distance: ${summary.totalDistance}")
        append("Slots: ${summary.stepsDetails.size}")
    }
}

private fun buildRecordsPreview(records: List<JStyleStepsRecord>): String {
    val clock = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
    return records.take(60).joinToString(separator = "\n") { record ->
        val time = clock.format(Date(record.date.timeInMillis))
        val minuteSteps = record.minuteSteps.joinToString(prefix = "[", postfix = "]")
        "${time} · steps=${record.steps} cal=${"%.2f".format(record.calories)} dist=${record.distance} mins=$minuteSteps"
    } + if (records.size > 60) "\n… and ${records.size - 60} more" else ""
}

@Preview(showBackground = true, backgroundColor = 0xFFF5F7F4)
@Composable
private fun StepsLogScreenPreview() {
    StepsLogScreen(
        selectedFile = "steps_log.txt",
        statusText = "Parsed 42 steps records",
        result = null,
        pastedBytes = "",
        previewText = "",
        showLogPreview = false,
        onBack = {},
        onPickFile = {},
        onUseUploadedFile = {},
        onPreviewFile = {},
        onPastedBytesChange = {},
        onParsePastedBytes = {},
        onClosePreview = {},
        onNext = {},
    )
}
