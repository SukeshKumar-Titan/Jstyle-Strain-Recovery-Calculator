package com.fastrack.reflex.strainrecoverydemo

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.content.ClipData
import androidx.core.content.FileProvider
import java.io.File
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import no.nordicsemi.android.ble.PhyRequest
import com.jstyle.ecg.EcgWaveFilter
import no.nordicsemi.android.ble.observer.ConnectionObserver

private val RtInk = Color(0xFF17231F)
private val RtMuted = Color(0xFF73817B)
private val RtCanvas = Color(0xFFF5F7F4)
private val RtLeaf = Color(0xFF35765D)
private val RtAlert = Color(0xFFD94F58)

private const val LOG_TAG = "RealtimeEcg"
private const val MEASURE_RESEND_MS = 39_000L
/** Whole measurement. Every sample goes into the algorithm. */
private const val MEASURE_TOTAL_SECONDS = 40
/** First seconds are fed to the algorithm but not saved to CSV / PDF. */
private const val WARMUP_SECONDS = 10
private const val SCAN_TIMEOUT_MS = 15_000L
/** Real device sample rate (algorithm 1109 doc). Display and CSV time use this. */
private const val ECG_SAMPLE_RATE = 256
private const val ECG_SHOW_SECONDS = 5
private const val ECG_BLANK_COUNT = 25

data class ScannedDevice(val name: String?, val address: String, val rssi: Int, val device: BluetoothDevice)

enum class LinkState { Disconnected, Connecting, Ready, Disconnecting }

@SuppressLint("MissingPermission") // every BLE call is guarded by hasBlePermissions()
class RealtimeEcgActivity : AppCompatActivity() {

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var bleManager: EcgBleManager
    private lateinit var chartView: EcgChartView
    private val ecgParser = JSECGDataParser()
    private val ecgBuffer = EcgDataBuffer(ECG_SAMPLE_RATE)
    /** Passed to EcgWaveFilter.reset(isRightHand); fixed for the whole measurement. */
    private var rightHand by mutableStateOf(false)
    /** Last packet ID, to detect BLE packet loss. -1 = none yet. */
    private var lastPacketId = -1
    /** Samples fed to the algorithm in this measurement (warm-up included). */
    private var fedSamples = 0
    private var lastProgressSecond = -1
    /** Filtered samples after warm-up, for the PDF report. */
    private val reportSamples = ArrayList<Float>(MEASURE_TOTAL_SECONDS * ECG_SAMPLE_RATE)
    private var reportStartTime = 0L
    private var lastReport by mutableStateOf<EcgReport?>(null)
    private var pdfExporting by mutableStateOf(false)

    private var linkState by mutableStateOf(LinkState.Disconnected)
    private var connectedName by mutableStateOf<String?>(null)
    private var measuring by mutableStateOf(false)
    private var packetCount by mutableIntStateOf(0)
    /** Last value from EcgWaveFilter.processSample(): -100 = none yet, -1000 = bad signal. */
    private var heartRate by mutableIntStateOf(EcgWaveFilter.INVALID_VALUE)
    /** EcgWaveFilter.outputHeartRate() at the end of the last measurement, -100 = none. */
    private var averageHeartRate by mutableIntStateOf(EcgWaveFilter.INVALID_VALUE)
    private var statusText by mutableStateOf("")

    private lateinit var txtLog: EcgFileStore.TxtLogger
    private var csvRecorder: EcgFileStore.CsvRecorder? = null
    @Volatile private var lastCsvFile: File? = null

    private var showScanDialog by mutableStateOf(false)
    private var scanning by mutableStateOf(false)
    private var nameFilter by mutableStateOf("")
    private var hideUnnamed by mutableStateOf(true)
    private val scanResults = mutableStateMapOf<String, ScannedDevice>()

    private val bluetoothAdapter: BluetoothAdapter?
        get() = (getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter

    private val requiredPermissions: Array<String>
        get() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
            if (result.values.all { it }) {
                addDevice()
            } else {
                statusText = "Bluetooth permission denied. Allow it in system settings to scan for devices."
            }
        }

