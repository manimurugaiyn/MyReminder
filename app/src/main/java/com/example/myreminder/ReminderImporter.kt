package com.example.myreminder

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import kotlin.math.abs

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

    suspend fun extractRemindersFromScreenshots(
        context: Context,
        imageUris: List<Uri>
    ): List<ImportedReminderCandidate> = withContext(Dispatchers.IO) {
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        val results = mutableListOf<ImportedReminderCandidate>()
        val seenTitles = mutableSetOf<String>()

        try {
            for (uri in imageUris) {
                val bitmap = decodeScaledBitmap(context, uri) ?: continue
                val rawRows = runTiledOcr(recognizer, bitmap)
                if (!bitmap.isRecycled) bitmap.recycle()

                val mergedRows = mergeSameLineRows(rawRows)
                val cards = groupRowsIntoCards(mergedRows)

                for (card in cards) {
                    val candidate = parseCardRows(card) ?: continue
                    val normKey = candidate.title.lowercase(Locale.getDefault())
                    if (seenTitles.add(normKey)) {
                        results.add(candidate)
                    }
                }
            }
        } finally {
            recognizer.close()
        }
        results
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

    private fun runTiledOcr(
        recognizer: com.google.mlkit.vision.text.TextRecognizer,
        bitmap: Bitmap
    ): List<OcrRow> {
        val allRows = mutableListOf<OcrRow>()
        val width = bitmap.width
        val height = bitmap.height
        val sliceHeight = 1600
        val overlap = 220

        var yOffset = 0
        while (yOffset < height) {
            val cropH = (sliceHeight).coerceAtMost(height - yOffset)
            if (cropH <= 0) break
            val slice = Bitmap.createBitmap(bitmap, 0, yOffset, width, cropH)
            try {
                val inputImage = InputImage.fromBitmap(slice, 0)
                val visionText = Tasks.await(recognizer.process(inputImage))
                for (block in visionText.textBlocks) {
                    for (line in block.lines) {
                        val box = line.boundingBox ?: continue
                        val cleanText = line.text.trim()
                        if (cleanText.isNotEmpty()) {
                            allRows.add(
                                OcrRow(
                                    text = cleanText,
                                    top = box.top + yOffset,
                                    bottom = box.bottom + yOffset,
                                    left = box.left
                                )
                            )
                        }
                    }
                }
            } finally {
                if (!slice.isRecycled) slice.recycle()
            }
            if (yOffset + cropH >= height) break
            yOffset += (sliceHeight - overlap)
        }

        val sorted = allRows.sortedWith(compareBy({ it.top }, { it.left }))
        val deduped = mutableListOf<OcrRow>()
        for (row in sorted) {
            val duplicate = deduped.any { existing ->
                abs(existing.top - row.top) < 18 &&
                    existing.text.equals(row.text, ignoreCase = true)
            }
            if (!duplicate) {
                deduped.add(row)
            }
        }
        return deduped
    }

    private fun mergeSameLineRows(rows: List<OcrRow>): List<OcrRow> {
        if (rows.isEmpty()) return emptyList()
        val merged = mutableListOf<OcrRow>()
        var current = rows.first()
        for (i in 1 until rows.size) {
            val next = rows[i]
            val sameVerticalBand = abs(next.top - current.top) <= (current.height * 0.45).toInt().coerceAtLeast(10)
            if (sameVerticalBand) {
                current = current.copy(
                    text = "${current.text} ${next.text}".trim(),
                    top = minOf(current.top, next.top),
                    bottom = maxOf(current.bottom, next.bottom)
                )
            } else {
                merged.add(current)
                current = next
            }
        }
        merged.add(current)
        return merged
    }

    private fun groupRowsIntoCards(rows: List<OcrRow>): List<List<OcrRow>> {
        val filtered = rows.filter { !isUiNoiseLine(it.text) }
        if (filtered.isEmpty()) return emptyList()

        val heights = filtered.map { it.height }.sorted()
        val medianHeight = heights[heights.size / 2].coerceAtLeast(24)
        val cardGapThreshold = (medianHeight * 1.15).toInt()

        val groups = mutableListOf<MutableList<OcrRow>>()
        var currentGroup = mutableListOf(filtered.first())

        for (i in 1 until filtered.size) {
            val prev = filtered[i - 1]
            val curr = filtered[i]
            val gap = curr.top - prev.bottom

            val currIsDateOrMeta = parseDateTimeLine(curr.text) != null || isRepeatOrCategoryLine(curr.text)
            val prevIsDateOrMeta = parseDateTimeLine(prev.text) != null || isRepeatOrCategoryLine(prev.text)

            val startsNewCard = when {
                gap > cardGapThreshold -> true
                !currIsDateOrMeta && prevIsDateOrMeta -> true
                else -> false
            }

            if (startsNewCard) {
                groups.add(currentGroup)
                currentGroup = mutableListOf(curr)
            } else {
                currentGroup.add(curr)
            }
        }
        groups.add(currentGroup)
        return groups
    }

    private fun parseCardRows(card: List<OcrRow>): ImportedReminderCandidate? {
        val titleLines = mutableListOf<String>()
        var triggerMillis: Long? = null
        var repeatRule = RepeatRule(unit = RepeatUnit.NONE)

        for (row in card) {
            val text = cleanBulletPrefix(row.text)
            if (text.isBlank() || isUiNoiseLine(text)) continue

            val parsedDate = parseDateTimeLine(text)
            if (parsedDate != null) {
                if (triggerMillis == null) triggerMillis = parsedDate
                continue
            }

            if (isRepeatOrCategoryLine(text)) {
                val parsedRepeat = parseRepeatLine(text)
                if (parsedRepeat != null) repeatRule = parsedRepeat
                continue
            }

            if (triggerMillis == null && repeatRule.unit == RepeatUnit.NONE) {
                titleLines.add(text)
            }
        }

        val combinedTitle = titleLines.joinToString(" ").trim()
        if (combinedTitle.length < 2) return null
        if (parseDateTimeLine(combinedTitle) != null || isRepeatOrCategoryLine(combinedTitle)) return null

        return ImportedReminderCandidate(
            title = combinedTitle,
            triggerTimeMillis = triggerMillis,
            repeatRule = repeatRule,
            isSelected = true
        )
    }

    private fun cleanBulletPrefix(raw: String): String {
        return raw.replace(Regex("""^[○◯⚪⭕•\-*□☐✓✔]+\s*"""), "").trim()
    }

    private fun isUiNoiseLine(raw: String): Boolean {
        val t = cleanBulletPrefix(raw)
        if (t.length <= 1) return true
        if (Regex("""^\d{1,2}:\d{2}(\s*[AP]M)?$""", RegexOption.IGNORE_CASE).matches(t)) return true
        if (Regex("""^(all reminders|my reminders|today|scheduled|flagged|completed|upcoming|past|add reminder|\+\s*add reminder|search|edit|more options|reminders)$""", RegexOption.IGNORE_CASE).matches(t)) return true
        if (Regex("""^(jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec|january|february|march|april|june|july|august|september|october|november|december)(\s+\d{4})?$""", RegexOption.IGNORE_CASE).matches(t)) return true
        if (Regex("""^\d{1,3}%$""").matches(t)) return true
        return false
    }

    private fun isRepeatOrCategoryLine(raw: String): Boolean {
        val t = cleanBulletPrefix(raw)
        if (t.startsWith("Every ", ignoreCase = true)) return true
        if (t.startsWith("Repeats ", ignoreCase = true)) return true
        if (t.equals("My reminders", ignoreCase = true)) return true
        if (t.equals("Personal", ignoreCase = true)) return true
        if (t.equals("Work", ignoreCase = true)) return true
        if (t.equals("Shopping", ignoreCase = true)) return true
        return false
    }

    private fun parseRepeatLine(raw: String): RepeatRule? {
        val t = cleanBulletPrefix(raw).lowercase(Locale.getDefault())
        if (!t.startsWith("every")) return null
        val intervalMatch = Regex("""every\s+(\d+)""").find(t)
        val interval = intervalMatch?.groupValues?.get(1)?.toIntOrNull() ?: 1
        val unit = when {
            t.contains("year") -> RepeatUnit.YEAR
            t.contains("month") -> RepeatUnit.MONTH
            t.contains("week") -> RepeatUnit.WEEK
            t.contains("day") -> RepeatUnit.DAY
            t.contains("hour") -> RepeatUnit.HOUR
            else -> RepeatUnit.NONE
        }
        return if (unit == RepeatUnit.NONE) {
            RepeatRule(unit = RepeatUnit.NONE)
        } else {
            RepeatRule(interval = interval, unit = unit)
        }
    }

    private fun parseDateTimeLine(raw: String): Long? {
        val t = cleanBulletPrefix(raw)
            .replace("•", ",")
            .replace("·", ",")
            .replace(Regex("""\s+"""), " ")
            .trim()

        val relRegex = Regex("""(?i)^(today|tomorrow|yesterday)(?:,?\s+(\d{1,2}):(\d{2})\s*(AM|PM))?$""")
        val relMatch = relRegex.find(t)
        if (relMatch != null) {
            val dayWord = relMatch.groupValues[1].lowercase(Locale.getDefault())
            val cal = Calendar.getInstance()
            when (dayWord) {
                "tomorrow" -> cal.add(Calendar.DAY_OF_YEAR, 1)
                "yesterday" -> cal.add(Calendar.DAY_OF_YEAR, -1)
            }
            val hourStr = relMatch.groupValues[2]
            if (hourStr.isNotEmpty()) {
                var hour = hourStr.toIntOrNull() ?: 9
                val min = relMatch.groupValues[3].toIntOrNull() ?: 0
                val amPm = relMatch.groupValues[4].uppercase(Locale.getDefault())
                if (amPm == "PM" && hour in 1..11) hour += 12
                if (amPm == "AM" && hour == 12) hour = 0
                cal.set(Calendar.HOUR_OF_DAY, hour)
                cal.set(Calendar.MINUTE, min)
            } else {
                cal.set(Calendar.HOUR_OF_DAY, 9)
                cal.set(Calendar.MINUTE, 0)
            }
            cal.set(Calendar.SECOND, 0)
            cal.set(Calendar.MILLISECOND, 0)
            return cal.timeInMillis
        }

        val withoutDow = t.replace(
            Regex("""^(Mon|Tue|Wed|Thu|Fri|Sat|Sun|Monday|Tuesday|Wednesday|Thursday|Friday|Saturday|Sunday),?\s+""", RegexOption.IGNORE_CASE),
            ""
        ).trim()

        val patternsWithYear = listOf(
            "MMM d, yyyy, h:mm a",
            "MMM d, yyyy h:mm a",
            "MMMM d, yyyy, h:mm a",
            "MMMM d, yyyy h:mm a",
            "MMM d, yyyy",
            "MMMM d, yyyy",
            "M/d/yyyy, h:mm a",
            "M/d/yyyy h:mm a",
            "M/d/yyyy"
        )
        for (pattern in patternsWithYear) {
            try {
                val sdf = SimpleDateFormat(pattern, Locale.US).apply { isLenient = false }
                val date = sdf.parse(withoutDow) ?: continue
                val cal = Calendar.getInstance().apply { time = date }
                if (!pattern.contains("h:mm")) {
                    cal.set(Calendar.HOUR_OF_DAY, 9)
                    cal.set(Calendar.MINUTE, 0)
                }
                cal.set(Calendar.SECOND, 0)
                cal.set(Calendar.MILLISECOND, 0)
                return cal.timeInMillis
            } catch (_: Exception) {
            }
        }

        val patternsWithoutYear = listOf(
            "MMM d, h:mm a",
            "MMM d h:mm a",
            "MMMM d, h:mm a",
            "MMMM d h:mm a",
            "MMM d",
            "MMMM d"
        )
        val currentYear = Calendar.getInstance().get(Calendar.YEAR)
        for (pattern in patternsWithoutYear) {
            try {
                val sdf = SimpleDateFormat(pattern, Locale.US).apply { isLenient = false }
                val date = sdf.parse(withoutDow) ?: continue
                val parsedCal = Calendar.getInstance().apply { time = date }
                val resultCal = Calendar.getInstance().apply {
                    set(Calendar.YEAR, currentYear)
                    set(Calendar.MONTH, parsedCal.get(Calendar.MONTH))
                    set(Calendar.DAY_OF_MONTH, parsedCal.get(Calendar.DAY_OF_MONTH))
                    if (pattern.contains("h:mm")) {
                        set(Calendar.HOUR_OF_DAY, parsedCal.get(Calendar.HOUR_OF_DAY))
                        set(Calendar.MINUTE, parsedCal.get(Calendar.MINUTE))
                    } else {
                        set(Calendar.HOUR_OF_DAY, 9)
                        set(Calendar.MINUTE, 0)
                    }
                    set(Calendar.SECOND, 0)
                    set(Calendar.MILLISECOND, 0)
                }
                return resultCal.timeInMillis
            } catch (_: Exception) {
            }
        }

        return null
    }
}
