package com.fastrack.reflex.strainrecoverydemo

import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val Ink = Color(0xFF17231F)
private val Muted = Color(0xFF73817B)
private val Canvas = Color(0xFFF5F7F4)
private val Leaf = Color(0xFF35765D)

class HomeActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            HomeScreen(
                onSleep = { startActivity(Intent(this, SleepActivity::class.java)) },
                onStrainRecovery = { startActivity(Intent(this, MainActivity::class.java)) },
                onEcg = { startActivity(Intent(this, EcgActivity::class.java)) },
                onRealtimeEcg = { startActivity(Intent(this, RealtimeEcgActivity::class.java)) }
            )
        }
    }
}

@Composable
fun HomeScreen(onSleep: () -> Unit, onStrainRecovery: () -> Unit, onEcg: () -> Unit = {}, onRealtimeEcg: () -> Unit = {}) {
    var message by remember { mutableStateOf("") }
    MaterialTheme(colorScheme = lightColorScheme(primary = Leaf, background = Canvas, surface = Color.White)) {
        Column(
            Modifier.fillMaxSize().background(Canvas).systemBarsPadding().padding(horizontal = 24.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Text("START OVER", color = Leaf, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                Spacer(Modifier.height(14.dp))
                Text("Your health,\nat a glance.", color = Ink, fontSize = 34.sp, lineHeight = 40.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(10.dp))
                Text("Choose a section to get started.", color = Muted, fontSize = 16.sp)
                Spacer(Modifier.height(34.dp))
                HomeOption("01", "Sleep", "Upload and review your sleep log", "↗", onSleep)
                Spacer(Modifier.height(12.dp))
                HomeOption("02", "Steps", "Daily movement and activity", "→") { message = "Steps page coming soon" }
                Spacer(Modifier.height(12.dp))
                HomeOption("03", "Strain & recovery", "Understand load and readiness", "↗", onStrainRecovery)
                Spacer(Modifier.height(12.dp))
                HomeOption("04", "ECG", "Open an ECG log and prepare bytes", "↗", onEcg)
                Spacer(Modifier.height(12.dp))
                HomeOption("05", "Real-time ECG", "Connect a device and measure live ECG", "↗", onRealtimeEcg)
                if (message.isNotEmpty()) {
                    Spacer(Modifier.height(14.dp))
                    Text(message, color = Leaf, fontSize = 14.sp)
                }
            }
            Text("WELLNESS TOOLS", color = Muted, fontSize = 11.sp, letterSpacing = 1.8.sp, modifier = Modifier.padding(bottom = 8.dp))
        }
    }
}

@Composable
private fun HomeOption(number: String, title: String, subtitle: String, arrow: String, onClick: () -> Unit) {
    Surface(onClick = onClick, shape = RoundedCornerShape(22.dp), color = Color.White, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 18.dp, vertical = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(number, color = Leaf, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(title, color = Ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(4.dp))
                Text(subtitle, color = Muted, fontSize = 13.sp)
            }
            Text(arrow, color = Leaf, fontSize = 22.sp)
        }
    }
}

@Preview(showBackground = true, backgroundColor = 0xFFF5F7F4)
@Composable
private fun HomeScreenPreview() {
    HomeScreen(onSleep = {}, onStrainRecovery = {})
}