    private val enableBluetoothLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            if (bluetoothAdapter?.isEnabled == true) addDevice() else statusText = "Bluetooth is off"
        }

    private val stopScanRunnable = Runnable { stopScan() }

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val device = result.device
            val name = result.scanRecord?.deviceName ?: runCatching { device.name }.getOrNull()
            scanResults[device.address] = ScannedDevice(name, device.address, result.rssi, device)
        }

        override fun onScanFailed(errorCode: Int) {
            scanning = false
            statusText = "Scan failed (error $errorCode)"
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        chartView = EcgChartView(this, ECG_SAMPLE_RATE, ECG_SHOW_SECONDS).apply {
            blankCount = ECG_BLANK_COUNT
        }
        ecgBuffer.onOutput = { value -> chartView.addShowDataECG(value) }

        txtLog = EcgFileStore.TxtLogger(this)
        txtLog.log("Page opened. Phone: ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
        event(Log.INFO, "txt log: ${txtLog.file.absolutePath}")

        bleManager = EcgBleManager(applicationContext).apply {
            onDataReceived = { onBleData(it) }
            onLog = { txtLog.log(it) }
            setConnectionObserver(connectionObserver)
        }

        setContent {
            MaterialTheme(colorScheme = lightColorScheme(primary = RtLeaf, background = RtCanvas, surface = Color.White)) {
                RealtimeEcgScreen(
                    linkState = linkState,
                    connectedName = connectedName,
                    measuring = measuring,
                    packetCount = packetCount,
                    heartRate = heartRate,
                    averageHeartRate = averageHeartRate,
                    rightHand = rightHand,
                    onHandChange = { rightHand = it },
                    statusText = statusText,
                    chartView = chartView,
                    onBack = { finish() },
                    onAddDevice = { addDevice() },
                    onDisconnect = { disconnect() },
                    onToggleEcg = { if (measuring) stopEcg() else startEcg() },
                    onExport = { exportFiles() },
                    pdfEnabled = lastReport != null && !pdfExporting,
                    onExportPdf = { exportPdf() }
                )
                if (showScanDialog) {
                    ScanDialog(
                        scanning = scanning,
                        devices = filteredDevices(),
                        filter = nameFilter,
                        hideUnnamed = hideUnnamed,
                        onFilterChange = { nameFilter = it },
                        onHideUnnamedChange = { hideUnnamed = it },
                        onRescan = { startScan() },
                        onSelect = { connect(it) },
                        onDismiss = {
                            stopScan()
                            showScanDialog = false
                        }
                    )
                }
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        stopScan()
        handler.removeCallbacks(measureKeepAlive)
        ecgBuffer.stopOutput()
        saveCsv()
        txtLog.log("Page closed")
        if (hasBlePermissions() && bleManager.isConnected) {
            if (measuring) {
                bleManager.send(EcgBleManager.stopMeasureCommand())
                bleManager.send(EcgBleManager.stopEcgCommand())
            }
            bleManager.disconnect().done { bleManager.close() }.enqueue()
        } else {
            bleManager.close()
        }
    }

    // ---------- Add device / scan ----------

    private fun hasBlePermissions() = requiredPermissions.all {
        ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED
    }

    private fun addDevice() {
        val adapter = bluetoothAdapter
        if (adapter == null) {
            statusText = "This phone does not support Bluetooth"
            return
        }
        if (!hasBlePermissions()) {
            permissionLauncher.launch(requiredPermissions)
            return
        }
        if (!adapter.isEnabled) {
            enableBluetoothLauncher.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
            return
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            val lm = getSystemService(Context.LOCATION_SERVICE) as LocationManager
            if (!LocationManagerCompat.isLocationEnabled(lm)) {
                statusText = "Turn on Location services. Android 11 and lower need it for Bluetooth scanning."
                return
            }
        }
        showScanDialog = true
        startScan()
    }

    private fun startScan() {
        val scanner = bluetoothAdapter?.bluetoothLeScanner ?: return
        if (!hasBlePermissions()) return
        if (scanning) scanner.stopScan(scanCallback)
        scanResults.clear()
        val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
        scanner.startScan(null, settings, scanCallback)
        scanning = true
        handler.removeCallbacks(stopScanRunnable)
        handler.postDelayed(stopScanRunnable, SCAN_TIMEOUT_MS)
    }

    private fun stopScan() {
        handler.removeCallbacks(stopScanRunnable)
        if (!scanning) return
        scanning = false
        if (hasBlePermissions() && bluetoothAdapter?.isEnabled == true) {
            bluetoothAdapter?.bluetoothLeScanner?.stopScan(scanCallback)
        }
    }

    private fun filteredDevices(): List<ScannedDevice> {
        val keyword = nameFilter.trim()
        return scanResults.values
            .filter { !hideUnnamed || !it.name.isNullOrBlank() }
            .filter {
                keyword.isEmpty() ||
                    it.name?.contains(keyword, ignoreCase = true) == true ||
                    it.address.contains(keyword, ignoreCase = true)
            }
            .sortedByDescending { it.rssi }
    }

    // ---------- Connection ----------

    private fun connect(item: ScannedDevice) {
        stopScan()
        showScanDialog = false
        if (!hasBlePermissions()) return
        if (bleManager.isConnected) {
            if (measuring) stopEcg()
            bleManager.disconnect().enqueue()
        }
        connectedName = item.name ?: item.address
        statusText = "Connecting to ${connectedName}…"
        event(Log.INFO, "connect() -> ${item.name} ${item.address} rssi=${item.rssi}")
        // Same as BleService: prefer 2M PHY when the phone supports it
        val phy = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && bluetoothAdapter?.isLe2MPhySupported == true) {
            PhyRequest.PHY_LE_2M_MASK
        } else {
            PhyRequest.PHY_LE_1M_MASK
        }
        event(Log.INFO, "preferred PHY mask=$phy")
        bleManager.connect(item.device)
            .retry(3, 200)
            .useAutoConnect(false)
            .usePreferredPhy(phy)
            .timeout(15_000)
            .done {
                event(Log.INFO, "connect request done (device ready)")
                // Update the UI here as well, not only in ConnectionObserver.onDeviceReady
                linkState = LinkState.Ready
                statusText = "Device ready. Tap Start ECG."
            }
            .fail { _, status ->
                event(Log.ERROR, "connect request failed, status=$status")
                linkState = LinkState.Disconnected
                statusText = "Connection failed (status $status)"
            }
            .enqueue()
    }

    private fun disconnect() {
        if (!hasBlePermissions()) return
        if (measuring) stopEcg()
        bleManager.disconnect().enqueue()
    }

    private val connectionObserver = object : ConnectionObserver {
        override fun onDeviceConnecting(device: BluetoothDevice) {
            event(Log.INFO, "onDeviceConnecting ${device.address}")
            linkState = LinkState.Connecting
        }

        override fun onDeviceConnected(device: BluetoothDevice) {
            event(Log.INFO, "onDeviceConnected ${device.address}")
            linkState = LinkState.Connecting
            statusText = "Connected. Discovering services…"
        }

        override fun onDeviceFailedToConnect(device: BluetoothDevice, reason: Int) {
            event(Log.ERROR, "onDeviceFailedToConnect ${device.address} reason=$reason")
            linkState = LinkState.Disconnected
            statusText = if (reason == ConnectionObserver.REASON_NOT_SUPPORTED) {
                "This device does not have the FFF0 ECG service"
            } else {
                "Failed to connect (reason $reason)"
            }
        }

        override fun onDeviceReady(device: BluetoothDevice) {
            event(Log.INFO, "onDeviceReady ${device.address}")
            linkState = LinkState.Ready
            statusText = "Device ready. Tap Start ECG."
        }

        override fun onDeviceDisconnecting(device: BluetoothDevice) {
            event(Log.INFO, "onDeviceDisconnecting ${device.address}")
            linkState = LinkState.Disconnecting
        }

        override fun onDeviceDisconnected(device: BluetoothDevice, reason: Int) {
            event(Log.WARN, "onDeviceDisconnected ${device.address} reason=$reason")
            linkState = LinkState.Disconnected
            handler.removeCallbacks(measureKeepAlive)
            statusText = if (reason == ConnectionObserver.REASON_LINK_LOSS) "Connection lost" else "Disconnected"
            if (measuring) {
                measuring = false
                ecgBuffer.stopOutput()
                ecgBuffer.clear()
                saveCsv()
            }
        }
    }

    // ---------- ECG ----------

    private fun startEcg() {
        if (linkState != LinkState.Ready) return
        ecgParser.initFilter(rightHand)
        lastPacketId = -1
        fedSamples = 0
        lastProgressSecond = -1
        lastReport = null
        reportSamples.clear()
        reportStartTime = 0L
        event(Log.INFO, "Filter reset, algorithm version ${EcgWaveFilter.version}, hand=${if (rightHand) "right" else "left"}")
        ecgBuffer.clear()
        chartView.addShowDatasECG(emptyList())
        // CSV recorder is created when warm-up ends, so its start time is the first saved sample
        csvRecorder = null
        txtLog.log("ECG start")
        packetCount = 0
        heartRate = EcgWaveFilter.INVALID_VALUE
        averageHeartRate = EcgWaveFilter.INVALID_VALUE
        ecgBuffer.startOutput()
        measuring = true
        statusText = "Measuring… keep your fingers on the electrodes."
        val onStartFail: (Int) -> Unit = { status ->
            statusText = "Failed to send start command (status $status)"
            measuring = false
            ecgBuffer.stopOutput()
            handler.removeCallbacks(measureKeepAlive)
        }
        // 1. 07 01 ... CRC  2. 28 04 01 ... CRC (Nordic queues them in order)
        bleManager.send(EcgBleManager.startEcgCommand(), onStartFail)
        bleManager.send(EcgBleManager.startMeasureCommand(), onStartFail)
        handler.removeCallbacks(measureKeepAlive)
        handler.postDelayed(measureKeepAlive, MEASURE_RESEND_MS)
    }

    /** While the user has not stopped, re-open the 28 measurement every 39 s. */
    private val measureKeepAlive = object : Runnable {
        override fun run() {
            if (!measuring || linkState != LinkState.Ready) return
            event(Log.INFO, "39s elapsed, re-sending 28 04 01")
            bleManager.send(EcgBleManager.startMeasureCommand()) { status ->
                event(Log.ERROR, "Re-send 28 04 01 failed, status=$status")
            }
            handler.postDelayed(this, MEASURE_RESEND_MS)
        }
    }

    private fun stopEcg(reason: String = "ECG stopped") {
        measuring = false
        handler.removeCallbacks(measureKeepAlive)
        ecgBuffer.stopOutput()
        ecgBuffer.clear()
        // Whole-measurement heart rate, called once at the end (V8_HR_Result_Output)
        val avg = ecgParser.outputHeartRate()
        averageHeartRate = avg
        if (reportSamples.isNotEmpty()) {
            lastReport = EcgReport(reportStartTime, avg, reportSamples.toFloatArray(), ECG_SAMPLE_RATE)
        }
        val avgText = if (avg > 0) "Average HR $avg bpm" else "No average HR"
        statusText = "$reason. $avgText"
        event(Log.INFO, "ECG stop: $reason, outputHeartRate=$avg")
        saveCsv()
        val onStopFail: (Int) -> Unit = { status ->
            statusText = "Failed to send stop command (status $status)"
        }
        // 28 04 00 ... CRC, then 07 00 ... CRC
        bleManager.send(EcgBleManager.stopMeasureCommand(), onStopFail)
        bleManager.send(EcgBleManager.stopEcgCommand(), onStopFail)
    }

    /** Shares the latest ECG CSV and this session's BLE txt log through the system share sheet. */
    private fun exportFiles() {
        val files = listOfNotNull(lastCsvFile, txtLog.file).filter { it.exists() && it.length() > 0 }
        if (files.isEmpty()) {
            statusText = "Nothing to export yet. Run an ECG measurement first."
            return
        }
        val authority = "$packageName.fileprovider"
        val uris = runCatching {
            ArrayList(files.map { FileProvider.getUriForFile(this, authority, it) })
        }.getOrElse {
            event(Log.ERROR, "Export failed: ${it.message}")
            statusText = "Export failed: ${it.message}"
            return
        }
        val send = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = "*/*"
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            putExtra(Intent.EXTRA_SUBJECT, "ECG export ${files.joinToString { it.name }}")
            // ClipData is needed so the read grant covers every file
            clipData = ClipData.newRawUri(null, uris[0]).apply {
                uris.drop(1).forEach { addItem(ClipData.Item(it)) }
            }
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        event(Log.INFO, "Export: ${files.joinToString { it.name }}")
        startActivity(Intent.createChooser(send, "Export ECG files"))
    }

    /** Shows warm-up / recording progress once per second. */
    private fun updateProgress() {
        val second = fedSamples / ECG_SAMPLE_RATE
        if (second == lastProgressSecond) return
        lastProgressSecond = second
        statusText = if (second < WARMUP_SECONDS) {
            "Warming up… ${WARMUP_SECONDS - second}s. Keep your fingers on the electrodes."
        } else {
            "Recording ${second - WARMUP_SECONDS}/${MEASURE_TOTAL_SECONDS - WARMUP_SECONDS}s"
        }
    }

    /** Builds the PDF report (ECG_Report_PDF_Rules.md) off the main thread and shares it. */
    private fun exportPdf() {
        val report = lastReport ?: run {
            statusText = "No report yet. Complete a measurement first."
            return
        }
        if (pdfExporting) return // ignore double taps
        pdfExporting = true
        val appContext = applicationContext
        Thread {
            val result = runCatching { EcgReportPdf.write(appContext, report) }
            handler.post {
                pdfExporting = false
                if (isDestroyed) return@post
                result.onSuccess { file ->
                    event(Log.INFO, "PDF written: ${file.absolutePath}")
                    val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
                    val send = Intent(Intent.ACTION_SEND).apply {
                        type = "application/pdf"
                        putExtra(Intent.EXTRA_STREAM, uri)
                        clipData = ClipData.newRawUri(null, uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    startActivity(Intent.createChooser(send, "Export ECG report"))
                }.onFailure {
                    event(Log.ERROR, "PDF export failed: ${it.message}")
                    statusText = "PDF export failed: ${it.message}"
                }
            }
        }.start()
    }

    /** Logcat + txt file. */
    private fun event(priority: Int, message: String) {
        Log.println(priority, LOG_TAG, message)
        txtLog.log(message)
    }

    /** Writes the current measurement to CSV (row 1 time, row 2 value) and clears it. */
    private fun saveCsv() {
        val recorder = csvRecorder ?: return
        csvRecorder = null
        recorder.save(applicationContext) { file ->
            if (file != null) lastCsvFile = file
            val msg = if (file != null) "CSV saved (${recorder.size} samples): ${file.absolutePath}" else "CSV not saved: no samples"
            event(Log.INFO, msg)
            // Keep the stop reason / average HR line, add the CSV line under it
            val shortMsg = if (file != null) "CSV saved: ${file.name}" else "CSV not saved: no samples"
            handler.post { if (!isDestroyed) statusText = "$statusText\n$shortMsg" }
        }
    }

    private fun onBleData(data: ByteArray) {
        if (data.isEmpty() || data[0] != 0x07.toByte()) return
        if (!measuring) {
            Log.d(LOG_TAG, "0x07 packet ignored, not measuring (len=${data.size})")
            return
        }
        val (packetId, rawPoints, filteredPoints, hr, qualityBad) = ecgParser.parse(data)
        if (filteredPoints.isEmpty()) {
            Log.d(LOG_TAG, "0x07 packet len=${data.size} has no samples (command reply)")
            return
        }
        // Packet loss check: packet ID is one byte, so it wraps at 256
        if (lastPacketId >= 0) {
            val expected = (lastPacketId + 1) and 0xFF
            if (packetId != expected) {
                val lost = (packetId - expected) and 0xFF
                event(Log.WARN, "Packet gap: expected id=$expected got id=$packetId (about $lost packets lost)")
            }
        }
        lastPacketId = packetId
        if (hr > 0 && hr != heartRate) {
            heartRate = hr
            event(Log.INFO, "Heart rate: $hr")
        }
        Log.d(LOG_TAG, "ECG packet id=$packetId points=${filteredPoints.size}")
        packetCount++
        ecgBuffer.appendDataArray(filteredPoints)

        // All samples already went into the algorithm in parse(). Only keep the ones after warm-up.
        val warmup = WARMUP_SECONDS * ECG_SAMPLE_RATE
        val total = MEASURE_TOTAL_SECONDS * ECG_SAMPLE_RATE
        val before = fedSamples
        fedSamples += filteredPoints.size
        val keepFrom = (warmup - before).coerceIn(0, filteredPoints.size)
        val keepTo = (total - before).coerceIn(keepFrom, filteredPoints.size)
        if (keepFrom < keepTo) {
            if (csvRecorder == null) {
                csvRecorder = EcgFileStore.CsvRecorder(ECG_SAMPLE_RATE)
                reportStartTime = csvRecorder!!.startTime
                event(Log.INFO, "Warm-up done ($WARMUP_SECONDS s, $warmup samples), recording starts")
            }
            csvRecorder?.append(rawPoints.subList(keepFrom, keepTo), filteredPoints.subList(keepFrom, keepTo))
            reportSamples.addAll(filteredPoints.subList(keepFrom, keepTo))
        }
        updateProgress()

        if (fedSamples >= total) {
            event(Log.INFO, "Measurement complete: $fedSamples samples fed, ${reportSamples.size} recorded")
            stopEcg("Measurement complete")
            return
        }
        if (qualityBad) {
            // -1000: algorithm says stop and ask the user to measure again
            heartRate = EcgWaveFilter.QUALITY_BAD
            event(Log.WARN, "Signal quality bad (-1000), stopping measurement")
            stopEcg("Poor signal quality. Please measure again")
        }
    }
}

@Composable
private fun RealtimeEcgScreen(
    linkState: LinkState,
    connectedName: String?,
    measuring: Boolean,
    packetCount: Int,
    heartRate: Int,
    averageHeartRate: Int,
    rightHand: Boolean,
    onHandChange: (Boolean) -> Unit,
    statusText: String,
    chartView: EcgChartView,
    onBack: () -> Unit,
    onAddDevice: () -> Unit,
    onDisconnect: () -> Unit,
    onToggleEcg: () -> Unit,
    onExport: () -> Unit,
    pdfEnabled: Boolean,
    onExportPdf: () -> Unit
) {
    Column(
        Modifier.fillMaxSize().background(RtCanvas).systemBarsPadding()
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        // Top bar
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack, contentPadding = PaddingValues(horizontal = 4.dp)) {
                Text("←", color = RtLeaf, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            }
            Text("Real-time ECG", color = RtInk, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(8.dp))

        // Device card: name, state and actions in one row, status message just below
        Surface(shape = RoundedCornerShape(18.dp), color = Color.White, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val dotColor = when (linkState) {
                        LinkState.Ready -> RtLeaf
                        LinkState.Disconnected -> Color(0xFFBFC7C3)
                        else -> Color(0xFFE0A63A)
                    }
                    Box(Modifier.size(10.dp).background(dotColor, RoundedCornerShape(50)))
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            if (linkState == LinkState.Disconnected) "No device" else connectedName.orEmpty(),
                            color = RtInk, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1
                        )
                        Text(
                            when (linkState) {
                                LinkState.Disconnected -> "Not connected"
                                LinkState.Connecting -> "Connecting…"
                                LinkState.Ready -> "Connected"
                                LinkState.Disconnecting -> "Disconnecting…"
                            },
                            color = if (linkState == LinkState.Ready) RtLeaf else RtMuted, fontSize = 12.sp
                        )
                    }
                    if (linkState == LinkState.Disconnected) {
                        Button(
                            onClick = onAddDevice,
                            contentPadding = PaddingValues(horizontal = 14.dp),
                            modifier = Modifier.height(36.dp),
                            shape = RoundedCornerShape(10.dp)
                        ) { Text("Add device", fontSize = 13.sp) }
                    } else {
                        OutlinedButton(
                            onClick = onDisconnect,
                            enabled = linkState != LinkState.Disconnecting,
                            contentPadding = PaddingValues(horizontal = 14.dp),
                            modifier = Modifier.height(36.dp),
                            shape = RoundedCornerShape(10.dp)
                        ) { Text("Disconnect", fontSize = 13.sp) }
                    }
                }
                if (statusText.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text(statusText, color = RtMuted, fontSize = 12.sp, lineHeight = 16.sp)
                }
            }
        }
        Spacer(Modifier.height(10.dp))

        // Live ECG card
        Surface(shape = RoundedCornerShape(18.dp), color = Color.White, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "LIVE ECG", color = RtLeaf, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                        letterSpacing = 1.5.sp, modifier = Modifier.weight(1f)
                    )
                    Text("$ECG_SAMPLE_RATE Hz · ${ECG_SHOW_SECONDS}s · $packetCount packets", color = RtMuted, fontSize = 12.sp)
                }
                Spacer(Modifier.height(6.dp))
                HeartRateRow(heartRate, averageHeartRate)
                Spacer(Modifier.height(4.dp))
                // Hand is passed to reset(isRightHand); locked while measuring
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Hand", color = RtMuted, fontSize = 12.sp)
                    FilterChip(
                        selected = !rightHand,
                        onClick = { onHandChange(false) },
                        enabled = !measuring,
                        label = { Text("Left", fontSize = 12.sp) }
                    )
                    FilterChip(
                        selected = rightHand,
                        onClick = { onHandChange(true) },
                        enabled = !measuring,
                        label = { Text("Right", fontSize = 12.sp) }
                    )
                }
                Spacer(Modifier.height(4.dp))
                AndroidView(
                    factory = { chartView },
                    modifier = Modifier.fillMaxWidth().height(220.dp)
                        .background(Color(0xFFFFFCFC), RoundedCornerShape(10.dp))
                )
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = onToggleEcg,
                        enabled = linkState == LinkState.Ready,
                        colors = if (measuring) ButtonDefaults.buttonColors(containerColor = RtAlert) else ButtonDefaults.buttonColors(),
                        modifier = Modifier.weight(1f).height(48.dp),
                        shape = RoundedCornerShape(12.dp)
                    ) { Text(if (measuring) "Stop ECG" else "Start ECG") }
                    OutlinedButton(
                        onClick = onExport,
                        enabled = !measuring,
                        modifier = Modifier.height(48.dp),
                        shape = RoundedCornerShape(12.dp)
                    ) { Text("Export") }
                    OutlinedButton(
                        onClick = onExportPdf,
                        enabled = !measuring && pdfEnabled,
                        modifier = Modifier.height(48.dp),
                        shape = RoundedCornerShape(12.dp)
                    ) { Text("PDF") }
                }
            }
        }
    }
}

