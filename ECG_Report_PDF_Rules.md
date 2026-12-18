# ECG Report PDF – Generation Rules

Source of truth: JCVitalPro 3.0 Android code
(`feature/ecg/report/EcgReportPdf.kt`, `EcgReportExporter.kt`, `core/health/ecg/EcgScale.kt`).
All values below are taken from that code. Platform-neutral: any 2D canvas / PDF API works.

---

## 1. Input data

| Field | Type | Notes |
| --- | --- | --- |
| `date` | string `yyyy.MM.dd HH:mm:ss` | Start time of the 30 s recording (after the 8 s warm-up). |
| `heartRate` | int (bpm) | Whole-recording heart rate from the algorithm (`hrResultOutput()`). |
| `samples` | float[] | 30 s of **algorithm display output** (`displayProcess`), not raw ADC. 7500 points. Already baseline-removed (oscillates around 0). May contain `NaN`. |
| `sampleRate` | int | 250 Hz. |
| User profile | nickname, gender (`male` / `female` / `other`), height, weight, birthday (`yyyy-MM-dd`) | Any field may be missing. |
| App version | string | e.g. `3.0.1`. |

---

## 2. Page

- One page, **A4 landscape: 297 × 210 mm**.
- Draw everything in **millimetre coordinates**. Convert to PDF points with `1 mm = 72 / 25.4 pt`
  (page size = 842 × 595 pt, rounded). This keeps 25 mm/s and 10 mm/mV physically exact when printed at 100 %.
- Background: white.
- Margin: 15 mm left and right. So `left = 15`, `right = 282`.
- Two top columns: left column ends at `leftColRight = left + 175 = 190`; right column starts at `rightColLeft = left + 185 = 200`.
- All text `y` values below are **baselines**. Font size is given in mm (1 mm ≈ 2.835 pt). Font: system default sans-serif, regular.

### Colors

| Name | Hex | Use |
| --- | --- | --- |
| TEXT_MAIN | `#1A1A1A` | Title, source line, heart rate, measured line |
| TEXT_SUB | `#777777` | Profile lines, advice, units, footer |
| GRID_MINOR | `#E3E3E3` | 1 mm grid lines |
| GRID_MAJOR | `#B5B5B5` | 5 mm grid lines, header separator |
| GRID_ROW | `#555555` | Row separators and grid outer border |
| WAVE | `#F05A5A` | Waveform and 1 mV calibration pulse |

---

## 3. Layout (all in mm)

### 3.1 Header, left column

| Element | Position | Style |
| --- | --- | --- |
| App icon (logo) | rect x 15–29, y 12–26 (14 × 14 mm) | Bitmap, filtered. Use the app launcher icon (rendered at 256 px). |
| Title | x 33, baseline 18 | 5.0 mm, TEXT_MAIN |
| Profile line 1 | x 33, baseline 23.5 | 2.8 mm, TEXT_SUB |
| Profile line 2 | x 33, baseline 28.5 | 2.8 mm, TEXT_SUB |
| Separator line | from (15, 34) to (190, 34) | stroke 0.2 mm, GRID_MAJOR |

### 3.2 Header, right column

| Element | Position | Style |
| --- | --- | --- |
| Source line | x 200, baseline 16 | 3.2 mm, TEXT_MAIN, single line |
| Advice paragraphs | x 200, first baseline 30 | 2.6 mm, TEXT_SUB |

Advice wrapping:
- Max width = `right - rightColLeft = 82 mm`.
- Greedy word wrap, split on spaces.
- Line step 3.8 mm. After each paragraph add an extra 2.2 mm.

### 3.3 Heart rate row

`hrBaseline = GRID_TOP - 5 = 63`

| Element | Position | Style |
| --- | --- | --- |
| Heart icon | rect x 15–21, y 57.5–63.5 (6 × 6 mm) | Bitmap |
| Heart rate number | x 23, baseline 63 | 6.5 mm, TEXT_MAIN |
| Unit `bpm` | x = 23 + width(number) + 2 | 3.4 mm, TEXT_SUB |
| Label `Average Heart Rate` | x = unit x + width(unit) + 3 | 2.6 mm, TEXT_SUB |
| Measured line | **right-aligned** at x 282, baseline 63 | 3.4 mm, TEXT_MAIN |

### 3.4 ECG grid

| Constant | Value |
| --- | --- |
| `GRID_TOP` | 68 mm |
| Rows | 3 |
| Seconds per row | 10 |
| Row height | 30 mm |
| Calibration area width | 10 mm (left side of each row) |
| Grid width | 10 + 10 s × 25 mm/s = **260 mm** (x 15–275) |
| Grid height | 3 × 30 = **90 mm** (y 68–158) |

Draw in this order:
1. Vertical lines at every 1 mm from x = 15 to 275: stroke 0.18 mm GRID_MAJOR when `mm % 5 == 0`, else 0.08 mm GRID_MINOR.
2. Horizontal lines at every 1 mm from y = 68 to 158, same rule.
3. Row separators at y = 68, 98, 128, 158: stroke 0.35 mm GRID_ROW.
4. Outer rectangle (15, 68)–(275, 158): stroke 0.35 mm GRID_ROW.

### 3.5 Waveform rows

Row `r` (0, 1, 2):
- `rowTop = 68 + r × 30`; `baseline = rowTop + 15` (row centre: 83, 113, 143).
- Samples `[r × 2500, (r + 1) × 2500)` (10 s × 250 Hz). Skip the row if empty.
- Waveform starts at `x = left + 10 = 25` (after the calibration area).
- Horizontal: `mmPerSample = 25 / sampleRate = 0.1 mm`.
- Vertical centre: `center = median(row samples, NaN excluded)`; 0 if none.
- Vertical scale: `mmPerCount = mvPerCount × 10` (10 mm/mV; `mvPerCount` from section 4).
- Point i: `x = 25 + (i - start) × 0.1`, `y = baseline - (sample[i] - center) × mmPerCount`.
- Stop if `x > 275`.
- Connect points with one polyline: stroke 0.25 mm, WAVE, round joins.
- **Clip** to the row rectangle (15, rowTop)–(275, rowTop + 30). Anything above or below the row is cut off.

