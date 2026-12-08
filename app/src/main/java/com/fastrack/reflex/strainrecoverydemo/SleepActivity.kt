package com.fastrack.reflex.strainrecoverydemo

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.lifecycle.lifecycleScope
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.background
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
    private var parsedSummary by mutableStateOf("")

    private val pickSleepLog = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            runCatching { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            selectedFile = uri.lastPathSegment ?: uri.toString()
            statusText = "Reading sleep log…"
            parsedSummary = ""
            lifecycleScope.launch {
                val result = withContext(Dispatchers.IO) {
                    contentResolver.openInputStream(uri)?.use(JStyleSleepLogParser::parseSleepLogFile)
                }
                if (result == null || result.sessions.isEmpty()) {
                    statusText = "No valid sleep packets found in this log"
                } else {
                    statusText = "Parsed ${result.packetCount} sleep packets"
                    parsedSummary = result.sessions.joinToString("\n\n") { JStyleSleepLogParser.formatSession(it) }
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
                parsedSummary = parsedSummary,
                onBack = { finish() },
                onPickFile = { pickSleepLog.launch(arrayOf("text/plain", "text/*")) },
                onNext = { statusText = if (selectedFile == null) "Please select a sleep log TXT file" else "Ready for the next step" }
            )
        }
    }
}

@Composable
fun SleepScreen(selectedFile: String?, statusText: String, parsedSummary: String, onBack: () -> Unit, onPickFile: () -> Unit, onNext: () -> Unit) {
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
            if (parsedSummary.isNotEmpty()) {
                Spacer(Modifier.height(16.dp))
                Surface(shape = RoundedCornerShape(20.dp), color = Color.White, modifier = Modifier.fillMaxWidth()) {
                    Text(parsedSummary, color = ink, fontSize = 14.sp, lineHeight = 21.sp, modifier = Modifier.padding(18.dp))
                }
            }
            Spacer(Modifier.height(24.dp))
            Button(onClick = onNext, enabled = selectedFile != null, modifier = Modifier.fillMaxWidth().height(56.dp), shape = RoundedCornerShape(16.dp)) {
                Text("Next", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Preview(showBackground = true, backgroundColor = 0xFFF5F7F4)
@Composable
private fun SleepScreenPreview() {
    SleepScreen(
        selectedFile = "sleep_log.txt", statusText = "Parsed 12 sleep packets",
        parsedSummary = "Sleep: 22:48 – 06:31\nDuration: 463 min\nDeep: 84 min\nLight: 255 min\nREM: 92 min\nAwake: 32 min",
        onBack = {}, onPickFile = {}, onNext = {}
    )
}