@Composable
private fun HeartRateRow(heartRate: Int, averageHeartRate: Int) {
    val valid = heartRate > 0
    Row(verticalAlignment = Alignment.Bottom) {
        if (averageHeartRate > 0) {
            Text("Avg $averageHeartRate bpm", color = RtLeaf, fontSize = 12.sp, modifier = Modifier.padding(bottom = 6.dp, end = 8.dp))
        }
        Text("\u2665", color = RtAlert, fontSize = 20.sp, modifier = Modifier.padding(bottom = 4.dp))
        Spacer(Modifier.width(6.dp))
        Text(if (valid) heartRate.toString() else "--", color = RtInk, fontSize = 32.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.width(4.dp))
        Text("bpm", color = RtMuted, fontSize = 14.sp, modifier = Modifier.padding(bottom = 6.dp))
        Spacer(Modifier.weight(1f))
        if (heartRate == EcgWaveFilter.QUALITY_BAD) {
            Text("Poor signal", color = RtAlert, fontSize = 12.sp, modifier = Modifier.padding(bottom = 6.dp))
        }
    }
}

@Composable
private fun ScanDialog(
    scanning: Boolean,
    devices: List<ScannedDevice>,
    filter: String,
    hideUnnamed: Boolean,
    onFilterChange: (String) -> Unit,
    onHideUnnamedChange: (Boolean) -> Unit,
    onRescan: () -> Unit,
    onSelect: (ScannedDevice) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Add device", modifier = Modifier.weight(1f))
                if (scanning) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            }
        },
        text = {
            Column {
                OutlinedTextField(
                    value = filter,
                    onValueChange = onFilterChange,
                    singleLine = true,
                    label = { Text("Filter by name or MAC") },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                )
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
                    Text("Hide unnamed devices", color = RtInk, fontSize = 14.sp, modifier = Modifier.weight(1f))
                    Switch(checked = hideUnnamed, onCheckedChange = onHideUnnamedChange)
                }
                Spacer(Modifier.height(6.dp))
                if (devices.isEmpty()) {
                    Text(
                        if (scanning) "Searching for devices…" else "No devices found",
                        color = RtMuted, fontSize = 14.sp, modifier = Modifier.padding(vertical = 16.dp)
                    )
                } else {
                    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 340.dp)) {
                        items(devices, key = { it.address }) { item ->
                            Surface(
                                onClick = { onSelect(item) },
                                shape = RoundedCornerShape(12.dp),
                                color = Color(0xFFF3F6F4),
                                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
                            ) {
                                Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(item.name ?: "Unknown device", color = RtInk, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                                        Text(item.address, color = RtMuted, fontSize = 12.sp)
                                    }
                                    Text("${item.rssi} dBm", color = RtMuted, fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onRescan, enabled = !scanning) { Text("Scan again") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
