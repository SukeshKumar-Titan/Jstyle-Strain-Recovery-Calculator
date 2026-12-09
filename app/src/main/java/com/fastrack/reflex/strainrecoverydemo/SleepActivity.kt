package com.fastrack.reflex.strainrecoverydemo

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import java.io.File
import java.util.Date
import java.util.Locale
import java.util.TreeMap
import java.text.SimpleDateFormat
import androidx.lifecycle.lifecycleScope
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class SleepActivity : AppCompatActivity() {
    private var selectedFile by mutableStateOf<String?>(null)
    private var statusText by mutableStateOf("")
    private var sleepSessions by mutableStateOf(emptyList<JStyleSleep>())

    private val pickSleepLog = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            runCatching { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            selectedFile = uri.lastPathSegment ?: uri.toString()
            statusText = "Reading sleep log…"
            sleepSessions = emptyList()
            lifecycleScope.launch {
                val result = withContext(Dispatchers.IO) {
                    val logFile = File.createTempFile("sleep-log-", ".txt", cacheDir)
                    try {
                        val input = contentResolver.openInputStream(uri) ?: error("Unable to open selected file")
                        input.use { source -> logFile.outputStream().use { target -> source.copyTo(target) } }
                        JStyleSleepLogParserLogic.parseSleepLogFile(logFile).filterIsInstance<JStyleSleep>()
                    } finally {
                        logFile.delete()
                    }
                }
                if (result.isEmpty()) {
                    statusText = "No valid sleep packets found in this log"
                } else {
                    statusText = "Parsed ${result.size} sleep session${if (result.size == 1) "" else "s"}"
                    sleepSessions = result
                }
            }
        } else {
            statusText = "No file selected"
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            SleepScreen(
                selectedFile = selectedFile,
                statusText = statusText,
                sleepSessions = sleepSessions,
                onBack = { finish() },
                onPickFile = { pickSleepLog.launch(arrayOf("text/plain", "text/*")) },
                onNext = { statusText = if (selectedFile == null) "Please select a sleep log TXT file" else "Ready for the next step" }
            )
        }
    }
}

