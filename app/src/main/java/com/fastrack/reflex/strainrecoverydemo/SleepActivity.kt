package com.fastrack.reflex.strainrecoverydemo

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import java.text.SimpleDateFormat
import java.io.File
import java.util.Date
import java.util.Calendar
import java.util.Locale
import java.util.TreeMap
import androidx.lifecycle.lifecycleScope
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class SleepActivity : AppCompatActivity() {
    private var selectedUri by mutableStateOf<Uri?>(null)
    private var selectedFile by mutableStateOf<String?>(null)
    private var statusText by mutableStateOf("")
    private var sleepSessions by mutableStateOf(emptyList<JStyleSleep>())
    private var pastedBytes by mutableStateOf("")
    private var previewText by mutableStateOf("")
    private var showLogPreview by mutableStateOf(false)

    private val pickSleepLog = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            runCatching { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            selectedUri = uri
            selectedFile = uri.lastPathSegment ?: uri.toString()
            statusText = "File selected. Choose how you want to use it."
            sleepSessions = emptyList()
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
                pastedBytes = pastedBytes,
                previewText = previewText,
                showLogPreview = showLogPreview,
                onBack = { finish() },
                onPickFile = { pickSleepLog.launch(arrayOf("text/plain", "text/*")) },
                onUseUploadedFile = { parseUploadedFile() },
                onPreviewFile = { previewUploadedFile() },
                onPastedBytesChange = { pastedBytes = it },
                onParsePastedBytes = { parsePastedBytes() },
                onClosePreview = { showLogPreview = false },
                onNext = {
                    statusText = if (selectedFile == null && pastedBytes.isBlank()) {
                        "Choose a sleep log file or paste packet bytes"
                    } else {
                        "Ready for the next step"
                    }
                }
            )
        }
    }

    private fun parseUploadedFile() {
        val uri = selectedUri ?: return
        parseSleepLog {
            val logFile = File.createTempFile("sleep-log-", ".txt", cacheDir)
            try {
                val input = contentResolver.openInputStream(uri) ?: error("Unable to open selected file")
                input.use { source -> logFile.outputStream().use { target -> source.copyTo(target) } }
                JStyleSleepLogParserLogic.parseSleepLogFile(logFile)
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
        parseSleepLog {
            JStyleSleepLogParserLogic.parseSleepPacketsFromText(pastedBytes)
        }
    }

    private fun parseSleepLog(parse: () -> ArrayList<CoreSleep>) {
        statusText = "Parsing sleep log…"
        sleepSessions = emptyList()
        lifecycleScope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    mergeSleepSessionsByDay(parse().filterIsInstance<JStyleSleep>())
                }
            }
            result.onSuccess { sessions ->
                if (sessions.isEmpty()) {
                    statusText = "No valid sleep packets found in this input"
                } else {
                    statusText = "Parsed ${sessions.size} sleep session${if (sessions.size == 1) "" else "s"}"
                    sleepSessions = sessions
                }
            }.onFailure {
                statusText = "Could not parse sleep data"
            }
        }
    }
}

private fun mergeSleepSessionsByDay(sessions: List<JStyleSleep>): List<JStyleSleep> {
    return sessions
        .groupBy { it.date.atStartOfDay().time }
        .toSortedMap()
        .map { (dateMillis, dailySessions) ->
            val details = TreeMap<Long, JStyleSleepItem>()
            dailySessions.forEach { details.putAll(it.details) }

            var deepMinutes = 0
            var lightMinutes = 0
            var remMinutes = 0
            var awakeMinutes = 0
            details.values.forEach { segment ->
                when (segment.sleepMode) {
                    CoreSleepMode.DEEP_SLEEP -> deepMinutes += segment.duration
                    CoreSleepMode.SHALLOW_SLEEP, CoreSleepMode.VERY_SHALLOW_SLEEP -> lightMinutes += segment.duration
                    CoreSleepMode.AWAKE_SLEEP -> awakeMinutes += segment.duration
                    CoreSleepMode.REM_SLEEP -> remMinutes += segment.duration
                    else -> Unit
                }
            }

            val startTime = dailySessions.minOf { it.sleepStartingTime }
            val endTime = dailySessions.maxOf { it.sleepEndingTime }
            val endCalendar = Calendar.getInstance().apply { timeInMillis = endTime }
            JStyleSleep(
                date = Date(dateMillis),
                endHour = endCalendar.get(Calendar.HOUR_OF_DAY),
                endMinute = endCalendar.get(Calendar.MINUTE),
                sleepStartingTime = startTime,
                sleepEndingTime = endTime,
                totalMin = deepMinutes + lightMinutes + remMinutes,
                sleepSlotSize = 1,
                packets = dailySessions.sumOf { it.packets },
                lightCount = lightMinutes,
                deepCount = deepMinutes,
                awakeCount = awakeMinutes,
                lightMinutes = lightMinutes.toLong(),
                deepMinutes = deepMinutes.toLong(),
                remMinutes = remMinutes.toLong(),
                details = details
            )
        }
}

