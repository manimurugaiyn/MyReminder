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
    LIGHT("Light", "Standard notification and short sound"),
    MEDIUM("Medium", "Full-screen alert and short sound"),
    STRONG("Strong", "Full-screen alert and continuous ringtone & vibration");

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

data class RepeatRule(
    val unit: RepeatUnit = RepeatUnit.NONE,
    val interval: Int = 1,
    val weeklyDays: List<Int> = emptyList(), // Calendar.SUNDAY (1) .. Calendar.SATURDAY (7)
    val monthlyMode: MonthlyMode = MonthlyMode.DAY_OF_MONTH,
    val monthlyDates: List<Int> = emptyList(), // 1..31
    val yearlyMode: YearlyMode = YearlyMode.DATE_OF_YEAR,
    val yearlyMonths: List<Int> = emptyList(), // 0..11 (Calendar.JANUARY .. Calendar.DECEMBER)
    val durationType: RepeatDurationType = RepeatDurationType.FOREVER,
    val count: Int = 5,
    val untilMillis: Long? = null
) {
    fun getSummaryText(baseTimeMillis: Long?): String {
        if (unit == RepeatUnit.NONE) return "Don't repeat"
        val cal = Calendar.getInstance().apply {
            timeInMillis = baseTimeMillis ?: System.currentTimeMillis()
        }
        val dayOfMonth = cal.get(Calendar.DAY_OF_MONTH)
        val dayOfWeek = cal.get(Calendar.DAY_OF_WEEK)
        val weekOfMonth = cal.get(Calendar.DAY_OF_WEEK_IN_MONTH)
        val monthIndex = cal.get(Calendar.MONTH)

        val dayNamesShort = listOf("", "Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat")
        val dayNamesFull = listOf("", "Sunday", "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday")
        val monthNamesShort = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")
        val monthNamesFull = listOf("January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December")

        val baseDescription = when (unit) {
            RepeatUnit.NONE -> "Don't repeat"
            RepeatUnit.MINUTE -> if (interval == 1) "This reminder will repeat every minute." else "This reminder will repeat every $interval minutes."
            RepeatUnit.HOUR -> if (interval == 1) "This reminder will repeat every hour." else "This reminder will repeat every $interval hours."
            RepeatUnit.DAY -> if (interval == 1) "This reminder will repeat every day." else "This reminder will repeat every $interval days."
            RepeatUnit.WEEK -> {
                val sortedDays = weeklyDays.distinct().sorted()
                val daysText = if (sortedDays.isEmpty()) {
                    dayNamesShort.getOrElse(dayOfWeek) { "Sun" }
                } else {
                    sortedDays.joinToString(", ") { dayNamesShort.getOrElse(it) { "" } }
                }
                if (interval == 1) {
                    "This reminder will repeat every $daysText."
                } else {
                    "This reminder will repeat every $interval weeks on $daysText."
                }
            }
            RepeatUnit.MONTH -> {
                val everyMonthText = if (interval == 1) "every month" else "every $interval months"
                when (monthlyMode) {
                    MonthlyMode.DAY_OF_MONTH -> "This reminder will repeat on the ${ordinal(dayOfMonth)} day of $everyMonthText."
                    MonthlyMode.NTH_WEEKDAY -> "This reminder will repeat on the ${ordinal(weekOfMonth)} ${dayNamesFull.getOrElse(dayOfWeek) { "" }} of $everyMonthText."
                    MonthlyMode.SPECIFIC_DATES -> {
                        val dates = monthlyDates.distinct().sorted()
                        val listText = if (dates.isEmpty()) ordinal(dayOfMonth) else dates.joinToString(", ") { ordinal(it) }
                        "This reminder will repeat on the $listText of $everyMonthText."
                    }
                }
            }
            RepeatUnit.YEAR -> {
                val everyYearText = if (interval == 1) "every year" else "every $interval years"
                val mFull = monthNamesFull.getOrElse(monthIndex) { "January" }
                val mShort = monthNamesShort.getOrElse(monthIndex) { "Jan" }
                when (yearlyMode) {
                    YearlyMode.DATE_OF_YEAR -> "This reminder will repeat $everyYearText on $mFull ${ordinal(dayOfMonth)}."
                    YearlyMode.NTH_WEEKDAY_OF_MONTH -> "This reminder will repeat $everyYearText on the ${ordinal(weekOfMonth)} ${dayNamesFull.getOrElse(dayOfWeek) { "" }} of $mShort."
                    YearlyMode.SPECIFIC_MONTHS -> {
                        val months = yearlyMonths.distinct().sorted()
                        val monthsText = if (months.isEmpty()) mShort else months.joinToString(", ") { monthNamesShort.getOrElse(it) { "" } }
                        "This reminder will repeat on the ${ordinal(dayOfMonth)} day of $monthsText."
                    }
                }
            }
        }

        val durationSuffix = when (durationType) {
            RepeatDurationType.FOREVER -> ""
            RepeatDurationType.COUNT -> " ($count times)"
            RepeatDurationType.UNTIL -> {
                val fmt = SimpleDateFormat("MMM d, yyyy", Locale.getDefault())
                val u = untilMillis?.let { fmt.format(Date(it)) } ?: ""
                if (u.isNotBlank()) " (Until $u)" else ""
            }
        }
        return baseDescription + durationSuffix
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

@Entity(tableName = "reminders")
data class ReminderEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val title: String = "",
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
    val colorHex: Long,
    val iconType: String = "BELL",
    val isShared: Boolean = false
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
