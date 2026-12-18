package com.fastrack.reflex.strainrecoverydemo

import android.text.TextUtils
import java.lang.Float.intBitsToFloat
import java.text.NumberFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.TreeMap
import kotlin.math.pow

fun Byte.toHexString() = "%02X".format(this)

fun ByteArray.addCrcValue() {
    this[lastIndex] = 0
    this[lastIndex] = (sum() and 0xff).toByte()
}

fun byteToHexString(a: Byte): String {
    var s = ""
    s = Integer.toHexString(a.toInt())
    if (s.length == 1) {
        s = "0$s"
    }
    return s
}

fun getValue(b: Byte, count: Int): Int {
    return ((b.toInt() and 0xff) * 256.0.pow(count.toDouble())).toInt()
}

fun getFloat(arr: ByteArray, index: Int): Float {
    return intBitsToFloat(getInt(arr, index))
}

fun getInt(arr: ByteArray, index: Int): Int {
    return -0x1000000 and (arr[index + 0].toInt() shl 24) or
            (0x00ff0000 and (arr[index + 1].toInt() shl 16)) or
            (0x0000ff00 and (arr[index + 2].toInt() shl 8)) or
            (0x000000ff and arr[index + 3].toInt())
}

fun crcValue(value: ByteArray) {
    var crc: Byte = 0
    for (i in 0 until value.size - 1) {
        crc = (crc + value[i]).toByte()
    }
    value[value.size - 1] = (crc.toInt() and 0xff).toByte()
}

fun Int.getTimeValueInByte(): Byte {
    return toString().toInt(16).toByte()
}

fun getTimeValue(value: Int): Byte {
    val data = value.toString() + ""
    val m = data.toInt(16)
    return m.toByte()
}

fun ByteArray.addDateValue(date: Date?) {
    date?.let { date ->
        val calendar = getCalendarFromDate(date)
        this[4] = calendar.year().getTimeValueInByte()
        this[5] = calendar.month().getTimeValueInByte()
        this[6] = calendar.day().getTimeValueInByte()
        this[7] = calendar.hour().getTimeValueInByte()
        this[8] = calendar.min().getTimeValueInByte()
        this[9] = calendar.seconds().getTimeValueInByte()
    }
}

fun insertDateValue(value: ByteArray, time: String) {
    if (!TextUtils.isEmpty(time) && time.length > 8) {
        val timeArray = time.split(" ".toRegex()).dropLastWhile { it.isEmpty() }
            .toTypedArray()
        val INDEX: String = if (time.contains("-")) {
            "-"
        } else {
            "\\."
        }
        val year = timeArray[0].split(INDEX.toRegex()).dropLastWhile { it.isEmpty() }
            .toTypedArray()[0].toInt()
        val month = timeArray[0].split(INDEX.toRegex()).dropLastWhile { it.isEmpty() }
            .toTypedArray()[1].toInt()
        val day = timeArray[0].split(INDEX.toRegex()).dropLastWhile { it.isEmpty() }
            .toTypedArray()[2].toInt()
        val hour = timeArray[1].split(":".toRegex()).dropLastWhile { it.isEmpty() }
            .toTypedArray()[0].toInt()
        val min = timeArray[1].split(":".toRegex()).dropLastWhile { it.isEmpty() }
            .toTypedArray()[1].toInt()
        val second = timeArray[1].split(":".toRegex()).dropLastWhile { it.isEmpty() }
            .toTypedArray()[2].toInt()
        value[4] = getTimeValue(year)
        value[5] = getTimeValue(month)
        value[6] = getTimeValue(day)
        value[7] = getTimeValue(hour)
        value[8] = getTimeValue(min)
        value[9] = getTimeValue(second)
    }
}

fun bcd2String(bytes: Byte): String {
    val temp = StringBuffer()
    temp.append((bytes.toInt() and 0xf0 ushr 4).toByte().toInt())
    temp.append((bytes.toInt() and 0x0f).toByte().toInt())
    return temp.toString()
}

fun Byte.bcdToString(): String {
    val temp = StringBuffer()
    temp.append((this.toInt() and 0xf0 ushr 4).toByte().toInt())
    temp.append((this.toInt() and 0x0f).toByte().toInt())
    return temp.toString()
}

fun getNumberFormat(max: Int): NumberFormat {
    val numberFormat = NumberFormat.getNumberInstance(Locale.ENGLISH)
    numberFormat.maximumFractionDigits = max
    numberFormat.isGroupingUsed = false
    return numberFormat
}

fun getData(length: Int, start: Int, value: ByteArray): Int {
    var data = 0
    for (j in 0 until length) {
        data += getValue(value[j + start], j)
    }
    return data
}

fun getCurrentTimeZone(): String {
    val tz = TimeZone.getDefault()
    var strTz = tz.getDisplayName(false, TimeZone.SHORT)
    val _t = TimeZone.getDefault().getOffset(System.currentTimeMillis()) / (3600 * 1000)
    strTz = _t.toString()
    strTz = "GMT$strTz"
    return strTz
}

