package com.fastrack.reflex.strainrecoverydemo

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.floor
import kotlin.math.max

/** One finished measurement for the PDF report (the 30 s after warm-up). */
class EcgReport(
    /** Wall time of the first recorded sample (after warm-up). */
    val startTime: Long,
    /** EcgWaveFilter.outputHeartRate(), -100 = none. */
    val heartRate: Int,
    /** Algorithm display output (filteredValue), not raw ADC. */
    val samples: FloatArray,
    val sampleRate: Int
)

/**
 * Implements ECG_Report_PDF_Rules.md.
 * Everything is drawn in millimetres on an A4 landscape page (297 x 210 mm).
 * No user profile exists in this app, so profile fields show "--" and "Age:" is omitted.
 */
object EcgReportPdf {

    private const val PAGE_W_MM = 297f
    private const val PAGE_H_MM = 210f
    private const val PT_PER_MM = 72f / 25.4f

    private const val LEFT = 15f
    private const val RIGHT = 282f
    private const val LEFT_COL_RIGHT = LEFT + 175f
    private const val RIGHT_COL_LEFT = LEFT + 185f

    private const val GRID_TOP = 68f
    private const val ROWS = 3
    private const val SECONDS_PER_ROW = 10
    private const val ROW_H = 30f
    private const val CAL_W = 10f
    private const val PAPER_SPEED = 25f // mm/s
    private const val GAIN = 10f // mm/mV
    private const val GRID_W = CAL_W + SECONDS_PER_ROW * PAPER_SPEED // 260 mm
    private const val GRID_H = ROWS * ROW_H // 90 mm

    /** Device firmware ADC_to_mV_diff. To be confirmed by the algorithm engineer. */
    const val MV_PER_COUNT = 2.4 * 1000 / (126976.0 * 32) / 20.6

    private val TEXT_MAIN = Color.parseColor("#1A1A1A")
    private val TEXT_SUB = Color.parseColor("#777777")
    private val GRID_MINOR = Color.parseColor("#E3E3E3")
    private val GRID_MAJOR = Color.parseColor("#B5B5B5")
    private val GRID_ROW = Color.parseColor("#555555")
    private val WAVE = Color.parseColor("#F05A5A")

    private const val SPACES = "      "

    fun fileName(report: EcgReport): String =
        "ecg_report_${SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date(report.startTime))}.pdf"

    /** Writes the PDF to cache/share/. Call from a background thread. */
    fun write(context: Context, report: EcgReport): File {
        val dir = File(context.cacheDir, "share").apply { mkdirs() }
        val file = File(dir, fileName(report)) // same measurement overwrites the same file
        val doc = PdfDocument()
        try {
            val pageInfo = PdfDocument.PageInfo.Builder(
                Math.round(PAGE_W_MM * PT_PER_MM), Math.round(PAGE_H_MM * PT_PER_MM), 1
            ).create()
            val page = doc.startPage(pageInfo)
            val canvas = page.canvas
            canvas.scale(PT_PER_MM, PT_PER_MM) // draw in mm from here on
            draw(context, canvas, report)
            doc.finishPage(page)
            file.outputStream().use { doc.writeTo(it) }
        } finally {
            doc.close()
        }
        return file
    }

