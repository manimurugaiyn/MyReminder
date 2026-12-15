package com.example.myreminder

import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.TypeConverter
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken

enum class AlertStrength(val label: String, val description: String) {
    LIGHT("Light", "Notification + short sound"),
    MEDIUM("Medium", "Full-screen + short sound"),
    STRONG("Strong", "Full-screen + long alarm");

    companion object {
        fun fromName(name: String?): AlertStrength {
            return entries.firstOrNull { it.name == name } ?: MEDIUM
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
    fun getSummaryText(baseMillis: Long?): String {
        if (unit == RepeatUnit.NONE) return "Don't repeat"
        val unitText = if (interval > 1) "$interval ${unit.plural}" else unit.label
        val base = "Every $unitText"
        val extra = when (unit) {
            RepeatUnit.MONTH -> when (monthlyMode) {
                MonthlyMode.ON_DAY_OF_MONTH -> ""
                MonthlyMode.ON_NTH_WEEKDAY -> " (nth weekday)"
                MonthlyMode.SPECIFIC_DATES -> if (selectedMonthDays.isNotEmpty()) {
                    " on ${selectedMonthDays.sorted().joinToString(", ") { ordinal(it) }}"
                } else ""
            }
            else -> ""
        }
        val duration = when (durationType) {
            RepeatDurationType.FOREVER -> ""
            RepeatDurationType.COUNT -> " • $repeatCount times"
            RepeatDurationType.UNTIL_DATE -> " • until end date"
        }
        return "$base$extra$duration"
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

data class ChecklistItem(
    val id: String = java.util.UUID.randomUUID().toString(),
    val text: String,
    val isChecked: Boolean = false
)

@Entity(tableName = "categories")
data class CategoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val colorHex: Long = 0xFFFF9800,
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
    val placeName: String? = null,
    val categoryId: Long = 1L,
    val alertStrength: String = AlertStrength.STRONG.name,
    val repeatRuleJson: String = "{}",
    val isStarred: Boolean = false,
    val isCompleted: Boolean = false,
    val completedAtMillis: Long? = null,
    val isDeleted: Boolean = false,
    val deletedAtMillis: Long? = null,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val lastModifiedMillis: Long = System.currentTimeMillis()
)

class Converters {
    private val gson = Gson()

    @TypeConverter
    fun checklistToJson(list: List<ChecklistItem>): String = gson.toJson(list)

    @TypeConverter
    fun jsonToChecklist(json: String?): List<ChecklistItem> {
        if (json.isNullOrBlank()) return emptyList()
        return try {
            val type = object : TypeToken<List<ChecklistItem>>() {}.type
            gson.fromJson(json, type) ?: emptyList()
        } catch (_: Exception) {
            emptyList()
        }
    }

    @TypeConverter
    fun repeatRuleToJson(rule: RepeatRule): String = gson.toJson(rule)

    @TypeConverter
    fun jsonToRepeatRule(json: String?): RepeatRule {
        if (json.isNullOrBlank() || json == "{}") return RepeatRule()
        return try {
            gson.fromJson(json, RepeatRule::class.java) ?: RepeatRule()
        } catch (_: Exception) {
            RepeatRule()
        }
    }
}
