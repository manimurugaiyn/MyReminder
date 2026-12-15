package com.example.myreminder

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Calendar
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

data class ImportedReminderCandidate(
    val title: String,
    val triggerTimeMillis: Long? = null,
    val repeatRule: RepeatRule = RepeatRule(unit = RepeatUnit.NONE),
    val isSelected: Boolean = true
)

object ReminderImporter {

    private data class OcrRow(
        val text: String,
        val top: Int,
        val bottom: Int,
        val left: Int
    ) {
        val height: Int get() = (bottom - top).coerceAtLeast(1)
    }

    private class Draft(
        var title: String,
        var millis: Long?,
        var repeat: RepeatRule?,
        val left: Int,
        var lastBottom: Int,
        var lastHeight: Int
    )

    private class ParsedRow(val title: String, val millis: Long?, val repeat: RepeatRule?)

    fun parseVoiceInput(rawSpokenText: String): ImportedReminderCandidate {
        val cleaned = rawSpokenText.trim()
        if (cleaned.isEmpty()) {
            return ImportedReminderCandidate(title = "")
        }

        val now = Calendar.getInstance()
        var detectedTimeMillis: Long? = null
        var titlePart = cleaned

        val inDurationRegex = Regex(
            """(?i)\b(?:in)\s+(\d+)\s+(minute|minutes|min|mins|hour|hours|hr|hrs)\b"""
        )
        val inMatch = inDurationRegex.find(cleaned)
        if (inMatch != null) {
            val amount = inMatch.groupValues[1].toIntOrNull() ?: 0
            val unitStr = inMatch.groupValues[2].lowercase(Locale.getDefault())
            val cal = Calendar.getInstance()
            if (unitStr.startsWith("min")) {
                cal.add(Calendar.MINUTE, amount)
            } else {
                cal.add(Calendar.HOUR_OF_DAY, amount)
            }
            cal.set(Calendar.SECOND, 0)
            cal.set(Calendar.MILLISECOND, 0)
            detectedTimeMillis = cal.timeInMillis
            titlePart = cleaned.removeRange(inMatch.range).trim()
        }

        val timeRegex = Regex(
            """(?i)\b(?:at\s+)?(\d{1,2})(?::(\d{2}))?\s*(a\.?m\.?|p\.?m\.?)\b"""
        )
        val timeMatch = timeRegex.find(titlePart)
        var parsedHour: Int? = null
        var parsedMinute = 0
        if (timeMatch != null) {
            var hour = timeMatch.groupValues[1].toIntOrNull() ?: 9
            val min = timeMatch.groupValues[2].toIntOrNull() ?: 0
            val amPm = timeMatch.groupValues[3].replace(".", "").lowercase(Locale.getDefault())
            if (amPm == "pm" && hour in 1..11) hour += 12
            if (amPm == "am" && hour == 12) hour = 0
            parsedHour = hour
            parsedMinute = min
            titlePart = titlePart.removeRange(timeMatch.range).trim()
        }

        val dayRegex = Regex("""(?i)\b(today|tomorrow|tonight)\b""")
        val dayMatch = dayRegex.find(titlePart)
        var dayOffset: Int? = null
        if (dayMatch != null) {
            val word = dayMatch.groupValues[1].lowercase(Locale.getDefault())
            dayOffset = if (word == "tomorrow") 1 else 0
            if (word == "tonight" && parsedHour == null) {
                parsedHour = 20
                parsedMinute = 0
            }
            titlePart = titlePart.removeRange(dayMatch.range).trim()
        }

        if (detectedTimeMillis == null && (parsedHour != null || dayOffset != null)) {
            val cal = Calendar.getInstance()
            if (dayOffset != null) {
                cal.add(Calendar.DAY_OF_YEAR, dayOffset)
            }
            cal.set(Calendar.HOUR_OF_DAY, parsedHour ?: 9)
            cal.set(Calendar.MINUTE, parsedMinute)
            cal.set(Calendar.SECOND, 0)
            cal.set(Calendar.MILLISECOND, 0)
            if (dayOffset == null && cal.timeInMillis <= now.timeInMillis) {
                cal.add(Calendar.DAY_OF_YEAR, 1)
            }
            detectedTimeMillis = cal.timeInMillis
        }

        val finalTitle = titlePart
            .replace(Regex("""^(to|about|that)\s+""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s+(at|on|by)\s*$""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s{2,}"""), " ")
            .trim()
            .replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.getDefault()) else it.toString() }

        return ImportedReminderCandidate(
            title = finalTitle.ifBlank { cleaned },
            triggerTimeMillis = detectedTimeMillis,
            repeatRule = RepeatRule(unit = RepeatUnit.NONE)
        )
    }


    // ---------------------------------------------------------------------
    // Screenshot import
    // ---------------------------------------------------------------------

    suspend fun extractRemindersFromScreenshots(
        context: Context,
        imageUris: List<Uri>
    ): List<ImportedReminderCandidate> = withContext(Dispatchers.IO) {
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        val results = mutableListOf<ImportedReminderCandidate>()
        val seen = mutableSetOf<String>()

        try {
            for (uri in imageUris) {
                val bitmap = decodeScaledBitmap(context, uri) ?: continue
                val rawRows = runTiledOcr(recognizer, bitmap)
                if (!bitmap.isRecycled) bitmap.recycle()

                val rows = clusterIntoVisualLines(rawRows)
                for (candidate in buildCandidates(rows)) {
                    val key = dedupeKey(candidate)
                    if (seen.add(key)) results.add(candidate)
                }
            }
        } finally {
            recognizer.close()
        }
        results
    }

    private fun dedupeKey(c: ImportedReminderCandidate): String {
        val norm = c.title.lowercase(Locale.US).filter { it.isLetterOrDigit() }
        val r = c.repeatRule
        return "$norm|${c.triggerTimeMillis}|${r.unit}|${r.interval}|${r.weekDays}"
    }

    private fun decodeScaledBitmap(context: Context, uri: Uri): Bitmap? {
        return try {
            val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, boundsOpts)
            }
            var sampleSize = 1
            while (boundsOpts.outWidth / sampleSize > 1600) {
                sampleSize *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, decodeOpts)
            }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Runs OCR on overlapping horizontal slices. Small screenshots are upscaled slice by slice
     * (small grey date/repeat text is what ML Kit misreads most). All coordinates returned are
     * in the original bitmap's pixel space.
     */
    private fun runTiledOcr(recognizer: TextRecognizer, bitmap: Bitmap): List<OcrRow> {
        val allRows = mutableListOf<OcrRow>()
        val srcW = bitmap.width
        val srcH = bitmap.height
        val scale = (1500f / srcW).coerceIn(1f, 2f)
        val srcSlice = (1600 / scale).toInt()
        val srcOverlap = (220 / scale).toInt()

        var y = 0
        while (y < srcH) {
            val h = min(srcSlice, srcH - y)
            if (h <= 0) break
            val crop = Bitmap.createBitmap(bitmap, 0, y, srcW, h)
            val slice = if (scale > 1.01f) {
                Bitmap.createScaledBitmap(crop, (srcW * scale).toInt(), (h * scale).toInt(), true)
            } else crop
            if (crop !== slice && crop !== bitmap && !crop.isRecycled) crop.recycle()
            try {
                val visionText = Tasks.await(recognizer.process(InputImage.fromBitmap(slice, 0)))
                for (block in visionText.textBlocks) {
                    for (line in block.lines) {
                        val box = line.boundingBox ?: continue
                        val text = line.text.trim()
                        if (text.isEmpty()) continue
                        allRows.add(
                            OcrRow(
                                text = text,
                                top = y + (box.top / scale).toInt(),
                                bottom = y + (box.bottom / scale).toInt(),
                                left = (box.left / scale).toInt()
                            )
                        )
                    }
                }
            } finally {
                if (slice !== bitmap && !slice.isRecycled) slice.recycle()
            }
            if (y + h >= srcH) break
            y += (srcSlice - srcOverlap).coerceAtLeast(200)
        }

        // Remove duplicates produced by the slice overlap.
        val sorted = allRows.sortedWith(compareBy({ it.top }, { it.left }))
        val kept = mutableListOf<OcrRow>()
        for (row in sorted) {
            val rn = row.text.lowercase(Locale.US).filter { it.isLetterOrDigit() }
            val dup = kept.takeLast(14).any { k ->
                val kn = k.text.lowercase(Locale.US).filter { it.isLetterOrDigit() }
                abs(k.top - row.top) <= max(14, row.height / 2) &&
                    (kn == rn || (rn.length >= 4 && kn.length >= 4 && (kn.contains(rn) || rn.contains(kn))))
            }
            if (!dup) kept.add(row)
        }
        return kept
    }

    /** Joins OCR fragments that sit on the same visual line (left to right). */
    private fun clusterIntoVisualLines(rows: List<OcrRow>): List<OcrRow> {
        if (rows.isEmpty()) return emptyList()
        val sorted = rows.sortedBy { it.top }
        val out = mutableListOf<OcrRow>()
        var group = mutableListOf(sorted.first())
        var gTop = sorted.first().top
        var gBottom = sorted.first().bottom

        fun flush() {
            val parts = group.sortedBy { it.left }
            out.add(
                OcrRow(
                    text = parts.joinToString(" ") { it.text },
                    top = gTop,
                    bottom = gBottom,
                    left = parts.minOf { it.left }
                )
            )
        }

        for (i in 1 until sorted.size) {
            val r = sorted[i]
            val cy = (r.top + r.bottom) / 2
            if (cy > gTop && cy < gBottom) {
                group.add(r)
                gTop = min(gTop, r.top)
                gBottom = max(gBottom, r.bottom)
            } else {
                flush()
                group = mutableListOf(r)
                gTop = r.top
                gBottom = r.bottom
            }
        }
        flush()
        return out
    }

    // ---------------------------------------------------------------------
    // Card assembly: title line, then date/time line, then repeat line
    // ---------------------------------------------------------------------

    private fun buildCandidates(rows: List<OcrRow>): List<ImportedReminderCandidate> {
        val out = mutableListOf<ImportedReminderCandidate>()
        var cur: Draft? = null

        fun flush() {
            val d = cur
            if (d != null) {
                val title = d.title.trim()
                if (title.length >= 2) {
                    out.add(
                        ImportedReminderCandidate(
                            title = title,
                            triggerTimeMillis = d.millis,
                            repeatRule = d.repeat ?: RepeatRule(unit = RepeatUnit.NONE)
                        )
                    )
                }
            }
            cur = null
        }

        for (row in rows) {
            if (isNoise(row.text)) {
                flush()
                continue
            }
            val p = parseRow(row.text)
            val d = cur

            if (p.title.isBlank()) {
                // Date / time / repeat only: attach to the card above.
                if (d != null) {
                    if (d.millis == null && p.millis != null) d.millis = p.millis
                    if (d.repeat == null && p.repeat != null) d.repeat = p.repeat
                    d.lastBottom = row.bottom
                }
                continue
            }

            val isContinuation = d != null &&
                d.millis == null && d.repeat == null &&
                p.millis == null && p.repeat == null &&
                (row.top - d.lastBottom) <= (d.lastHeight * 0.8).toInt() &&
                abs(row.left - d.left) <= max(24, d.lastHeight)

            if (isContinuation && d != null) {
                d.title = d.title + " " + p.title
                d.lastBottom = row.bottom
                d.lastHeight = row.height
            } else {
                flush()
                cur = Draft(p.title, p.millis, p.repeat, row.left, row.bottom, row.height)
            }
        }
        flush()
        return out
    }

    private const val DIG = "[0-9OoIl|]"
    private const val MONTH_PAT =
        "Jan(?:uary)?|Feb(?:ruary)?|Mar(?:ch)?|Apr(?:il)?|May|June?|July?|Aug(?:ust)?|Sep(?:t(?:ember)?)?|Oct(?:ober)?|Nov(?:ember)?|Dec(?:ember)?"
    private const val DOW_PAT =
        "Mon(?:day)?|Tue(?:s(?:day)?)?|Wed(?:nesday)?|Thu(?:r(?:s(?:day)?)?)?|Fri(?:day)?|Sat(?:urday)?|Sun(?:day)?"

    // groups: 1 dow, 2 month, 3 day, 4 year, 5 hour, 6 minute, 7 a/p
    private val DATE_REGEX = Regex(
        "(?i)(?<![A-Za-z])(?:($DOW_PAT)\\.?,?\\s+)?($MONTH_PAT)\\.?\\s+($DIG{1,2})(?:st|nd|rd|th)?" +
            "(?:\\s*,?\\s*([0-9OoIlzZ]{4}))?" +
            "(?:\\s*,?\\s*(?:at\\s+)?($DIG{1,2})\\s*[:.]\\s*($DIG{2})\\s*([ap])\\.?\\s*m\\.?)?(?![A-Za-z0-9])"
    )

    // groups: 1 word, 2 hour, 3 minute, 4 a/p
    private val REL_REGEX = Regex(
        "(?i)(?<![A-Za-z])(today|tomorrow|yesterday)" +
            "(?:\\s*,?\\s*($DIG{1,2})\\s*[:.]\\s*($DIG{2})\\s*([ap])\\.?\\s*m\\.?)?(?![A-Za-z0-9])"
    )

    private val TIME_ONLY_REGEX = Regex(
        "(?i)^(?:\\S\\s+)?($DIG{1,2})\\s*[:.]\\s*($DIG{2})\\s*([ap])\\.?\\s*m\\.?\\W*$"
    )

    private val REPEAT_REGEX = Regex(
        "(?i)(?<![A-Za-z])[a-z]very\\s+(?:\\d+\\s+)?(?:minutes?|mins?|hours?|days?|weeks?|months?|years?)\\b"
    )

    private val MONTH_HEADER_REGEX = Regex("(?i)^(?:$MONTH_PAT)\\.?(?:\\s+[0-9OoIlzZ]{4})?$")

    private val NOISE_EXACT = setOf(
        "today", "tomorrow", "yesterday", "next 7 days", "next seven days", "upcoming", "past",
        "later", "this week", "this month", "overdue", "no date", "completed", "scheduled",
        "flagged", "reminders", "search", "edit", "more options", "personal", "work", "shopping"
    )

    private val DAY_ABBR = listOf("sun", "mon", "tue", "wed", "thu", "fri", "sat")
    private val MON_ABBR = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")

    /** Toolbars, section headers ("Today", "Next 7 days", "Jan 2027"), footer bars, stray glyphs. */
    private fun isNoise(raw: String): Boolean {
        val t = raw.replace(Regex("^[^A-Za-z0-9]+"), "").replace(Regex("[^A-Za-z0-9]+$"), "").trim()
        val l = t.lowercase(Locale.US)
        if (l.length <= 1) return true
        if (l.length < 30 && (l.contains("my reminders") || l.contains("all reminders") || l.contains("add reminder"))) return true
        if (l in NOISE_EXACT) return true
        if (MONTH_HEADER_REGEX.matches(t)) return true
        return false
    }

    private fun parseRow(raw: String): ParsedRow {
        var t = raw.replace(Regex("\\s+"), " ").trim()
        var repeat: RepeatRule? = null
        var millis: Long? = null

        // 1) repeat text ("Every week on Mon, Thu"), possibly after OCR icon junk like "G" / "3" / "j"
        val rm = REPEAT_REGEX.find(t)
        if (rm != null) {
            var seg = t.substring(rm.range.first)
            val second = REPEAT_REGEX.find(seg, rm.value.length)
            if (second != null) seg = seg.substring(0, second.range.first)
            repeat = parseRepeat(stripTrailingJunk(seg))
            t = stripTrailingJunk(t.substring(0, rm.range.first).trim())
        }

        // 2) absolute date: "Fri, Dec 18, 3:00 PM" (only if it is the whole row or trails the title)
        for (m in DATE_REGEX.findAll(t).toList().asReversed()) {
            val after = t.substring(m.range.last + 1)
            if (after.any { it.isLetterOrDigit() }) continue
            val before = t.substring(0, m.range.first)
            val whole = before.count { it.isLetterOrDigit() } <= 1
            val strong = m.groupValues[1].isNotEmpty() || m.groupValues[4].isNotEmpty() || m.groupValues[5].isNotEmpty()
            if (!whole && !strong) continue
            val ms = absoluteMillis(m) ?: continue
            millis = ms
            t = before.trim()
            break
        }

        // 3) relative date: "Tomorrow, 8:33 AM"
        if (millis == null) {
            for (m in REL_REGEX.findAll(t).toList().asReversed()) {
                val after = t.substring(m.range.last + 1)
                if (after.any { it.isLetterOrDigit() }) continue
                val before = t.substring(0, m.range.first)
                val whole = before.count { it.isLetterOrDigit() } <= 1
                val hasTime = m.groupValues[2].isNotEmpty()
                if (!whole && !hasTime) continue
                val ms = relativeMillis(m) ?: continue
                millis = ms
                t = before.trim()
                break
            }
        }

        // 4) time only ("2:25 PM", shown under the "Today" header)
        if (millis == null) {
            val tm = TIME_ONLY_REGEX.find(t)
            if (tm != null) {
                val ms = timeOnlyMillis(tm)
                if (ms != null) {
                    millis = ms
                    t = ""
                }
            }
        }

        return ParsedRow(cleanTitle(t), millis, repeat)
    }

    private fun stripTrailingJunk(s: String): String {
        val trimmed = s.trim()
        val idx = trimmed.lastIndexOf(' ')
        if (idx < 0) return trimmed
        val tok = trimmed.substring(idx + 1)
        val junk = tok.length == 1 && !tok[0].isDigit() ||
            (tok.length == 2 && !tok.equals("am", true) && !tok.equals("pm", true) && !tok.all { it.isDigit() })
        return if (junk && tok.none { it.isDigit() }) trimmed.substring(0, idx).trim() else trimmed
    }

    private fun cleanTitle(s: String): String {
        var t = s.trim().trim(',', ';', '-', '\u2013', '\u00B7', '\u2022').trim()
        // leading checkbox / bullet glyph read as a character
        t = t.replace(Regex("^[0OoQ|\u2022\u25CB\u25EF\u25E6<>()\\[\\]]\\s+(?=\\S{2})"), "")
        t = t.replace(Regex("\\s+"), " ").trim()
        // wrapped/tiled text repeated twice: "Wash hood filter Wash hood filter"
        val tokens = t.split(" ")
        if (tokens.size >= 2 && tokens.size % 2 == 0) {
            val half = tokens.size / 2
            if (tokens.subList(0, half).joinToString(" ").equals(tokens.subList(half, tokens.size).joinToString(" "), true)) {
                t = tokens.subList(0, half).joinToString(" ")
            }
        }
        return if (t.count { it.isLetter() } < 2) "" else t
    }

    // ---------------------------------------------------------------------
    // Date helpers (regex based; no SimpleDateFormat prefix-parsing, which turned
    // "Dec 19, 11:00 AM" into the year 0011 and dropped the time)
    // ---------------------------------------------------------------------

    private fun dig(s: String?): Int? {
        if (s.isNullOrEmpty()) return null
        val mapped = s.map {
            when (it) {
                'O', 'o' -> '0'
                'I', 'l', 'i', '|' -> '1'
                'z', 'Z' -> '2'
                else -> it
            }
        }.joinToString("")
        return mapped.toIntOrNull()
    }

    private fun to24(hour: Int, ap: String): Int {
        val pm = ap.equals("p", true)
        return when {
            pm && hour < 12 -> hour + 12
            !pm && hour == 12 -> 0
            else -> hour
        }
    }

    private fun makeCal(y: Int, mon: Int, d: Int, h: Int, mi: Int): Calendar? {
        return try {
            Calendar.getInstance().apply {
                isLenient = false
                clear()
                set(y, mon, d, h, mi, 0)
                set(Calendar.MILLISECOND, 0)
                timeInMillis // validates
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun dowToCalendar(s: String): Int? = when (s.take(3).lowercase(Locale.US)) {
        "sun" -> Calendar.SUNDAY
        "mon" -> Calendar.MONDAY
        "tue" -> Calendar.TUESDAY
        "wed" -> Calendar.WEDNESDAY
        "thu" -> Calendar.THURSDAY
        "fri" -> Calendar.FRIDAY
        "sat" -> Calendar.SATURDAY
        else -> null
    }

    private fun absoluteMillis(m: MatchResult): Long? {
        val monIdx = MON_ABBR.indexOf(m.groupValues[2].take(3).lowercase(Locale.US))
        val day = dig(m.groupValues[3]) ?: return null
        if (monIdx < 0 || day !in 1..31) return null

        var hour = 9
        var minute = 0
        if (m.groupValues[5].isNotEmpty()) {
            val h = dig(m.groupValues[5]) ?: return null
            val mi = dig(m.groupValues[6]) ?: return null
            if (h !in 1..12 || mi !in 0..59) return null
            hour = to24(h, m.groupValues[7])
            minute = mi
        }

        val curYear = Calendar.getInstance().get(Calendar.YEAR)
        val yearVal = dig(m.groupValues[4])
        val year = if (yearVal != null && yearVal in 2000..2100) {
            yearVal
        } else {
            val dow = m.groupValues[1].takeIf { it.isNotEmpty() }?.let { dowToCalendar(it) }
            if (dow != null) {
                listOf(curYear, curYear + 1, curYear - 1, curYear + 2).firstOrNull { y ->
                    makeCal(y, monIdx, day, 0, 0)?.get(Calendar.DAY_OF_WEEK) == dow
                } ?: curYear
            } else curYear
        }
        return makeCal(year, monIdx, day, hour, minute)?.timeInMillis
    }

    private fun relativeMillis(m: MatchResult): Long? {
        val cal = Calendar.getInstance()
        when (m.groupValues[1].lowercase(Locale.US)) {
            "tomorrow" -> cal.add(Calendar.DAY_OF_YEAR, 1)
            "yesterday" -> cal.add(Calendar.DAY_OF_YEAR, -1)
        }
        var hour = 9
        var minute = 0
        if (m.groupValues[2].isNotEmpty()) {
            val h = dig(m.groupValues[2]) ?: return null
            val mi = dig(m.groupValues[3]) ?: return null
            if (h !in 1..12 || mi !in 0..59) return null
            hour = to24(h, m.groupValues[4])
            minute = mi
        }
        cal.set(Calendar.HOUR_OF_DAY, hour)
        cal.set(Calendar.MINUTE, minute)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }

    private fun timeOnlyMillis(m: MatchResult): Long? {
        val h = dig(m.groupValues[1]) ?: return null
        val mi = dig(m.groupValues[2]) ?: return null
        if (h !in 1..12 || mi !in 0..59) return null
        val cal = Calendar.getInstance()
        cal.set(Calendar.HOUR_OF_DAY, to24(h, m.groupValues[3]))
        cal.set(Calendar.MINUTE, mi)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }

    // ---------------------------------------------------------------------
    // Repeat text -> RepeatRule (enabled = true, otherwise the app shows "Does not repeat")
    // ---------------------------------------------------------------------

    private fun parseRepeat(raw: String): RepeatRule? {
        val t = raw.lowercase(Locale.US).replace(Regex("^[a-z]very"), "every").trim()
        val m = Regex("^every\\s+(?:(\\d+)\\s+)?(minute|min|hour|day|week|month|year)s?\\b(.*)$").find(t) ?: return null
        val interval = (m.groupValues[1].toIntOrNull() ?: 1).coerceAtLeast(1)
        val rest = m.groupValues[3]
        val unit = when (m.groupValues[2]) {
            "minute", "min" -> RepeatUnit.MINUTE
            "hour" -> RepeatUnit.HOUR
            "day" -> RepeatUnit.DAY
            "week" -> RepeatUnit.WEEK
            "month" -> RepeatUnit.MONTH
            else -> RepeatUnit.YEAR
        }

        val nthWeekday = Regex("(last|\\d+)(?:st|nd|rd|th)?\\s+(sun|mon|tue|wed|thu|fri|sat)").find(rest)
        var weekDays = emptyList<Int>()
        var monthlyMode = MonthlyMode.DAY_OF_MONTH
        var monthDates = emptyList<Int>()
        var yearlyMode = YearlyMode.DATE_OF_YEAR
        var yearlyMonths = emptyList<Int>()

        when (unit) {
            RepeatUnit.WEEK -> {
                weekDays = Regex("\\b(sun|mon|tue|wed|thu|fri|sat)").findAll(rest)
                    .map { DAY_ABBR.indexOf(it.value) + 1 }.distinct().sorted().toList()
            }
            RepeatUnit.MONTH -> {
                if (nthWeekday != null) {
                    monthlyMode = MonthlyMode.NTH_WEEKDAY
                } else {
                    val nums = Regex("\\b(\\d{1,2})(?:st|nd|rd|th)").findAll(rest)
                        .map { it.groupValues[1].toInt() }.filter { it in 1..31 }.distinct().sorted().toList()
                    if (nums.size > 1) {
                        monthlyMode = MonthlyMode.SPECIFIC_DATES
                        monthDates = nums
                    }
                }
            }
            RepeatUnit.YEAR -> {
                yearlyMonths = Regex("\\b(jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)").findAll(rest)
                    .map { MON_ABBR.indexOf(it.value) + 1 }.distinct().sorted().toList()
                yearlyMode = when {
                    nthWeekday != null -> YearlyMode.NTH_WEEKDAY_OF_MONTH
                    yearlyMonths.size > 1 -> YearlyMode.SPECIFIC_MONTHS
                    else -> YearlyMode.DATE_OF_YEAR
                }
            }
            else -> {}
        }

        return RepeatRule(
            enabled = true,
            interval = interval,
            unit = unit,
            weekDays = weekDays,
            monthlyMode = monthlyMode,
            specificMonthDates = monthDates,
            yearlyMode = yearlyMode,
            yearlyMonths = yearlyMonths
        )
    }
}