    /** Shared draw function (mm coordinates). */
    fun draw(context: Context, c: Canvas, report: EcgReport) {
        val appName = context.applicationInfo.loadLabel(context.packageManager).toString()
        val appVersion = runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull() ?: "--"

        c.drawColor(Color.WHITE)

        // ---- Header, left column ----
        drawLogo(context, c)
        text(c, "$appName Health Monitoring - ECG Insight", 33f, 18f, 5.0f, TEXT_MAIN)
        text(c, "Name: --${SPACES}Gender: --${SPACES}Height: --${SPACES}Weight: --", 33f, 23.5f, 2.8f, TEXT_SUB)
        // No birthday -> the whole "Age:" item is omitted
        text(c, "Date of Birth: --", 33f, 28.5f, 2.8f, TEXT_SUB)
        line(c, LEFT, 34f, LEFT_COL_RIGHT, 34f, 0.2f, GRID_MAJOR)

        // ---- Header, right column ----
        text(c, "This ECG report is from the $appName ECG Insight feature.", RIGHT_COL_LEFT, 16f, 3.2f, TEXT_MAIN)
        val advice = listOf(
            "We recommend measuring your ECG regularly to keep track of changes in your heart rhythm and better understand your heart health.",
            "If you experience chest tightness, chest pain, palpitations or other obvious discomfort, please seek professional medical care promptly."
        )
        var y = 30f
        for (paragraph in advice) {
            for (l in wrap(paragraph, RIGHT - RIGHT_COL_LEFT, 2.6f)) {
                text(c, l, RIGHT_COL_LEFT, y, 2.6f, TEXT_SUB)
                y += 3.8f
            }
            y += 2.2f
        }

        // ---- Heart rate row ----
        val hrBaseline = GRID_TOP - 5f
        drawHeart(c, RectF(15f, 57.5f, 21f, 63.5f))
        val hrText = if (report.heartRate > 0) report.heartRate.toString() else "--"
        text(c, hrText, 23f, hrBaseline, 6.5f, TEXT_MAIN)
        val unitX = 23f + width(hrText, 6.5f) + 2f
        text(c, "bpm", unitX, hrBaseline, 3.4f, TEXT_SUB)
        text(c, "Average Heart Rate", unitX + width("bpm", 3.4f) + 3f, hrBaseline, 2.6f, TEXT_SUB)
        val measured = "Measured: ${startDateTime(context, report.startTime)} - ${endTime(context, report.startTime + 30_000)}"
        text(c, measured, RIGHT - width(measured, 3.4f), hrBaseline, 3.4f, TEXT_MAIN)

        // ---- ECG grid ----
        val gridRight = LEFT + GRID_W
        val gridBottom = GRID_TOP + GRID_H
        for (mm in 0..GRID_W.toInt()) {
            val major = mm % 5 == 0
            line(c, LEFT + mm, GRID_TOP, LEFT + mm, gridBottom, if (major) 0.18f else 0.08f, if (major) GRID_MAJOR else GRID_MINOR)
        }
        for (mm in 0..GRID_H.toInt()) {
            val major = mm % 5 == 0
            line(c, LEFT, GRID_TOP + mm, gridRight, GRID_TOP + mm, if (major) 0.18f else 0.08f, if (major) GRID_MAJOR else GRID_MINOR)
        }
        for (r in 0..ROWS) line(c, LEFT, GRID_TOP + r * ROW_H, gridRight, GRID_TOP + r * ROW_H, 0.35f, GRID_ROW)
        c.drawRect(LEFT, GRID_TOP, gridRight, gridBottom, stroke(0.35f, GRID_ROW))

        // ---- Waveform rows ----
        val mvPerCount = mvPerCountFor(report.samples)
        val isFallback = mvPerCount != MV_PER_COUNT
        val mmPerCount = (mvPerCount * GAIN).toFloat()
        val mmPerSample = PAPER_SPEED / report.sampleRate
        val perRow = SECONDS_PER_ROW * report.sampleRate
        val wave = stroke(0.25f, WAVE).apply { strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.ROUND }
        for (r in 0 until ROWS) {
            val start = r * perRow
            val end = minOf((r + 1) * perRow, report.samples.size)
            if (start >= end) continue
            val rowTop = GRID_TOP + r * ROW_H
            val base = rowTop + ROW_H / 2
            val rowSamples = report.samples.copyOfRange(start, end)
            val valid = rowSamples.filter { !it.isNaN() }.sorted()
            val center = if (valid.isEmpty()) 0f else valid[valid.size / 2]
            val path = Path()
            var started = false
            for (i in start until end) {
                val x = LEFT + CAL_W + (i - start) * mmPerSample
                if (x > gridRight) break
                val v = report.samples[i]
                if (v.isNaN()) {
                    started = false
                    continue
                }
                val py = base - (v - center) * mmPerCount
                if (started) path.lineTo(x, py) else path.moveTo(x, py)
                started = true
            }
            c.save()
            c.clipRect(LEFT, rowTop, gridRight, rowTop + ROW_H)
            c.drawPath(path, wave)
            c.restore()

            // 1 mV calibration pulse, row 0 only, physical scale only
            if (r == 0 && !isFallback) {
                val cal = Path().apply {
                    moveTo(16f, base); lineTo(17f, base); lineTo(17f, base - 10f)
                    lineTo(22f, base - 10f); lineTo(22f, base); lineTo(24f, base)
                }
                c.drawPath(cal, wave)
            }
        }

        // ---- Footer ----
        val footY = GRID_TOP + GRID_H + 7f
        text(c, "25 mm/s, 10 mm/mV, ${report.sampleRate}Hz $appName v$appVersion", LEFT, footY, 2.8f, TEXT_SUB)
        text(
            c,
            "The waveform generated by this measurement is similar to a Lead I ECG signal and is for health reference only. For more information, please refer to the user guide.",
            LEFT, footY + 5f, 2.8f, TEXT_SUB
        )
    }