@Composable
fun SleepScreen(
    selectedFile: String?,
    statusText: String,
    sleepSessions: List<JStyleSleep>,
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
                        placeholder = { Text("[53, 00, ...], [53, FF]") }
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
            Button(onClick = onNext, enabled = selectedFile != null || pastedBytes.isNotBlank(), modifier = Modifier.fillMaxWidth().height(56.dp), shape = RoundedCornerShape(16.dp)) {
                Text("Next", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        if (showLogPreview) {
            AlertDialog(
                onDismissRequest = onClosePreview,
                title = { Text("Sleep log preview") },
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

private fun formatSleepSession(sleep: JStyleSleep): String {
    val clock = SimpleDateFormat("HH:mm", Locale.getDefault())
    return buildString {
        appendLine("Sleep: ${clock.format(Date(sleep.sleepStartingTime))} – ${clock.format(Date(sleep.sleepEndingTime))}")
        appendLine("Duration: ${formatMinutes(sleep.totalMin.toLong())}")
        appendLine("Deep: ${formatMinutes(sleep.deepMinutes)}")
        appendLine("Light: ${formatMinutes(sleep.lightMinutes)}")
        appendLine("REM: ${formatMinutes(sleep.remMinutes)}")
        append("Awake: ${formatMinutes(sleep.awakeCount.toLong())}")
    }
}

private fun formatMinutes(minutes: Long): String {
    val hours = minutes / 60
    val remainingMinutes = minutes % 60
    return if (hours > 0) "${hours}h ${remainingMinutes}m" else "${minutes}m"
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
                    "${clock.format(Date(startMillis))} – ${clock.format(Date(endMillis))} · ${formatMinutes(segment.duration.toLong())}",
                    color = Color(0xFF73817B),
                    fontSize = 13.sp
                )
            }
        }
    }
}

@Composable
private fun SleepStageChart(sleep: JStyleSleep) {
    val slots = sleep.details.map { (start, item) -> SleepStageSlot(start, item) }
    if (slots.isEmpty()) return
    val totalDuration = slots.sumOf { it.item.duration }.coerceAtLeast(1)
    var selectedIndex by remember(sleep) { mutableStateOf<Int?>(null) }
    val selectedSlot = selectedIndex?.let(slots::getOrNull)
    val selectedCenterFraction = selectedIndex?.let { selected ->
        val elapsedBefore = slots.take(selected).sumOf { it.item.duration }
        (elapsedBefore + slots[selected].item.duration / 2f) / totalDuration
    } ?: 0f
    val spindleFraction by animateFloatAsState(
        targetValue = selectedCenterFraction,
        label = "sleep stage spindle"
    )

    Column {
        Canvas(
            Modifier.fillMaxWidth().height(112.dp)
                .pointerInput(slots) {
                detectTapGestures { tap ->
                    selectedIndex = findSlotIndex(slots, tap.x, size.width.toFloat(), totalDuration)
                }
            }
                .pointerInput(slots) {
                    detectDragGestures(
                        onDragStart = { position ->
                            selectedIndex = findSlotIndex(slots, position.x, size.width.toFloat(), totalDuration)
                        },
                        onDrag = { change, _ ->
                            change.consume()
                            selectedIndex = findSlotIndex(slots, change.position.x, size.width.toFloat(), totalDuration)
                        }
                    )
                }
        ) {
            val rowHeight = size.height / 4f
            drawRoundRect(Color(0xFFF3F5F2), cornerRadius = androidx.compose.ui.geometry.CornerRadius(10.dp.toPx()))
            var x = 0f
            slots.forEachIndexed { index, slot ->
                val (row, color) = stageAppearance(slot.item.sleepMode)
                val width = size.width * slot.item.duration / totalDuration
                drawRect(
                    color = color,
                    topLeft = androidx.compose.ui.geometry.Offset(x, row * rowHeight),
                    size = androidx.compose.ui.geometry.Size(width + 1f, rowHeight)
                )
                if (index == selectedIndex) {
                    val markerX = size.width * spindleFraction
                    drawLine(
                        color = Color(0xFF17231F),
                        start = androidx.compose.ui.geometry.Offset(markerX, 0f),
                        end = androidx.compose.ui.geometry.Offset(markerX, size.height),
                        strokeWidth = 2.dp.toPx()
                    )
                    drawCircle(Color.White, radius = 5.dp.toPx(), center = androidx.compose.ui.geometry.Offset(markerX, 5.dp.toPx()))
                    drawCircle(Color(0xFF17231F), radius = 3.dp.toPx(), center = androidx.compose.ui.geometry.Offset(markerX, 5.dp.toPx()))
                }
                x += width
            }
        }
        selectedSlot?.let { slot ->
            Spacer(Modifier.height(8.dp))
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val bubbleWidth = minOf(maxWidth, 240.dp)
                val bubbleLeft = (maxWidth * spindleFraction - bubbleWidth / 2)
                    .coerceIn(0.dp, maxWidth - bubbleWidth)
                StageSlotBubble(slot, Modifier.offset(x = bubbleLeft).width(bubbleWidth))
            }
        }
    }
}