fun getByteString(b: Byte): String {
    var b = b
    val array = ByteArray(8)
    val stringBuffer = StringBuffer()
    for (i in 0..6) {
        array[i] = (b.toInt() and 1).toByte()
        b = (b.toInt() shr 1).toByte()
        stringBuffer.append(array[i].toString()).append(if (i == 6) "" else "-")
    }
    return stringBuffer.toString()
}

fun getEnabledWeekDaysArray(byte: Byte): BooleanArray {
    return BooleanArray(7).apply {
        var byte = byte
        for (i in 0..6) {
            if ((byte.toInt() and 1) == 1) {
                this[i] = true
            }
            byte = (byte.toInt() shr 1).toByte()
        }
    }
}

fun isJSStepsBasedMS(type: String): Boolean {
    return (type == "RUNNING" ||
            type == "WALKING" ||
            type == "HIKING")
}

fun getCalendarFromDate(date: Date): Calendar {
    return getLocalCalendar().apply { time = date }
}
fun getLocalCalendar(): Calendar {
    return Calendar.getInstance(Locale.ENGLISH)
}


fun Calendar.year(): Int {
    return this.get(Calendar.YEAR)
}

fun Calendar.month(): Int {
    return this.get(Calendar.MONTH) + 1
}

fun Calendar.dayOfTheYear(): Int {
    return this.get(Calendar.DAY_OF_YEAR)
}

fun Calendar.day(): Int {
    return this.get(Calendar.DATE)
}

fun Calendar.dayOfTheWeek(): Int {
    return this.get(Calendar.DAY_OF_WEEK)
}

fun Calendar.hour(): Int {
    return this.get(Calendar.HOUR_OF_DAY)
}

fun Calendar.min(): Int {
    return this.get(Calendar.MINUTE)
}

fun Calendar.seconds(): Int {
    return this.get(Calendar.SECOND)
}

fun Date.toYear(): Int {
    val calendar: Calendar =  getLocalCalendar()
    calendar.time = this
    return calendar.year()
}

fun Date.toMonth(): Int {
    val calendar: Calendar =  getLocalCalendar()
    calendar.time = this
    return calendar.month()
}

fun Date.toDay(): Int {
    val calendar: Calendar =  getLocalCalendar()
    calendar.time = this
    return calendar.day()
}

fun Date.toHour(): Int {
    val calendar: Calendar =  getLocalCalendar()
    calendar.time = this
    return calendar.hour()
}

fun Date.toMin(): Int {
    val calendar: Calendar =  getLocalCalendar()
    calendar.time = this
    return calendar.min()
}

fun Date.toSec(): Int {
    val calendar: Calendar =  getLocalCalendar()
    calendar.time = this
    return calendar.seconds()
}

fun Date.atStartOfDay(): Date {
    val calendar = getLocalCalendar()
    calendar.time = this
    calendar.set(Calendar.HOUR_OF_DAY, 0)
    calendar.set(Calendar.MINUTE, 0)
    calendar.set(Calendar.SECOND, 0)
    calendar.set(Calendar.MILLISECOND, 0)
    return calendar.time
}

fun differenceInMinutes(from: Long, to: Long): Int {
    return (((to - from) / 1000) / 60).toInt()
}

fun differenceInMinutes(from: Date, to: Date): Int {
    return (((to.time - from.time) / 1000) / 60).toInt()
}

@androidx.annotation.Keep
interface CoreSteps {}

data class RJSSteps(
    val date: Date,
    val offset: Int,
    val slotDuration: Int,
    var totalSteps: Long,
    var totalCalories: Long,
    var totalDistance: Long,
    var totalActiveTime: Long,
    val stepsDetails: TreeMap<Long, StepsSlotData> = TreeMap(),
) : CoreSteps
@androidx.annotation.Keep
data class StepsSlotData(
    var mode: SportsMode = SportsMode.NONE,
    var steps: Long = 0L,
    var activeTime: Long = 0L,
    var calories: Long = 0L,
    var distance: Long = 0L,
    var isBandWorn: Boolean = false,
)

enum class SportsMode {
    NONE,
    SILENT,
    MILD,
    MEDIUM_ACTIVE,
    INTENSE;

    companion object {
        fun getReflex3Mode(number: Int): SportsMode {
            return when (number) {
                0 -> SILENT
                1 -> MILD
                16 -> MEDIUM_ACTIVE
                17 -> INTENSE
                else -> SILENT
            }
        }

        fun getReflexHelloMode(number: Int): SportsMode {
            return when (number) {
                0 -> SILENT
                1 -> MILD
                16 -> MEDIUM_ACTIVE
                17 -> INTENSE
                else -> SILENT
            }
        }
    }
}