1 mV calibration pulse (row 0 only, and only when the physical scale is used, see section 4):

```
(16, base) → (17, base) → (17, base - 10) → (22, base - 10) → (22, base) → (24, base)
```

Same stroke as the waveform (0.25 mm, WAVE). `base` = row 0 baseline (83).

### 3.6 Footer

`footY = GRID_TOP + 90 + 7 = 165`

| Element | Position | Style |
| --- | --- | --- |
| Spec line | x 15, baseline 165 | 2.8 mm, TEXT_SUB |
| Lead note | x 15, baseline 170 | 2.8 mm, TEXT_SUB, single line |

---

## 4. Amplitude scale (counts → mV)

Physical coefficient (device firmware `ADC_to_mV_diff`):

```
MV_PER_COUNT = 2.4 × 1000 / (126976 × 32) / 20.6   ≈ 2.867e-5 mV per count
                                                   (1 mV ≈ 34880 counts)
```

`20.6` is the analog front-end gain `ECG_GAIN`. Final value to be confirmed by the algorithm engineer.

Legacy-data fallback (computed once over **all 30 s** of samples):

```
robustPeakToPeak(samples):
    valid = samples without NaN, sorted ascending
    if valid.size < 10: return 0
    lo = valid[floor(valid.size × 0.01)]
    hi = valid[floor((valid.size - 1) × 0.99)]
    return max(hi - lo, 0)

mvPerCountFor(samples):
    pp = robustPeakToPeak(samples)
    if pp <= 0: return MV_PER_COUNT
    if pp × MV_PER_COUNT > 5.0 mV: return 2.0 / pp      // fallback: scale p1–p99 to 2 mV (20 mm)
    return MV_PER_COUNT                                 // physical scale

isFallback = (mvPerCount != MV_PER_COUNT)
```

- Normal data: strict 10 mm/mV, draw the calibration pulse.
- Fallback (old data stored with a different unit/gain): auto-scale, **do not** draw the calibration pulse.

Paper constants: paper speed 25 mm/s, gain 10 mm/mV.

---

## 5. Text content (English)

Replace the brand name `JCVitalPro` with the target app's name if needed.

| Item | Template |
| --- | --- |
| Title | `JCVitalPro Health Monitoring - ECG Insight` |
| Profile line 1 | `Name: {name}` + 6 spaces + `Gender: {gender}` + 6 spaces + `Height: {height}` + 6 spaces + `Weight: {weight}` |
| Profile line 2 | `Date of Birth: {birthday}` + 6 spaces + `Age: {age}` |
| Source line | `This ECG report is from the JCVitalPro ECG Insight feature.` |
| Advice 1 | `We recommend measuring your ECG regularly to keep track of changes in your heart rhythm and better understand your heart health.` |
| Advice 2 | `If you experience chest tightness, chest pain, palpitations or other obvious discomfort, please seek professional medical care promptly.` |
| Heart rate | `{heartRate}` (integer) |
| Unit | `bpm` |
| Label | `Average Heart Rate` |
| Measured line | `Measured: {startDateTime} - {endTime}` |
| Spec line | `25 mm/s, 10 mm/mV, 250Hz JCVitalPro v{appVersion}` |
| Lead note | `The waveform generated by this measurement is similar to a Lead I ECG signal and is for health reference only. For more information, please refer to the user guide.` |

Field rules:
- Missing value → placeholder `--` (name, gender, height, weight, birthday).
- Gender: `male` → `Man`, `female` → `Woman`, `other` → `Other`; any other non-blank value is shown as-is.
- Height / weight: only if > 0. Use the user's unit preference (cm or ft/in; kg or lb). Weight has 0 decimals.
- Birthday: localized date, e.g. `Jan 1, 1990`.
- Age: full years between birthday and today. If the birthday is missing or unparseable, **omit the whole `Age:` item** (no placeholder).
- `startDateTime`: localized date + time with seconds, e.g. `Feb 3, 2026, 2:36:23 PM` (12 h / 24 h follows the user setting).
- `endTime`: `date + 30 s`, time only with seconds, e.g. `2:36:53 PM`. If `date` can't be parsed, use `date` unchanged.

---

## 6. Output file

- File name: `ecg_report_{yyyyMMdd}_{HHmmss}.pdf`, built from `date`
  (`2025.05.17 16:20:20` → `ecg_report_20250517_162020.pdf`).
  Re-exporting the same measurement overwrites the same file.
- Written on a background thread to the app cache (`cache/share/`) and shared with MIME type `application/pdf`.
- Guard against double taps: ignore a new export while one is running.

---

## 7. In-app preview

- Use the **same draw function** as the PDF, rendered to a bitmap at 4 px/mm (≈ 1188 × 840 px), so the preview matches the PDF exactly.
- Re-render only when the record changes.

---

## 8. Implementation notes

- Text at tiny sizes (2–6 units in a mm-scaled canvas) gets broken glyph spacing on Android. Workaround used:
  lay out text at 10× the font size and scale the canvas by 1/10 while drawing it. Text width measurements must be divided by 10.
  Other platforms may not need this.
- The waveform in the PDF is always physical scale (or the 2 mV fallback). The on-screen report chart uses a different, adaptive scale; don't copy that into the PDF.
- The algorithm only computes heart rate. The report contains no rhythm / AF diagnosis.