private data class SleepStageSlot(val startTimeMillis: Long, val item: JStyleSleepItem) {
    val endTimeMillis: Long get() = startTimeMillis + item.duration * 60_000L
}

private fun findSlotIndex(slots: List<SleepStageSlot>, x: Float, width: Float, totalDuration: Int): Int {
    val targetMinute = (x / width).coerceIn(0f, 1f) * totalDuration
    var accumulated = 0
    return slots.indexOfFirst { slot ->
        accumulated += slot.item.duration
        targetMinute < accumulated
    }.takeIf { it >= 0 } ?: slots.lastIndex
}

@Composable
private fun StageSlotBubble(slot: SleepStageSlot, modifier: Modifier = Modifier) {
    val clock = SimpleDateFormat("HH:mm", Locale.getDefault())
    val stage = stageName(slot.item.sleepMode)
    val tint = stageAppearance(slot.item.sleepMode).second
    Surface(
        color = Color(0xFFF3F6F4),
        contentColor = Color(0xFF17231F),
        shape = RoundedCornerShape(16.dp),
        modifier = modifier
    ) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Canvas(Modifier.size(10.dp)) { drawCircle(tint) }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text("$stage stage", color = tint, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                Text(
                    "${clock.format(Date(slot.startTimeMillis))} – ${clock.format(Date(slot.endTimeMillis))}",
                    color = Color(0xFF73817B),
                    fontSize = 12.sp
                )
            }
            Text(formatMinutes(slot.item.duration.toLong()), color = Color(0xFF17231F), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

private fun stageAppearance(mode: CoreSleepMode): Pair<Int, Color> = when (mode) {
    CoreSleepMode.DEEP_SLEEP -> 3 to Color(0xFF344E9A)
    CoreSleepMode.SHALLOW_SLEEP, CoreSleepMode.VERY_SHALLOW_SLEEP -> 2 to Color(0xFF59A5C5)
    CoreSleepMode.REM_SLEEP -> 1 to Color(0xFF9673C8)
    else -> 0 to Color(0xFFE5A255)
}

private fun stageName(mode: CoreSleepMode): String = when (mode) {
    CoreSleepMode.DEEP_SLEEP -> "Deep"
    CoreSleepMode.SHALLOW_SLEEP, CoreSleepMode.VERY_SHALLOW_SLEEP -> "Light"
    CoreSleepMode.REM_SLEEP -> "REM"
    CoreSleepMode.NAP_SLEEP -> "Nap"
    CoreSleepMode.TIME_TO_FALL_SLEEP -> "Falling asleep"
    else -> "Awake"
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
        pastedBytes = "",
        previewText = "",
        showLogPreview = false,
        sleepSessions = listOf(
            JStyleSleep(
                Date(end), 7, 0, end - 420 * 60_000L, end, 420, 1, 0,
                210, 100, 35, 210, 100, 75, details
            )
        ),
        onBack = {}, onPickFile = {}, onUseUploadedFile = {}, onPreviewFile = {},
        onPastedBytesChange = {}, onParsePastedBytes = {}, onClosePreview = {}, onNext = {}
    )
}
