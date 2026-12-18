package com.fastrack.reflex.strainrecoverydemo

import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCharacteristic
import android.content.Context
import android.util.Log
import no.nordicsemi.android.ble.BleManager
import no.nordicsemi.android.ble.ConnectionPriorityRequest
import java.util.UUID

/**
 * Nordic BleManager for the JStyle device.
 * Service FFF0, write FFF6, notify FFF7 (CCCD 2902 is written by enableNotifications()).
 */
class EcgBleManager(context: Context) : BleManager(context) {

    companion object {
        private const val TAG = "EcgBleManager"
        val NOTIY: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
        val SERVICE_DATA: UUID = UUID.fromString("0000fff0-0000-1000-8000-00805f9b34fb")
        val DATA_Characteristic: UUID = UUID.fromString("0000fff6-0000-1000-8000-00805f9b34fb")
        val NOTIY_Characteristic: UUID = UUID.fromString("0000fff7-0000-1000-8000-00805f9b34fb")

        private const val CMD_ECG: Byte = 0x07

        /** 07 01 00 ... 00 CRC  -> start real-time ECG */
        fun startEcgCommand(): ByteArray = ecgCommand(0x01)

        /** 07 00 00 ... 00 CRC  -> stop real-time ECG */
        fun stopEcgCommand(): ByteArray = ecgCommand(0x00)

        private const val CMD_HEART_RATE_AND_SPO_MEASURE: Byte = 0x28
        private const val MEASURE_TYPE_ECG = 0x04
        private const val MEASUREMENT_DURATION_SECONDS = 400 // same value as the original app

        /** 28 04 01 00 90 01 00 ... CRC -> open ECG measurement */
        fun startMeasureCommand(): ByteArray = setHeartRateAndSpoMeasure(MEASURE_TYPE_ECG, true)

        /** 28 04 00 00 90 01 00 ... CRC -> close ECG measurement */
        fun stopMeasureCommand(): ByteArray = setHeartRateAndSpoMeasure(MEASURE_TYPE_ECG, false)

        /** Port of setHeartRateAndSpoMeasure(type, status), HaveECG() branch. */
        private fun setHeartRateAndSpoMeasure(type: Int, status: Boolean): ByteArray {
            val value = ByteArray(16)
            value[0] = CMD_HEART_RATE_AND_SPO_MEASURE
            value[1] = type.toByte()
            value[2] = if (status) 0x01 else 0x00
            value[4] = (MEASUREMENT_DURATION_SECONDS and 0xff).toByte()
            value[5] = ((MEASUREMENT_DURATION_SECONDS shr 8) and 0xff).toByte()
            crcValue(value)
            return value
        }

        private fun ecgCommand(onOff: Byte): ByteArray {
            val value = ByteArray(16)
            value[0] = CMD_ECG
            value[1] = onOff
            crcValue(value)
            return value
        }
    }

    private var dataChar: BluetoothGattCharacteristic? = null
    private var notifyChar: BluetoothGattCharacteristic? = null

    /** Called on the main thread for every notification from FFF7. */
    var onDataReceived: ((ByteArray) -> Unit)? = null

    override fun getMinLogPriority(): Int = Log.VERBOSE

