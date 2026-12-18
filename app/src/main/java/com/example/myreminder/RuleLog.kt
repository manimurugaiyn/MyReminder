package com.example.myreminder

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Records what notification rules did with each notification they looked at, so a rule that
 * does not fire can be understood. Stored as JSON in the app's private files folder.
 */
object RuleLog {
    const val CREATED = "CREATED"
    const val NOT_MATCHED = "NOT_MATCHED"
    const val SKIPPED_DUPLICATE = "SKIPPED_DUPLICATE"
    const val ERROR = "ERROR"
    const val SKIPPED_UPDATE = "SKIPPED_UPDATE"
    const val SKIPPED_SUMMARY = "SKIPPED_SUMMARY"

    data class Entry(
        val timeMillis: Long,
        val ruleName: String,
        val packageName: String,
        val notificationTitle: String,
        val result: String,
        val detail: String,
        val reminderId: Long = 0L,
        val sourceInfo: String = ""
    )

    private const val FILE_NAME = "rule_activity_log.json"
    private const val MAX_ENTRIES = 300
    private val lock = Any()

    fun resultLabel(result: String): String = when (result) {
        CREATED -> "Created a reminder"
        NOT_MATCHED -> "Did not match"
        SKIPPED_DUPLICATE -> "Skipped (already fired recently)"
        SKIPPED_UPDATE -> "Skipped (same notification updated)"
        SKIPPED_SUMMARY -> "Skipped (group summary)"
        ERROR -> "Error"
        else -> result
    }

    private fun file(context: Context) =
        java.io.File(context.applicationContext.filesDir, FILE_NAME)

    private fun readAll(context: Context): MutableList<Entry> {
        val f = file(context)
        if (!f.exists()) return mutableListOf()
        return try {
            val arr = JSONArray(f.readText())
            val out = mutableListOf<Entry>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                out.add(
                    Entry(
                        timeMillis = o.optLong("t"),
                        ruleName = o.optString("rule", ""),
                        packageName = o.optString("pkg", ""),
                        notificationTitle = o.optString("title", ""),
                        result = o.optString("result", ""),
                        detail = o.optString("detail", ""),
                        reminderId = o.optLong("rid", 0L),
                        sourceInfo = o.optString("src", "")
                    )
                )
            }
            out
        } catch (_: Exception) {
            mutableListOf()
        }
    }

    private fun writeAll(context: Context, list: List<Entry>) {
        try {
            val arr = JSONArray()
            list.forEach { e ->
                arr.put(
                    JSONObject().apply {
                        put("t", e.timeMillis)
                        put("rule", e.ruleName)
                        put("pkg", e.packageName)
                        put("title", e.notificationTitle)
                        put("result", e.result)
                        put("detail", e.detail)
                        if (e.reminderId > 0L) put("rid", e.reminderId)
                        if (e.sourceInfo.isNotEmpty()) put("src", e.sourceInfo)
                    }
                )
            }
            file(context).writeText(arr.toString())
        } catch (_: Exception) {
        }
    }

    fun record(
        context: Context,
        ruleName: String,
        packageName: String,
        notificationTitle: String,
        result: String,
        detail: String,
        reminderId: Long = 0L,
        sourceInfo: String = ""
    ) {
        try {
            synchronized(lock) {
                val list = readAll(context)
                list.add(
                    Entry(
                        timeMillis = System.currentTimeMillis(),
                        ruleName = ruleName.ifBlank { "(unnamed rule)" },
                        packageName = packageName,
                        notificationTitle = notificationTitle.take(80),
                        result = result,
                        detail = detail.take(160),
                        reminderId = reminderId,
                        sourceInfo = sourceInfo.take(400)
                    )
                )
                val days = AlertPreferences.getLogRetentionDays(context)
                if (days > 0) {
                    val cutoff = System.currentTimeMillis() - days * 86_400_000L
                    list.removeAll { it.timeMillis < cutoff }
                }
                while (list.size > MAX_ENTRIES) list.removeAt(0)
                writeAll(context, list)
            }
        } catch (_: Exception) {
        }
    }

    /** Newest first. */
    fun getAll(context: Context): List<Entry> = synchronized(lock) {
        readAll(context).sortedByDescending { it.timeMillis }
    }

    fun clear(context: Context) {
        synchronized(lock) {
            try {
                file(context).delete()
            } catch (_: Exception) {
            }
        }
    }
}
