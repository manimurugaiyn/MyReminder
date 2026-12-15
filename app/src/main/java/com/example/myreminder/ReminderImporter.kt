package com.example.myreminder

import android.content.Context
import android.net.Uri
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.util.Calendar
import java.util.Locale
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine

data class ImportedReminderCandidate(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val triggerTimeMillis: Long? = null,
    val isSelected: Boolean = true
)

object ReminderImporter {

    fun parseVoiceInput(rawText: String): Pair<String, Long?> {
        val cleaned = rawText.trim()
        if (cleaned.isBlank()) return "" to null

        val lower = cleaned.lowercase(Locale.getDefault())
        val cal = Calendar.getInstance().apply {
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        var hasDetectedTime = false
        var titleCandidate = cleaned

        val inRegex = Regex("\\bin\\s+(\\d+)\\s+(minute|minutes|min|mins|hour|hours|hr|hrs)\\b")
        inRegex.find(lower)?.let { match ->
            val amount = match.groupValues[1].toIntOrNull() ?: 0
            val unit = match.groupValues[2]
            if (amount > 0) {
                if (unit.startsWith("hour") || unit.startsWith("hr")) {
                    cal.add(Calendar.HOUR_OF_DAY, amount)
                } else {
                    cal.add(Calendar.MINUTE, amount)
                }
                hasDetectedTime = true
                titleCandidate = titleCandidate.replace(match.value, "", ignoreCase = true)
            }
        }

        if (lower.contains("tomorrow")) {
            cal.add(Calendar.DAY_OF_YEAR, 1)
            hasDetectedTime = true
            titleCandidate = titleCandidate.replace(Regex("\\btomorrow\\b", RegexOption.IGNORE_CASE), "")
        } else if (lower.contains("tonight")) {
            cal.set(Calendar.HOUR_OF_DAY, 20)
            cal.set(Calendar.MINUTE, 0)
            hasDetectedTime = true
            titleCandidate = titleCandidate.replace(Regex("\\btonight\\b", RegexOption.IGNORE_CASE), "")
        } else if (lower.contains("today")) {
            hasDetectedTime = true
            titleCandidate = titleCandidate.replace(Regex("\\btoday\\b", RegexOption.IGNORE_CASE), "")
        }

        val timeRegex = Regex("\\b(?:at\\s+)?(\\d{1,2})(?::(\\d{2}))?\\s*(a\\.?m\\.?|p\\.?m\\.?)\\b")
        timeRegex.find(lower)?.let { match ->
            var hour = match.groupValues[1].toIntOrNull() ?: 9
            val minute = match.groupValues[2].toIntOrNull() ?: 0
            val ampm = match.groupValues[3].replace(".", "")

            if (ampm == "pm" && hour in 1..11) hour += 12
            if (ampm == "am" && hour == 12) hour = 0

            cal.set(Calendar.HOUR_OF_DAY, hour.coerceIn(0, 23))
            cal.set(Calendar.MINUTE, minute.coerceIn(0, 59))
            if (!lower.contains("tomorrow") && !lower.contains("today") && cal.timeInMillis <= System.currentTimeMillis()) {
                cal.add(Calendar.DAY_OF_YEAR, 1)
            }
            hasDetectedTime = true
            titleCandidate = titleCandidate.replace(match.value, "", ignoreCase = true)
        }

        val finalTitle = titleCandidate
            .replace(Regex("\\s+"), " ")
            .trim()
            .replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.getDefault()) else it.toString() }
            .ifBlank { cleaned }

        return finalTitle to (if (hasDetectedTime) cal.timeInMillis else null)
    }

    suspend fun extractRemindersFromScreenshots(
        context: Context,
        uris: List<Uri>
    ): List<ImportedReminderCandidate> {
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        val candidates = mutableListOf<ImportedReminderCandidate>()
        val seenTitles = mutableSetOf<String>()

        for (uri in uris) {
            val rawText = recognizeTextFromUri(context, recognizer, uri)
            val lines = rawText.lines()
                .map { it.trim() }
                .filter { isLikelyReminderLine(it) }

            for (line in lines) {
                val (parsedTitle, parsedTime) = parseVoiceInput(line)
                val key = parsedTitle.lowercase(Locale.getDefault())
                if (parsedTitle.length >= 2 && seenTitles.add(key)) {
                    candidates.add(
                        ImportedReminderCandidate(
                            title = parsedTitle,
                            triggerTimeMillis = parsedTime,
                            isSelected = true
                        )
                    )
                }
            }
        }
        return candidates
    }

    private suspend fun recognizeTextFromUri(
        context: Context,
        recognizer: com.google.mlkit.vision.text.TextRecognizer,
        uri: Uri
    ): String = suspendCoroutine { continuation ->
        try {
            val image = InputImage.fromFilePath(context, uri)
            recognizer.process(image)
                .addOnSuccessListener { visionText ->
                    continuation.resume(visionText.text ?: "")
                }
                .addOnFailureListener {
                    continuation.resume("")
                }
        } catch (e: Exception) {
            continuation.resume("")
        }
    }

    private fun isLikelyReminderLine(line: String): Boolean {
        if (line.length < 3 || line.length > 140) return false
        val lower = line.lowercase(Locale.getDefault())

        val noiseExact = setOf(
            "reminders", "my reminders", "today", "scheduled", "all", "completed",
            "flagged", "search", "edit", "done", "cancel", "save", "add reminder",
            "new reminder", "no reminders", "earlier", "upcoming", "overdue"
        )
        if (lower in noiseExact) return false

        if (Regex("^\\d{1,2}:\\d{2}(\\s*[ap]m)?$").matches(lower)) return false
        if (Regex("^\\d{1,3}%$").matches(lower)) return false
        if (Regex("^[\\W\\d_]+$").matches(lower)) return false

        return true
    }
}