    override fun isRequiredServiceSupported(gatt: BluetoothGatt): Boolean {
        val dev = gatt.device
        trace(
            Log.INFO,
            "Device info: name=${runCatching { dev.name }.getOrNull()} address=${dev.address} " +
                "bondState=${runCatching { dev.bondState }.getOrNull()} type=${runCatching { dev.type }.getOrNull()}"
        )
        trace(Log.INFO, "Checking services on ${gatt.device.address}: ${gatt.services.size} found")
        gatt.services.forEach { s ->
            trace(Log.INFO, "  service ${s.uuid}")
            s.characteristics.forEach { c ->
                trace(Log.INFO, "    char ${c.uuid} props=0x${Integer.toHexString(c.properties)} " +
                    "descriptors=${c.descriptors.map { it.uuid }}")
            }
        }

        val service = gatt.getService(SERVICE_DATA)
        if (service == null) {
            trace(Log.ERROR, "Service $SERVICE_DATA not found -> connection rejected")
            return false
        }
        dataChar = service.getCharacteristic(DATA_Characteristic)
        notifyChar = service.getCharacteristic(NOTIY_Characteristic)
        val notify = notifyChar
        if (dataChar == null) {
            trace(Log.ERROR, "Write characteristic $DATA_Characteristic not found -> connection rejected")
            return false
        }
        if (notify == null) {
            trace(Log.ERROR, "Notify characteristic $NOTIY_Characteristic not found -> connection rejected")
            return false
        }
        if ((notify.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY) == 0) {
            trace(Log.ERROR, "FFF7 has no NOTIFY property (props=0x${Integer.toHexString(notify.properties)}) -> connection rejected")
            return false
        }
        if (notify.getDescriptor(NOTIY) == null) {
            trace(Log.ERROR, "FFF7 has no CCCD $NOTIY -> connection rejected")
            return false
        }
        trace(Log.INFO, "FFF0 / FFF6 / FFF7 found, FFF6 props=0x${Integer.toHexString(dataChar!!.properties)}")
        return true
    }

    override fun initialize() {
        trace(Log.INFO, "initialize(): enabling notifications on FFF7")
        setNotificationCallback(notifyChar).with { device, data ->
            val bytes = data.value ?: return@with
            trace(Log.DEBUG, "RX ${device.address} len=${bytes.size}: ${bytes.toHex()}")
            onDataReceived?.invoke(bytes)
        }
        enableNotifications(notifyChar)
            .done { trace(Log.INFO, "Notifications enabled on FFF7") }
            .fail { _, status -> trace(Log.ERROR, "Enable notifications failed, status=$status") }
            .enqueue()
        // Same as BleService.onDescriptorWrite: ask for high priority after the CCCD write
        requestConnectionPriority(ConnectionPriorityRequest.CONNECTION_PRIORITY_HIGH)
            .done { trace(Log.INFO, "Connection priority HIGH requested") }
            .fail { _, status -> trace(Log.WARN, "Connection priority request failed, status=$status") }
            .enqueue()
    }

    override fun onServicesInvalidated() {
        trace(Log.WARN, "Services invalidated")
        dataChar = null
        notifyChar = null
    }

    private fun ByteArray.toHex(): String = joinToString(" ") { "%02X".format(it) }

    fun send(value: ByteArray, onFail: (Int) -> Unit = {}) {
        val characteristic = dataChar
        if (characteristic == null) {
            trace(Log.ERROR, "TX skipped, FFF6 not available: ${value.toHex()}")
            onFail(-1)
            return
        }
        trace(Log.INFO, "TX ${value.toHex()}")
        val writeType =
            if ((characteristic.properties and BluetoothGattCharacteristic.PROPERTY_WRITE) != 0) {
                BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
            } else {
                BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
            }
        writeCharacteristic(characteristic, value, writeType)
            .done { trace(Log.INFO, "TX done") }
            .fail { _, status ->
                trace(Log.ERROR, "TX failed, status=$status")
                onFail(status)
            }
            .enqueue()
    }

    /** Receives every line that should go into the txt log. */
    var onLog: ((String) -> Unit)? = null

    private fun trace(priority: Int, message: String) {
        Log.println(priority, TAG, message)
        onLog?.invoke(message)
    }

    override fun log(priority: Int, message: String) {
        Log.println(priority, TAG, message)
        // Nordic library logs: keep INFO and above (connection state, MTU, PHY, errors).
        // RX / TX bytes are already written by trace(), so skip the library's copies.
        if (priority >= Log.INFO &&
            !message.startsWith("Notification received") &&
            !message.startsWith("Data written to 0000")
        ) {
            onLog?.invoke("[ble] $message")
        }
    }
}
