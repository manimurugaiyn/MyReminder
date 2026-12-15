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

enum class AlertStrength(val label: String, val description: String) {
    LIGHT("Light", "Banner notification with gentle sound"),
    MEDIUM("Medium", "Heads-up alert with standard tone"),
    STRONG("Strong", "Full-screen alarm with continuous sound and vibration");

    companion object {
        fun fromName(name: String?): AlertStrength {
            return entries.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: STRONG
        }
    }
}

enum class RepeatUnit(val label: String) {
    NONE("Don't repeat"),
    MINUTE("minute"),
    HOUR("hour"),
    DAY("day"),
    WEEK("week"),
    MONTH("month"),
    YEAR("year")
}

enum class MonthlyMode {
    DAY_OF_MONTH,
    NTH_WEEKDAY,
    SPECIFIC_DATES
}

enum class YearlyMode {
    DATE_OF_YEAR,
    NTH_WEEKDAY_OF_MONTH,
    SPECIFIC_MONTHS
}

enum class RepeatDurationType {
    FOREVER,
    COUNT,
    UNTIL
}

data class ChecklistItem(
    val id: String = UUID.randomUUID().toString(),
    val text: String = "",
    val isChecked: Boolean = false
)

fun Int.ordinalSuffix(): String {
    val mod100 = this % 100
    if (mod100 in 11..13) return "${this}th"
    return when (this % 10) {
        1 -> "${this}st"
        2 -> "${this}nd"
        3 -> "${this}rd"
        else -> "${this}th"
    }
}

data class RepeatRule(
    val unit: RepeatUnit = RepeatUnit.NONE,
    val interval: Int = 1,
    val weekDays: List<Int> = emptyList(),
    val monthlyMode: MonthlyMode = MonthlyMode.DAY_OF_MONTH,
    val specificMonthDates: List<Int> = emptyList(),
    val yearlyMode: YearlyMode = YearlyMode.DATE_OF_YEAR,
    val yearlyMonths: List<Int> = emptyList(),
    val durationType: RepeatDurationType = RepeatDurationType.FOREVER,
    val durationCount: Int = 5,
    val untilDateMillis: Long? = null
) {
    fun getSummaryText(baseTimeMillis: Long?): String {
        if (unit == RepeatUnit.NONE) return "Don't repeat"
        val safeInterval = interval.coerceAtLeast(1)
        val cal = Calendar.getInstance().apply {
            if (baseTimeMillis != null) timeInMillis = baseTimeMillis
        }

        val dayNamesShort = listOf("", "Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat")
        val dayNamesFull = listOf("", "Sunday", "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday")
        val monthNamesFull = listOf(
            "January", "February", "March", "April", "May", "June",
            "July", "August", "September", "October", "November", "December"
        )
        val monthNamesShort = listOf(
            "Jan", "Feb", "Mar", "Apr", "May", "Jun",
            "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"
        )

        val coreText = when (unit) {
            RepeatUnit.NONE -> "Don't repeat"
            RepeatUnit.MINUTE -> if (safeInterval == 1) "This reminder will repeat every minute."
            else "This reminder will repeat every $safeInterval minutes."
            RepeatUnit.HOUR -> if (safeInterval == 1) "This reminder will repeat every hour."
            else "This reminder will repeat every $safeInterval hours."
            RepeatUnit.DAY -> if (safeInterval == 1) "This reminder will repeat every day."
            else "This reminder will repeat every $safeInterval days."
            RepeatUnit.WEEK -> {
                val days = weekDays.ifEmpty { listOf(cal.get(Calendar.DAY_OF_WEEK)) }
                    .distinct()
                    .sorted()
                    .mapNotNull { dayNamesShort.getOrNull(it) }
                val prefix = if (safeInterval == 1) "every" else "every $safeInterval weeks on"
                "This reminder will repeat $prefix ${days.joinToString(", ")}."
            }
            RepeatUnit.MONTH -> {
                val everyMonth = if (safeInterval == 1) "every month" else "every $safeInterval months"
                when (monthlyMode) {
                    MonthlyMode.DAY_OF_MONTH -> {
                        val dom = cal.get(Calendar.DAY_OF_MONTH)
                        "This reminder will repeat on the ${dom.ordinalSuffix()} day of $everyMonth."
                    }
                    MonthlyMode.NTH_WEEKDAY -> {
                        val nth = cal.get(Calendar.DAY_OF_WEEK_IN_MONTH)
                        val dow = dayNamesFull.getOrElse(cal.get(Calendar.DAY_OF_WEEK)) { "day" }
                        "This reminder will repeat on the ${nth.ordinalSuffix()} $dow of $everyMonth."
                    }
                    MonthlyMode.SPECIFIC_DATES -> {
                        val dates = specificMonthDates.ifEmpty { listOf(cal.get(Calendar.DAY_OF_MONTH)) }
                            .distinct()
                            .sorted()
                            .map { it.ordinalSuffix() }
                        "This reminder will repeat on the ${dates.joinToString(", ")} of $everyMonth."
                    }
                }
            }
            RepeatUnit.YEAR -> {
                val everyYear = if (safeInterval == 1) "every year" else "every $safeInterval years"
                val monthIdx = cal.get(Calendar.MONTH).coerceIn(0, 11)
                val dom = cal.get(Calendar.DAY_OF_MONTH)
                when (yearlyMode) {
                    YearlyMode.DATE_OF_YEAR -> {
                        "This reminder will repeat $everyYear on ${monthNamesFull[monthIdx]} ${dom.ordinalSuffix()}."
                    }
                    YearlyMode.NTH_WEEKDAY_OF_MONTH -> {
                        val nth = cal.get(Calendar.DAY_OF_WEEK_IN_MONTH)
                        val dow = dayNamesFull.getOrElse(cal.get(Calendar.DAY_OF_WEEK)) { "day" }
                        "This reminder will repeat $everyYear on the ${nth.ordinalSuffix()} $dow of ${monthNamesFull[monthIdx]}."
                    }
                    YearlyMode.SPECIFIC_MONTHS -> {
                        val months = yearlyMonths.ifEmpty { listOf(monthIdx) }
                            .distinct()
                            .sorted()
                            .mapNotNull { monthNamesShort.getOrNull(it) }
                        "This reminder will repeat on the ${dom.ordinalSuffix()} day of ${months.joinToString(", ")}."
                    }
                }
            }
        }

        val durationSuffix = when (durationType) {
            RepeatDurationType.FOREVER -> ""
            RepeatDurationType.COUNT -> " ($durationCount times)"
            RepeatDurationType.UNTIL -> {
                untilDateMillis?.let {
                    val fmt = SimpleDateFormat("MMM d, yyyy", Locale.getDefault())
                    " (Until ${fmt.format(Date(it))})"
                } ?: ""
            }
        }
        return coreText + durationSuffix
    }
}

@Entity(tableName = "reminders")
data class ReminderEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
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

@Entity(tableName = "categories")
data class CategoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val colorHex: Long = 0xFF2962FF,
    val iconType: String = "BELL",
    val isShared: Boolean = false
)

class Converters {
    private val gson = Gson()

    @TypeConverter
    fun checklistToJson(items: List<ChecklistItem>): String = gson.toJson(items)

    @TypeConverter
    fun jsonToChecklist(json: String): List<ChecklistItem> {
        if (json.isBlank()) return emptyList()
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
    fun jsonToRepeatRule(json: String): RepeatRule {
        if (json.isBlank() || json == "{}") return RepeatRule()
        return try {
            gson.fromJson(json, RepeatRule::class.java) ?: RepeatRule()
        } catch (_: Exception) {
            RepeatRule()
        }
    }
}
