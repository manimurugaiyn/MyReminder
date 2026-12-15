package com.example.myreminder

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.SimpleDateFormat
import java.util.*

@Composable
fun RepeatScreen(
    baseTimeMillis: Long,
    currentRule: RepeatRule,
    onSaveRule: (RepeatRule) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    var selectedUnit by remember { mutableStateOf(currentRule.unit) }
    var intervalText by remember { mutableStateOf(currentRule.interval.coerceAtLeast(1).toString()) }
    var monthlyMode by remember { mutableStateOf(currentRule.monthlyMode) }
    var selectedDates by remember { mutableStateOf(currentRule.selectedMonthDays.toSet()) }
    var durationType by remember { mutableStateOf(currentRule.durationType) }
    var countText by remember { mutableStateOf(currentRule.repeatCount.coerceAtLeast(1).toString()) }
    var untilMillis by remember {
        mutableStateOf(
            currentRule.repeatUntilMillis ?: Calendar.getInstance().apply {
                timeInMillis = baseTimeMillis
                add(Calendar.MONTH, 1)
            }.timeInMillis
        )
    }

    val baseCal = remember(baseTimeMillis) {
        Calendar.getInstance().apply { timeInMillis = baseTimeMillis }
    }
    val dayOfMonth = baseCal.get(Calendar.DAY_OF_MONTH)
    val nthWeekday = RepeatRule.ordinal(baseCal.get(Calendar.DAY_OF_WEEK_IN_MONTH))
    val weekdayName = SimpleDateFormat("EEEE", Locale.getDefault()).format(baseCal.time)

    fun buildRule(): RepeatRule {
        return RepeatRule(
            unit = selectedUnit,
            interval = intervalText.toIntOrNull()?.coerceAtLeast(1) ?: 1,
            monthlyMode = monthlyMode,
            selectedMonthDays = if (selectedDates.isEmpty()) listOf(dayOfMonth) else selectedDates.sorted(),
            durationType = durationType,
            repeatCount = countText.toIntOrNull()?.coerceAtLeast(1) ?: 5,
            repeatUntilMillis = untilMillis
        )
    }

    Scaffold(
        containerColor = BgGray,
        topBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 8.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = { onSaveRule(buildRule()) }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
                Text(
                    text = "Repeat",
                    fontSize = 20.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimary,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = { onSaveRule(buildRule()) }) {
                    Text("Done", fontWeight = FontWeight.SemiBold, color = AccentBlue)
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = CardWhite,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(vertical = 8.dp)) {
                    RepeatUnit.entries.forEach { unit ->
                        val isSelected = selectedUnit == unit
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    selectedUnit = unit
                                    if (unit == RepeatUnit.MONTH && selectedDates.isEmpty()) {
                                        selectedDates = setOf(dayOfMonth)
                                    }
                                }
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = isSelected,
                                onClick = { selectedUnit = unit }
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            if (unit == RepeatUnit.NONE) {
                                Text(unit.label, fontSize = 16.sp, color = TextPrimary)
                            } else {
                                Text("Every", fontSize = 16.sp, color = TextPrimary)
                                if (isSelected) {
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        border = BorderStroke(1.5.dp, AccentBlue),
                                        color = CardWhite
                                    ) {
                                        BasicTextField(
                                            value = intervalText,
                                            onValueChange = { s ->
                                                if (s.length <= 3 && s.all { it.isDigit() }) {
                                                    intervalText = s
                                                }
                                            },
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                            textStyle = TextStyle(
                                                fontSize = 16.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = TextPrimary,
                                                textAlign = TextAlign.Center
                                            ),
                                            modifier = Modifier
                                                .width(48.dp)
                                                .padding(vertical = 6.dp)
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(
                                    text = if ((intervalText.toIntOrNull() ?: 1) > 1 && isSelected) unit.plural else unit.label,
                                    fontSize = 16.sp,
                                    color = TextPrimary
                                )
                            }
                        }
                    }

                    if (selectedUnit == RepeatUnit.MONTH) {
                        HorizontalDivider(color = DividerGray, modifier = Modifier.padding(horizontal = 16.dp))
                        Spacer(modifier = Modifier.height(8.dp))

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { monthlyMode = MonthlyMode.ON_DAY_OF_MONTH }
                                .padding(horizontal = 24.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = monthlyMode == MonthlyMode.ON_DAY_OF_MONTH,
                                onClick = { monthlyMode = MonthlyMode.ON_DAY_OF_MONTH }
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Repeat on the ${RepeatRule.ordinal(dayOfMonth)}", fontSize = 15.sp)
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { monthlyMode = MonthlyMode.ON_NTH_WEEKDAY }
                                .padding(horizontal = 24.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = monthlyMode == MonthlyMode.ON_NTH_WEEKDAY,
                                onClick = { monthlyMode = MonthlyMode.ON_NTH_WEEKDAY }
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Repeat on the $nthWeekday $weekdayName", fontSize = 15.sp)
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { monthlyMode = MonthlyMode.SPECIFIC_DATES }
                                .padding(horizontal = 24.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = monthlyMode == MonthlyMode.SPECIFIC_DATES,
                                onClick = { monthlyMode = MonthlyMode.SPECIFIC_DATES }
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Select dates to repeat", fontSize = 15.sp)
                        }

                        if (monthlyMode == MonthlyMode.SPECIFIC_DATES) {
                            val days = (1..31).toList()
                            LazyVerticalGrid(
                                columns = GridCells.Fixed(7),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(230.dp)
                                    .padding(horizontal = 20.dp, vertical = 8.dp),
                                userScrollEnabled = false
                            ) {
                                items(days) { day ->
                                    val chosen = day in selectedDates
                                    Box(
                                        modifier = Modifier
                                            .padding(4.dp)
                                            .size(36.dp)
                                            .clip(CircleShape)
                                            .background(if (chosen) AccentBlue else Color.Transparent)
                                            .clickable {
                                                selectedDates = if (chosen && selectedDates.size > 1) {
                                                    selectedDates - day
                                                } else {
                                                    selectedDates + day
                                                }
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = day.toString(),
                                            fontSize = 14.sp,
                                            fontWeight = if (chosen) FontWeight.Bold else FontWeight.Normal,
                                            color = if (chosen) Color.White else TextPrimary
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (selectedUnit != RepeatUnit.NONE) {
                Text(
                    text = "Repeat duration",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TextSecondary,
                    modifier = Modifier.padding(start = 8.dp)
                )

                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = CardWhite,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(vertical = 8.dp)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { durationType = RepeatDurationType.FOREVER }
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = durationType == RepeatDurationType.FOREVER,
                                onClick = { durationType = RepeatDurationType.FOREVER }
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Forever", fontSize = 16.sp)
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { durationType = RepeatDurationType.COUNT }
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = durationType == RepeatDurationType.COUNT,
                                onClick = { durationType = RepeatDurationType.COUNT }
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Specific number of times", fontSize = 16.sp)
                            if (durationType == RepeatDurationType.COUNT) {
                                Spacer(modifier = Modifier.width(10.dp))
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(1.5.dp, AccentBlue),
                                    color = CardWhite
                                ) {
                                    BasicTextField(
                                        value = countText,
                                        onValueChange = { s ->
                                            if (s.length <= 3 && s.all { it.isDigit() }) {
                                                countText = s
                                            }
                                        },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        textStyle = TextStyle(
                                            fontSize = 15.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            textAlign = TextAlign.Center
                                        ),
                                        modifier = Modifier
                                            .width(44.dp)
                                            .padding(vertical = 4.dp)
                                    )
                                }
                            }
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    durationType = RepeatDurationType.UNTIL_DATE
                                    val c = Calendar.getInstance().apply { timeInMillis = untilMillis }
                                    DatePickerDialog(
                                        context,
                                        { _, y, m, d ->
                                            val updated = Calendar.getInstance().apply {
                                                set(y, m, d, 23, 59, 59)
                                            }
                                            untilMillis = updated.timeInMillis
                                        },
                                        c.get(Calendar.YEAR),
                                        c.get(Calendar.MONTH),
                                        c.get(Calendar.DAY_OF_MONTH)
                                    ).show()
                                }
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = durationType == RepeatDurationType.UNTIL_DATE,
                                onClick = { durationType = RepeatDurationType.UNTIL_DATE }
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column {
                                Text("Until", fontSize = 16.sp)
                                if (durationType == RepeatDurationType.UNTIL_DATE) {
                                    val fmt = SimpleDateFormat("EEE, MMM d, yyyy", Locale.getDefault())
                                    Text(
                                        text = fmt.format(Date(untilMillis)),
                                        fontSize = 13.sp,
                                        color = AccentBlue
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(32.dp))
        }
    }
}

@Composable
fun DetailScreen(
    title: String,
    checklist: List<ChecklistItem>,
    imageUri: String?,
    triggerMillis: Long?,
    isAllDay: Boolean,
    placeName: String,
    categoryName: String,
    categoryColor: Long,
    alertStrength: AlertStrength,
    repeatRule: RepeatRule,
    isStarred: Boolean,
    lastModifiedMillis: Long,
    onToggleStar: () -> Unit,
    onToggleChecklistItem: (String) -> Unit,
    onQuickReschedule: (Long) -> Unit,
    onBack: () -> Unit,
    onComplete: () -> Unit,
    onEdit: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit
) {
    val context = LocalContext.current

    fun openDirectDateTimePicker() {
        val initialCal = Calendar.getInstance().apply {
            timeInMillis = triggerMillis ?: (System.currentTimeMillis() + 60 * 60 * 1000L)
        }
        DatePickerDialog(
            context,
            { _, year, month, dayOfMonth ->
                TimePickerDialog(
                    context,
                    { _, hourOfDay, minute ->
                        val pickedCal = Calendar.getInstance().apply {
                            set(Calendar.YEAR, year)
                            set(Calendar.MONTH, month)
                            set(Calendar.DAY_OF_MONTH, dayOfMonth)
                            set(Calendar.HOUR_OF_DAY, hourOfDay)
                            set(Calendar.MINUTE, minute)
                            set(Calendar.SECOND, 0)
                            set(Calendar.MILLISECOND, 0)
                        }
                        onQuickReschedule(pickedCal.timeInMillis)
                    },
                    initialCal.get(Calendar.HOUR_OF_DAY),
                    initialCal.get(Calendar.MINUTE),
                    false
                ).show()
            },
            initialCal.get(Calendar.YEAR),
            initialCal.get(Calendar.MONTH),
            initialCal.get(Calendar.DAY_OF_MONTH)
        ).show()
    }

    Scaffold(
        containerColor = BgGray,
        topBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 8.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
                Spacer(modifier = Modifier.weight(1f))
                IconButton(onClick = onToggleStar) {
                    Icon(
                        imageVector = if (isStarred) Icons.Filled.Star else Icons.Outlined.StarBorder,
                        contentDescription = "Favorite",
                        tint = if (isStarred) Color(0xFFFFB300) else TextSecondary
                    )
                }
            }
        },
        bottomBar = {
            Surface(color = BgGray, shadowElevation = 4.dp) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    DetailBottomAction(Icons.Outlined.CheckCircle, "Complete", onComplete)
                    DetailBottomAction(Icons.Outlined.Edit, "Edit", onEdit)
                    DetailBottomAction(Icons.Outlined.Share, "Share", onShare)
                    DetailBottomAction(Icons.Outlined.Delete, "Delete", onDelete)
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = CardWhite,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(20.dp)) {
                    if (title.isNotBlank()) {
                        Text(
                            text = title,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary
                        )
                    }

                    if (checklist.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(14.dp))
                        checklist.forEach { item ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onToggleChecklistItem(item.id) }
                                    .padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = if (item.isChecked) Icons.Filled.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
                                    contentDescription = null,
                                    tint = if (item.isChecked) AccentBlue else TextSecondary,
                                    modifier = Modifier.size(22.dp)
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Text(
                                    text = item.text,
                                    fontSize = 16.sp,
                                    color = if (item.isChecked) TextSecondary else TextPrimary,
                                    textDecoration = if (item.isChecked) TextDecoration.LineThrough else TextDecoration.None
                                )
                            }
                        }
                    }

                    if (!imageUri.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(12.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.Image, contentDescription = null, tint = AccentBlue, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = Uri.parse(imageUri).lastPathSegment ?: "Attached image",
                                fontSize = 14.sp,
                                color = AccentBlue
                            )
                        }
                    }
                }
            }

            // Tappable Date & Time Card + Quick Reschedule Chips
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = CardWhite,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { openDirectDateTimePicker() }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.AccessTime,
                            contentDescription = "Change Date or Time",
                            tint = if (triggerMillis != null) AccentBlue else TextSecondary
                        )
                        Spacer(modifier = Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            if (triggerMillis != null) {
                                val isPast = triggerMillis < System.currentTimeMillis()
                                val fmt = if (isAllDay) {
                                    SimpleDateFormat("EEE, MMM d, yyyy", Locale.getDefault())
                                } else {
                                    SimpleDateFormat("EEE, MMM d, yyyy, h:mm a", Locale.getDefault())
                                }
                                Text(
                                    text = fmt.format(Date(triggerMillis)),
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = if (isPast) PastTimeOrange else TextPrimary
                                )
                            } else {
                                Text(
                                    text = "Tap to set date & time",
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = AccentBlue
                                )
                            }
                            if (repeatRule.unit != RepeatUnit.NONE) {
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = repeatRule.getSummaryText(triggerMillis),
                                    fontSize = 14.sp,
                                    color = TextSecondary
                                )
                            }
                        }
                        Icon(
                            imageVector = Icons.Outlined.EditCalendar,
                            contentDescription = "Pick Date/Time",
                            tint = AccentBlue,
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        AssistChip(
                            onClick = { onQuickReschedule(System.currentTimeMillis() + 15 * 60 * 1000L) },
                            label = { Text("+15 min", fontSize = 12.sp) }
                        )
                        AssistChip(
                            onClick = { onQuickReschedule(System.currentTimeMillis() + 60 * 60 * 1000L) },
                            label = { Text("+1 hour", fontSize = 12.sp) }
                        )
                        AssistChip(
                            onClick = {
                                val tomorrow9am = Calendar.getInstance().apply {
                                    add(Calendar.DAY_OF_YEAR, 1)
                                    set(Calendar.HOUR_OF_DAY, 9)
                                    set(Calendar.MINUTE, 0)
                                    set(Calendar.SECOND, 0)
                                    set(Calendar.MILLISECOND, 0)
                                }.timeInMillis
                                onQuickReschedule(tomorrow9am)
                            },
                            label = { Text("Tomorrow 9 AM", fontSize = 12.sp) }
                        )
                    }
                }
            }

            if (placeName.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = CardWhite,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(18.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Outlined.LocationOn, contentDescription = null, tint = TextSecondary)
                        Spacer(modifier = Modifier.width(14.dp))
                        Text(placeName, fontSize = 16.sp, color = TextPrimary)
                    }
                }
            }

            Surface(
                shape = RoundedCornerShape(22.dp),
                color = CardWhite,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(18.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Outlined.NotificationsActive, contentDescription = null, tint = TextSecondary)
                    Spacer(modifier = Modifier.width(14.dp))
                    Text(alertStrength.label, fontSize = 16.sp, color = TextPrimary)
                }
            }

            Surface(
                shape = RoundedCornerShape(22.dp),
                color = CardWhite,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(18.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(12.dp)
                            .clip(CircleShape)
                            .background(Color(categoryColor))
                    )
                    Spacer(modifier = Modifier.width(16.dp))
                    Text(categoryName, fontSize = 16.sp, color = TextPrimary)
                }
            }

            val modFmt = SimpleDateFormat("MMM d, yyyy, h:mm a", Locale.getDefault())
            Text(
                text = "Last modified: ${modFmt.format(Date(lastModifiedMillis))}",
                fontSize = 13.sp,
                color = TextSecondary,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp, bottom = 24.dp),
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun DetailBottomAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .clickable { onClick() }
            .padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(icon, contentDescription = label, tint = TextPrimary, modifier = Modifier.size(22.dp))
        Spacer(modifier = Modifier.height(4.dp))
        Text(label, fontSize = 12.sp, color = TextPrimary)
    }
}
