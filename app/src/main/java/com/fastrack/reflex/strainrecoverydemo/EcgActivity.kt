package com.fastrack.reflex.strainrecoverydemo

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.util.Log
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.Canvas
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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val EcgInk = Color(0xFF17231F)
private val EcgMuted = Color(0xFF73817B)
private val EcgCanvas = Color(0xFFF5F7F4)
private val EcgLeaf = Color(0xFF35765D)
private val EcgTrace = Color(0xFFD94F58)
private val EcgGrid = Color(0xFFF0DADA)
private const val ECG_LOGCAT_TAG = "ECG_DEMO_VALUES"

private data class ParsedEcg(
    val packetCount: Int,
    val samples: List<Float>
)

class EcgActivity : AppCompatActivity() {
    private var selectedUri by mutableStateOf<Uri?>(null)
    private var selectedFile by mutableStateOf<String?>(null)
    private var statusText by mutableStateOf("")
    private var pastedBytes by mutableStateOf("")
    private var previewText by mutableStateOf("")
    private var showPreview by mutableStateOf(false)
    private var ecgSamples by mutableStateOf(emptyList<Float>())
    private var packetCount by mutableIntStateOf(0)
    private val ecgParser = JSECGDataParser()

    private val pickEcgLog = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            selectedUri = uri
            selectedFile = uri.lastPathSegment ?: uri.toString()
            statusText = "ECG log selected. Preview it to copy the packet bytes."
        } else {
            statusText = "No file selected"
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = lightColorScheme(primary = EcgLeaf, background = EcgCanvas, surface = Color.White)) {
                EcgScreen(
                    selectedFile = selectedFile,
                    statusText = statusText,
                    pastedBytes = pastedBytes,
                    previewText = previewText,
                    showPreview = showPreview,
                    packetCount = packetCount,
                    ecgSamples = ecgSamples,
                    onBack = { finish() },
                    onPickFile = { pickEcgLog.launch(arrayOf("text/plain", "text/*")) },
                    onPreview = { previewSelectedFile() },
                    onBytesChange = { pastedBytes = it },
                    onParse = { parseEcgLog() },
                    onClosePreview = { showPreview = false }
                )
            }
        }
    }

    private fun previewSelectedFile() {
        val uri = selectedUri ?: return
        statusText = "Loading ECG log…"
        lifecycleScope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                        ?: error("Unable to open selected file")
                }
            }
            result.onSuccess {
                previewText = it
                showPreview = true
                statusText = "ECG log loaded. Parse it directly or paste the finalEcgData entry below."
            }.onFailure {
                statusText = "Could not open the selected ECG log"
            }
        }
    }

    private fun parseEcgLog() {
        val pastedText = pastedBytes
        val uri = selectedUri
        if (pastedText.isBlank() && uri == null) {
            statusText = "Choose an ECG log file or paste finalEcgData"
            return
        }

        statusText = "Parsing ECG packets…"
        lifecycleScope.launch {
            val result = runCatching {
                val logText = if (pastedText.isNotBlank()) {
                    pastedText
                } else {
                    withContext(Dispatchers.IO) {
                        contentResolver.openInputStream(uri!!)?.bufferedReader()?.use { it.readText() }
                            ?: error("Unable to open selected ECG log")
                    }
                }

                withContext(Dispatchers.Default) {
                    val packets = JStyleEcgLogParserLogic.parsePackets(logText)
                    ecgParser.initFilter()
                    val samples = ArrayList<Float>()
                    packets.forEachIndexed { packetIndex, packet ->
                        val (packetId, rawPoints, filteredPoints) = ecgParser.parse(packet)
                        val points = filteredPoints.ifEmpty { rawPoints }
                        samples.addAll(points.filter { it.isFinite() })
                        Log.d(
                            ECG_LOGCAT_TAG,
                            "packet=$packetIndex packetId=$packetId rawPoints=$rawPoints filteredPoints=$filteredPoints"
                        )
                    }
                    require(samples.isNotEmpty()) { "No ECG samples found in finalEcgData" }
                    ParsedEcg(packets.size, samples)
                }
            }

            result.onSuccess { parsed ->
                packetCount = parsed.packetCount
                ecgSamples = parsed.samples
                statusText = "Parsed ${parsed.packetCount} packets and plotted ${parsed.samples.size} ECG samples"
            }.onFailure { error ->
                packetCount = 0
                ecgSamples = emptyList()
                statusText = error.message ?: "Could not parse ECG data"
            }
        }
    }
}

