package com.example.myreminder

import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.TypeConverter
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.UUID

@Entity(tableName = "categories")
data class CategoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val colorHex: Long,
    val iconType: String = "BELL",
    val isShared: Boolean = false
)

@Entity(tableName = "reminders")
data class ReminderEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val checklistJson: String = "[]",
    val imageUri: String? = null,
    val triggerTimeMillis: Long? = null,
    val isAllDay: Boolean = false,
    val repeatRuleJson: String = "{}",
    val placeName: String? = null,
    val alertStrength: String = AlertStrength.MEDIUM.name,
    val categoryId: Long = 1L,
    val isStarred: Boolean = false,
    val isCompleted: Boolean = false,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val lastModifiedMillis: Long = System.currentTimeMillis()
)

data class ChecklistItem(
    val id: String = UUID.randomUUID().toString(),
    val text: String,
    val isChecked: Boolean = false
)

enum class AlertStrength(val label: String, val description: String) {
    LIGHT("Light", "Notification and short sound"),
    MEDIUM("Medium", "Full-screen alert and short sound"),
    STRONG("Strong", "Full-screen alert and long sound");

    companion object {
        fun fromName(name: String?): AlertStrength {
            return entries.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: MEDIUM
        }
    }
}

enum class RepeatUnit(val label: String, val plural: String) {
    NONE("Don't repeat", "Don't repeat"),
    MINUTE("minute", "minutes"),
    HOUR("hour", "hours"),
    DAY("day", "days"),
    WEEK("week", "weeks"),
    MONTH("month", "months"),
    YEAR("year", "years")
}

enum class MonthlyMode {
    ON_DAY_OF_MONTH,
    ON_NTH_WEEKDAY,
    SPECIFIC_DATES
}

enum class RepeatDurationType {
    FOREVER,
    COUNT,
    UNTIL_DATE
}

data class RepeatRule(
    val unit: RepeatUnit = RepeatUnit.NONE,
    val interval: Int = 1,
    val monthlyMode: MonthlyMode = MonthlyMode.ON_DAY_OF_MONTH,
    val selectedMonthDays: List<Int> = emptyList(),
    val durationType: RepeatDurationType = RepeatDurationType.FOREVER,
    val repeatCount: Int = 5,
    val repeatUntilMillis: Long? = null,
    val completedOccurrences: Int = 0
) {
    fun getSummaryText(baseTimeMillis: Long?): String {
        if (unit == RepeatUnit.NONE) return "Don't repeat"
        val unitText = if (interval == 1) unit.label else "$interval ${unit.plural}"
        val base = "Every $unitText"
        val cal = Calendar.getInstance().apply {
            timeInMillis = baseTimeMillis ?: System.currentTimeMillis()
        }
        val detail = when (unit) {
            RepeatUnit.MONTH -> when (monthlyMode) {
                MonthlyMode.ON_DAY_OF_MONTH -> " (on the ${ordinal(cal.get(Calendar.DAY_OF_MONTH))})"
                MonthlyMode.ON_NTH_WEEKDAY -> {
                    val nth = ordinal(cal.get(Calendar.DAY_OF_WEEK_IN_MONTH))
                    val dayName = SimpleDateFormat("EEEE", Locale.getDefault()).format(cal.time)
                    " (on the $nth $dayName)"
                }
                MonthlyMode.SPECIFIC_DATES -> {
                    if (selectedMonthDays.isEmpty()) ""
                    else " (${selectedMonthDays.sorted().joinToString(", ") { ordinal(it) }})"
                }
            }
            else -> ""
        }
        val durationSuffix = when (durationType) {
            RepeatDurationType.FOREVER -> ""
            RepeatDurationType.COUNT -> ", $repeatCount times"
            RepeatDurationType.UNTIL_DATE -> {
                repeatUntilMillis?.let {
                    val fmt = SimpleDateFormat("MMM d, yyyy", Locale.getDefault())
                    ", until ${fmt.format(Date(it))}"
                } ?: ""
            }
        }
        return "$base$detail$durationSuffix"
    }

    companion object {
        fun ordinal(n: Int): String {
            if (n in 11..13) return "${n}th"
            return when (n % 10) {
                1 -> "${n}st"
                2 -> "${n}nd"
                3 -> "${n}rd"
                else -> "${n}th"
            }
        }
    }
}

class Converters {
    private val gson = Gson()

    @TypeConverter
    fun checklistToJson(list: List<ChecklistItem>): String = gson.toJson(list)

    @TypeConverter
    fun jsonToChecklist(json: String): List<ChecklistItem> {
        if (json.isBlank()) return emptyList()
        return try {
            val type = object : TypeToken<List<ChecklistItem>>() {}.type
            gson.fromJson(json, type) ?: emptyList()
        } catch (e: Exception) {
            emptyList()
        }
    }

    @TypeConverter
    fun repeatRuleToJson(rule: RepeatRule): String = gson.toJson(rule)

    @TypeConverter
    fun jsonToRepeatRule(json: String): RepeatRule {
        if (json.isBlank() || json == "{}") return RepeatRule()
        return try {
            gson.fromJson(json, RepeatRule::class.java) ?: RepeatRule()
        } catch (e: Exception) {
            RepeatRule()
        }
    }
}