    // ---------- amplitude scale (section 4) ----------

    fun robustPeakToPeak(samples: FloatArray): Float {
        val valid = samples.filter { !it.isNaN() }.sorted()
        if (valid.size < 10) return 0f
        val lo = valid[floor(valid.size * 0.01).toInt()]
        val hi = valid[floor((valid.size - 1) * 0.99).toInt()]
        return max(hi - lo, 0f)
    }

    fun mvPerCountFor(samples: FloatArray): Double {
        val pp = robustPeakToPeak(samples)
        if (pp <= 0f) return MV_PER_COUNT
        if (pp * MV_PER_COUNT > 5.0) return 2.0 / pp // fallback: p1-p99 = 2 mV
        return MV_PER_COUNT
    }

    // ---------- text helpers (10x layout workaround, section 8) ----------

    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { isSubpixelText = true }

    private fun text(c: Canvas, s: String, x: Float, baseline: Float, sizeMm: Float, color: Int) {
        textPaint.textSize = sizeMm * 10f
        textPaint.color = color
        c.save()
        c.translate(x, baseline)
        c.scale(0.1f, 0.1f)
        c.drawText(s, 0f, 0f, textPaint)
        c.restore()
    }

    private fun width(s: String, sizeMm: Float): Float {
        textPaint.textSize = sizeMm * 10f
        return textPaint.measureText(s) / 10f
    }

    private fun wrap(paragraph: String, maxWidth: Float, sizeMm: Float): List<String> {
        val lines = mutableListOf<String>()
        var current = ""
        for (word in paragraph.split(" ")) {
            val candidate = if (current.isEmpty()) word else "$current $word"
            if (current.isNotEmpty() && width(candidate, sizeMm) > maxWidth) {
                lines += current
                current = word
            } else {
                current = candidate
            }
        }
        if (current.isNotEmpty()) lines += current
        return lines
    }

    // ---------- shapes ----------

    private fun stroke(widthMm: Float, color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = widthMm
        this.color = color
    }

    private fun line(c: Canvas, x1: Float, y1: Float, x2: Float, y2: Float, w: Float, color: Int) =
        c.drawLine(x1, y1, x2, y2, stroke(w, color))

    /** App launcher icon rendered at 256 px, drawn into 14 x 14 mm. */
    private fun drawLogo(context: Context, c: Canvas) {
        val icon = runCatching { context.applicationInfo.loadIcon(context.packageManager) }.getOrNull() ?: return
        val bmp = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888)
        Canvas(bmp).also { icon.setBounds(0, 0, 256, 256); icon.draw(it) }
        c.drawBitmap(bmp, null, RectF(15f, 12f, 29f, 26f), Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        bmp.recycle()
    }

    /** No heart bitmap in this project, so a filled heart shape is drawn instead. */
    private fun drawHeart(c: Canvas, r: RectF) {
        val w = r.width()
        val h = r.height()
        val p = Path().apply {
            moveTo(r.left + w / 2, r.top + h * 0.95f)
            cubicTo(r.left - w * 0.05f, r.top + h * 0.55f, r.left + w * 0.05f, r.top, r.left + w / 2, r.top + h * 0.28f)
            cubicTo(r.right - w * 0.05f, r.top, r.right + w * 0.05f, r.top + h * 0.55f, r.left + w / 2, r.top + h * 0.95f)
            close()
        }
        c.drawPath(p, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = WAVE; style = Paint.Style.FILL })
    }

    // ---------- dates (section 5) ----------

    private fun is24h(context: Context) = android.text.format.DateFormat.is24HourFormat(context)

    private fun startDateTime(context: Context, t: Long): String =
        SimpleDateFormat(if (is24h(context)) "MMM d, yyyy, HH:mm:ss" else "MMM d, yyyy, h:mm:ss a", Locale.US).format(Date(t))

    private fun endTime(context: Context, t: Long): String =
        SimpleDateFormat(if (is24h(context)) "HH:mm:ss" else "h:mm:ss a", Locale.US).format(Date(t))
}