@Composable
fun SleepScreen(
    selectedFile: String?,
    statusText: String,
    sleepSessions: List<JStyleSleep>,
    onBack: () -> Unit,
    onPickFile: () -> Unit,
    onNext: () -> Unit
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
            Text("SLEEP", color = leaf, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
            Spacer(Modifier.height(12.dp))
            Text("Let’s start\nwith your night.", color = ink, fontSize = 32.sp, lineHeight = 38.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(10.dp))
            Text("Upload your sleep log to continue.", color = muted, fontSize = 15.sp)
            Spacer(Modifier.height(28.dp))
            Surface(shape = RoundedCornerShape(24.dp), color = Color.White, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(20.dp)) {
                    Text("SLEEP LOG", color = muted, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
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
                }
            }
            if (statusText.isNotEmpty()) {
                Spacer(Modifier.height(14.dp))
                Text(statusText, color = leaf, fontSize = 14.sp)
            }
            if (sleepSessions.isNotEmpty()) {
                Spacer(Modifier.height(16.dp))
                sleepSessions.forEachIndexed { index, session ->
                    Surface(shape = RoundedCornerShape(20.dp), color = Color.White, modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(18.dp)) {
                            Text("SLEEP ${index + 1}", color = leaf, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
                            Spacer(Modifier.height(8.dp))
                            Text(formatSleepSession(session), color = ink, fontSize = 14.sp, lineHeight = 21.sp)
                            Spacer(Modifier.height(14.dp))
                            SleepStageChart(session)
                            Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                StageLegend("Deep", Color(0xFF344E9A))
                                StageLegend("Light", Color(0xFF59A5C5))
                                StageLegend("REM", Color(0xFF9673C8))
                                StageLegend("Awake", Color(0xFFE5A255))
                            }
                            Spacer(Modifier.height(18.dp))
                            Text("STAGE TIMES", color = muted, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
                            Spacer(Modifier.height(8.dp))
                            SleepStageTimes(session)
                        }
                    }
                    if (index != sleepSessions.lastIndex) Spacer(Modifier.height(12.dp))
                }
            }
            Spacer(Modifier.height(24.dp))
            Button(onClick = onNext, enabled = selectedFile != null, modifier = Modifier.fillMaxWidth().height(56.dp), shape = RoundedCornerShape(16.dp)) {
                Text("Next", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

private fun formatSleepSession(sleep: JStyleSleep): String {
    val clock = SimpleDateFormat("HH:mm", Locale.getDefault())
    return buildString {
        appendLine("Sleep: ${clock.format(Date(sleep.sleepStartingTime))} – ${clock.format(Date(sleep.sleepEndingTime))}")
        appendLine("Duration: ${sleep.totalMin} min")
        appendLine("Deep: ${sleep.deepMinutes} min")
        appendLine("Light: ${sleep.lightMinutes} min")
        appendLine("REM: ${sleep.remMinutes} min")
        append("Awake: ${sleep.awakeCount} min")
    }
}

@Composable
private fun SleepStageTimes(sleep: JStyleSleep) {
    val clock = SimpleDateFormat("HH:mm", Locale.getDefault())
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        sleep.details.forEach { (startMillis, segment) ->
            val endMillis = startMillis + segment.duration * 60_000L
            val stageName = when (segment.sleepMode) {
                CoreSleepMode.DEEP_SLEEP -> "Deep"
                CoreSleepMode.SHALLOW_SLEEP, CoreSleepMode.VERY_SHALLOW_SLEEP -> "Light"
                CoreSleepMode.REM_SLEEP -> "REM"
                CoreSleepMode.NAP_SLEEP -> "Nap"
                CoreSleepMode.TIME_TO_FALL_SLEEP -> "Falling asleep"
                else -> "Awake"
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(stageName, color = Color(0xFF17231F), fontSize = 13.sp, modifier = Modifier.weight(1f))
                Text(
                    "${clock.format(Date(startMillis))} – ${clock.format(Date(endMillis))}",
                    color = Color(0xFF73817B),
                    fontSize = 13.sp
                )
            }
        }
    }
}

@Composable
private fun SleepStageChart(sleep: JStyleSleep) {
    val segments = sleep.details.values.toList()
    val totalDuration = segments.sumOf { it.duration }.coerceAtLeast(1)
    Canvas(Modifier.fillMaxWidth().height(112.dp)) {
        if (segments.isEmpty()) return@Canvas
        val rowHeight = size.height / 4f
        drawRoundRect(Color(0xFFF3F5F2), cornerRadius = androidx.compose.ui.geometry.CornerRadius(10.dp.toPx()))
        var x = 0f
        segments.forEach { segment ->
            val (row, color) = when (segment.sleepMode) {
                CoreSleepMode.DEEP_SLEEP -> 3 to Color(0xFF344E9A)
                CoreSleepMode.SHALLOW_SLEEP, CoreSleepMode.VERY_SHALLOW_SLEEP -> 2 to Color(0xFF59A5C5)
                CoreSleepMode.REM_SLEEP -> 1 to Color(0xFF9673C8)
                else -> 0 to Color(0xFFE5A255)
            }
            val width = size.width * segment.duration / totalDuration
            drawRect(
                color = color,
                topLeft = androidx.compose.ui.geometry.Offset(x, row * rowHeight),
                size = androidx.compose.ui.geometry.Size(width + 1f, rowHeight)
            )
            x += width
        }
    }
}

@Composable
private fun StageLegend(label: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Canvas(Modifier.size(8.dp)) { drawCircle(color) }
        Spacer(Modifier.width(4.dp))
        Text(label, color = Color(0xFF73817B), fontSize = 10.sp)
    }
}

@Preview(showBackground = true, backgroundColor = 0xFFF5F7F4)
@Composable
private fun SleepScreenPreview() {
    val end = System.currentTimeMillis()
    val details = TreeMap<Long, JStyleSleepItem>().apply {
        put(end - 420 * 60_000L, JStyleSleepItem(100, CoreSleepMode.DEEP_SLEEP))
        put(end - 320 * 60_000L, JStyleSleepItem(210, CoreSleepMode.SHALLOW_SLEEP))
        put(end - 110 * 60_000L, JStyleSleepItem(75, CoreSleepMode.REM_SLEEP))
        put(end - 35 * 60_000L, JStyleSleepItem(35, CoreSleepMode.AWAKE_SLEEP))
    }
    SleepScreen(
        selectedFile = "sleep_log.txt", statusText = "Parsed 12 sleep packets",
        sleepSessions = listOf(
            JStyleSleep(
                Date(end), 7, 0, end - 420 * 60_000L, end, 420, 1, 0,
                210, 100, 35, 210, 100, 75, details
            )
        ),
        onBack = {}, onPickFile = {}, onNext = {}
    )
}