@Composable
private fun EcgScreen(
    selectedFile: String?,
    statusText: String,
    pastedBytes: String,
    previewText: String,
    showPreview: Boolean,
    packetCount: Int,
    ecgSamples: List<Float>,
    onBack: () -> Unit,
    onPickFile: () -> Unit,
    onPreview: () -> Unit,
    onBytesChange: (String) -> Unit,
    onParse: () -> Unit,
    onClosePreview: () -> Unit
) {
    Column(
        Modifier.fillMaxSize().background(EcgCanvas).systemBarsPadding().verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp)
    ) {
        TextButton(onClick = onBack, contentPadding = PaddingValues(0.dp)) { Text("←  BACK", color = EcgLeaf, fontWeight = FontWeight.Bold) }
        Spacer(Modifier.height(8.dp))
        Text("ECG", color = EcgInk, fontSize = 32.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(6.dp))
        Text("Load an ECG log to convert finalEcgData packets into samples and plot the waveform.", color = EcgMuted, fontSize = 15.sp, lineHeight = 21.sp)
        Spacer(Modifier.height(22.dp))

        Surface(shape = RoundedCornerShape(22.dp), color = Color.White, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(18.dp)) {
                Text("1 · OPEN ECG LOG", color = EcgLeaf, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
                Spacer(Modifier.height(10.dp))
                Text(selectedFile ?: "No file selected", color = EcgInk, fontSize = 14.sp, maxLines = 2)
                Spacer(Modifier.height(14.dp))
                Button(onClick = onPickFile, modifier = Modifier.fillMaxWidth().height(52.dp), shape = RoundedCornerShape(14.dp)) {
                    Text(if (selectedFile == null) "Choose TXT file" else "Choose another file")
                }
            }
        }
        Spacer(Modifier.height(14.dp))

        Surface(shape = RoundedCornerShape(22.dp), color = Color.White, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(18.dp)) {
                Text("2 · PARSE ECG PACKETS", color = EcgLeaf, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
                Spacer(Modifier.height(8.dp))
                Text("The parser reads the decimal byte arrays under finalEcgData. Select a file to parse it directly, or paste the finalEcgData log entry.", color = EcgMuted, fontSize = 13.sp, lineHeight = 19.sp)
                Spacer(Modifier.height(14.dp))
                OutlinedButton(
                    onClick = onPreview,
                    enabled = selectedFile != null,
                    modifier = Modifier.fillMaxWidth().height(50.dp),
                    shape = RoundedCornerShape(14.dp)
                ) { Text("Preview ECG log") }
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = pastedBytes,
                    onValueChange = onBytesChange,
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 4,
                    maxLines = 8,
                    shape = RoundedCornerShape(14.dp),
                    label = { Text("Optional finalEcgData log entry") },
                    placeholder = { Text("finalEcgData= [7, 32, ...], [7, 33, ...]") }
                )
                Spacer(Modifier.height(12.dp))
                Button(
                    onClick = onParse,
                    enabled = pastedBytes.isNotBlank() || selectedFile != null,
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                    shape = RoundedCornerShape(14.dp)
                ) { Text("Parse and plot ECG") }
            }
        }
        if (ecgSamples.isNotEmpty()) {
            Spacer(Modifier.height(14.dp))
            Surface(shape = RoundedCornerShape(22.dp), color = Color.White, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(18.dp)) {
                    Text("ECG WAVEFORM", color = EcgLeaf, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
                    Spacer(Modifier.height(8.dp))
                    Text("$packetCount packets · ${ecgSamples.size} samples", color = EcgMuted, fontSize = 13.sp)
                    Spacer(Modifier.height(14.dp))
                    EcgWaveform(ecgSamples)
                }
            }
        }
        if (statusText.isNotEmpty()) {
            Spacer(Modifier.height(14.dp))
            Text(statusText, color = EcgLeaf, fontSize = 14.sp)
        }
        Spacer(Modifier.height(24.dp))
    }

    if (showPreview) {
        AlertDialog(
            onDismissRequest = onClosePreview,
            title = { Text("ECG log preview") },
            text = {
                Surface(color = Color(0xFFF3F5F2), shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth().heightIn(max = 440.dp)) {
                    SelectionContainer {
                        Text(
                            previewText.ifBlank { "The selected file is empty." },
                            modifier = Modifier.verticalScroll(rememberScrollState()).padding(12.dp),
                            color = EcgInk,
                            fontSize = 12.sp,
                            lineHeight = 17.sp
                        )
                    }
                }
            },
            confirmButton = { TextButton(onClick = onClosePreview) { Text("Done") } }
        )
    }
}

@Composable
private fun EcgWaveform(samples: List<Float>) {
    val minValue = samples.minOrNull() ?: 0f
    val maxValue = samples.maxOrNull() ?: 1f
    val range = (maxValue - minValue).takeIf { it > 0f } ?: 1f

    Canvas(Modifier.fillMaxWidth().height(220.dp).background(Color(0xFFFFFCFC), RoundedCornerShape(10.dp))) {
        val smallGrid = 10.dp.toPx()
        var gridX = 0f
        while (gridX <= size.width) {
            drawLine(EcgGrid, Offset(gridX, 0f), Offset(gridX, size.height), strokeWidth = 0.6.dp.toPx())
            gridX += smallGrid
        }
        var gridY = 0f
        while (gridY <= size.height) {
            drawLine(EcgGrid, Offset(0f, gridY), Offset(size.width, gridY), strokeWidth = 0.6.dp.toPx())
            gridY += smallGrid
        }

        if (samples.size > 1) {
            val path = Path()
            samples.forEachIndexed { index, sample ->
                val x = size.width * index / (samples.size - 1).toFloat()
                val normalized = (sample - minValue) / range
                val y = size.height - normalized * size.height
                if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            drawPath(path, color = EcgTrace, style = Stroke(width = 1.2.dp.toPx()))
        }
    }
}
