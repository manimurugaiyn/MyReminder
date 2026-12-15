package com.example.myreminder

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import java.text.SimpleDateFormat
import java.util.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RepeatScreen(
    baseTimeMillis: Long,
    currentRule: RepeatRule,
    onSaveRule: (RepeatRule) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val baseCal = remember(baseTimeMillis) {
        Calendar.getInstance().apply { timeInMillis = baseTimeMillis }
    }
    val dayOfMonth = baseCal.get(Calendar.DAY_OF_MONTH)
    val baseMonthZeroIndexed = baseCal.get(Calendar.MONTH)
    val baseMonthOneIndexed = baseMonthZeroIndexed + 1
    val weekOfMonth = ((dayOfMonth - 1) / 7) + 1
    val weekdayName = SimpleDateFormat("EEEE", Locale.getDefault()).format(baseCal.time)
    val shortMonthName = SimpleDateFormat("MMM", Locale.getDefault()).format(baseCal.time)
    val defaultWeekday = baseCal.get(Calendar.DAY_OF_WEEK)

    var selectedUnit by remember { mutableStateOf(currentRule.unit) }
    var intervalText by remember { mutableStateOf(currentRule.interval.coerceAtLeast(1).toString()) }
    var weeklyDays by remember {
        mutableStateOf(
            if (currentRule.weeklyDays.isEmpty()) setOf(defaultWeekday) else currentRule.weeklyDays
        )
    }
    var monthlyMode by remember { mutableStateOf(currentRule.monthlyMode) }
    var specificDates by remember {
        mutableStateOf(
            if (currentRule.specificMonthDates.isEmpty()) setOf(dayOfMonth) else currentRule.specificMonthDates
        )
    }
    var yearlyMode by remember { mutableStateOf(currentRule.yearlyMode) }
    var yearlyMonths by remember {
        mutableStateOf(
            if (currentRule.yearlyMonths.isEmpty()) setOf(baseMonthOneIndexed) else currentRule.yearlyMonths
        )
    }
    var durationType by remember { mutableStateOf(currentRule.durationType) }
    var durationCountText by remember { mutableStateOf(currentRule.durationCount.coerceAtLeast(1).toString()) }
    var untilMillis by remember {
        mutableStateOf(
            currentRule.untilDateMillis ?: Calendar.getInstance().apply {
                timeInMillis = baseTimeMillis
                add(Calendar.MONTH, 1)
            }.timeInMillis
        )
    }

    var showMonthDatePickerDialog by remember { mutableStateOf(false) }
    var showYearMonthPickerDialog by remember { mutableStateOf(false) }

    val intervalVal = intervalText.toIntOrNull()?.coerceAtLeast(1) ?: 1
    val countVal = durationCountText.toIntOrNull()?.coerceAtLeast(1) ?: 1

    val previewRule = RepeatRule(
        unit = selectedUnit,
        interval = intervalVal,
        weeklyDays = weeklyDays,
        monthlyMode = monthlyMode,
        specificMonthDates = specificDates,
        yearlyMode = yearlyMode,
        yearlyMonths = yearlyMonths,
        durationType = durationType,
        durationCount = countVal,
        untilDateMillis = untilMillis
    )

    Scaffold(
        containerColor = BgGray,
        topBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(BgGray)
                    .statusBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = {
                    onSaveRule(previewRule)
                }) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Save and go back",
                        tint = TextPrimary
                    )
                }
                Text(
                    text = "Repeat",
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 4.dp)
        ) {
            Text(
                text = previewRule.getSummaryText(baseTimeMillis),
                fontSize = 15.sp,
                color = TextPrimary,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 8.dp)
            )

            Spacer(modifier = Modifier.height(6.dp))

            // Main Repeat Unit Card
            Surface(
                color = CardWhite,
                shape = RoundedCornerShape(22.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    // Don't repeat
                    RepeatRadioRow(
                        selected = selectedUnit == RepeatUnit.NONE,
                        onSelect = { selectedUnit = RepeatUnit.NONE }
                    ) {
                        Text(
                            text = "Don't repeat",
                            fontSize = 17.sp,
                            color = TextPrimary
                        )
                    }

                    HorizontalDivider(color = DividerGray, modifier = Modifier.padding(horizontal = 16.dp))

                    // Interval units: minute, hour, day, week, month, year
                    val units = listOf(
                        RepeatUnit.MINUTE to "minute",
                        RepeatUnit.HOUR to "hour",
                        RepeatUnit.DAY to "day",
                        RepeatUnit.WEEK to "week",
                        RepeatUnit.MONTH to "month",
                        RepeatUnit.YEAR to "year"
                    )

                    units.forEachIndexed { idx, (unit, singularLabel) ->
                        val isSelected = selectedUnit == unit
                        RepeatRadioRow(
                            selected = isSelected,
                            onSelect = { selectedUnit = unit }
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("Every ", fontSize = 17.sp, color = TextPrimary)
                                if (isSelected) {
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        modifier = Modifier.width(36.dp)
                                    ) {
                                        BasicTextField(
                                            value = intervalText,
                                            onValueChange = { raw ->
                                                val digits = raw.filter { it.isDigit() }.take(3)
                                                intervalText = digits
                                            },
                                            singleLine = true,
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                            textStyle = TextStyle(
                                                fontSize = 17.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = AccentBlue,
                                                textAlign = TextAlign.Center
                                            ),
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(1.5.dp)
                                                .background(TextSecondary)
                                        )
                                    }
                                } else {
                                    Text(
                                        text = " 1 ",
                                        fontSize = 17.sp,
                                        color = TextPrimary
                                    )
                                }
                                Text(
                                    text = " $singularLabel",
                                    fontSize = 17.sp,
                                    color = TextPrimary
                                )
                            }
                        }

                        // Sub-options for Every X week (S M T W T F S circular selectors)
                        if (isSelected && unit == RepeatUnit.WEEK) {
                            val daysOfWeek = listOf(
                                Calendar.SUNDAY to "S",
                                Calendar.MONDAY to "M",
                                Calendar.TUESDAY to "T",
                                Calendar.WEDNESDAY to "W",
                                Calendar.THURSDAY to "T",
                                Calendar.FRIDAY to "F",
                                Calendar.SATURDAY to "S"
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 18.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                daysOfWeek.forEach { (calDay, letter) ->
                                    val dayChecked = weeklyDays.contains(calDay)
                                    Box(
                                        modifier = Modifier
                                            .size(36.dp)
                                            .clip(CircleShape)
                                            .border(
                                                width = if (dayChecked) 1.5.dp else 0.dp,
                                                color = if (dayChecked) AccentBlue else Color.Transparent,
                                                shape = CircleShape
                                            )
                                            .background(
                                                if (dayChecked) AccentBlue.copy(alpha = 0.08f) else Color.Transparent
                                            )
                                            .clickable {
                                                weeklyDays = if (dayChecked && weeklyDays.size > 1) {
                                                    weeklyDays - calDay
                                                } else {
                                                    weeklyDays + calDay
                                                }
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = letter,
                                            fontSize = 14.sp,
                                            fontWeight = if (dayChecked) FontWeight.Bold else FontWeight.Medium,
                                            color = if (dayChecked) AccentBlue else TextPrimary
                                        )
                                    }
                                }
                            }
                        }

                        // Sub-options for Every X month (3 pill buttons)
                        if (isSelected && unit == RepeatUnit.MONTH) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 24.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                RepeatPillButton(
                                    text = "Repeat on the ${ordinalSuffix(dayOfMonth)}",
                                    selected = monthlyMode == MonthlyMode.DAY_OF_MONTH,
                                    onClick = { monthlyMode = MonthlyMode.DAY_OF_MONTH }
                                )
                                RepeatPillButton(
                                    text = "Repeat on the ${ordinalSuffix(weekOfMonth)} $weekdayName",
                                    selected = monthlyMode == MonthlyMode.NTH_WEEKDAY,
                                    onClick = { monthlyMode = MonthlyMode.NTH_WEEKDAY }
                                )
                                val specificDatesLabel = if (monthlyMode == MonthlyMode.SPECIFIC_DATES && specificDates.isNotEmpty()) {
                                    "Repeat on ${specificDates.sorted().joinToString(", ") { ordinalSuffix(it) }}"
                                } else {
                                    "Select dates to repeat"
                                }
                                RepeatPillButton(
                                    text = specificDatesLabel,
                                    selected = monthlyMode == MonthlyMode.SPECIFIC_DATES,
                                    onClick = {
                                        monthlyMode = MonthlyMode.SPECIFIC_DATES
                                        showMonthDatePickerDialog = true
                                    }
                                )
                            }
                        }

                        // Sub-options for Every X year (3 pill buttons)
                        if (isSelected && unit == RepeatUnit.YEAR) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 24.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                RepeatPillButton(
                                    text = "Repeat on $shortMonthName ${ordinalSuffix(dayOfMonth)}",
                                    selected = yearlyMode == YearlyMode.DATE_OF_YEAR,
                                    onClick = { yearlyMode = YearlyMode.DATE_OF_YEAR }
                                )
                                RepeatPillButton(
                                    text = "Repeat on the ${ordinalSuffix(weekOfMonth)} $weekdayName of $shortMonthName",
                                    selected = yearlyMode == YearlyMode.NTH_WEEKDAY_OF_MONTH,
                                    onClick = { yearlyMode = YearlyMode.NTH_WEEKDAY_OF_MONTH }
                                )
                                RepeatPillButton(
                                    text = "Select months to repeat on the ${ordinalSuffix(dayOfMonth)} day",
                                    selected = yearlyMode == YearlyMode.SPECIFIC_MONTHS,
                                    onClick = {
                                        yearlyMode = YearlyMode.SPECIFIC_MONTHS
                                        showYearMonthPickerDialog = true
                                    }
                                )
                            }
                        }

                        if (idx < units.lastIndex) {
                            HorizontalDivider(color = DividerGray, modifier = Modifier.padding(horizontal = 16.dp))
                        }
                    }
                }
            }

            // Duration section (only shown when repeat != NONE)
            if (selectedUnit != RepeatUnit.NONE) {
                Spacer(modifier = Modifier.height(18.dp))
                Text(
                    text = "Duration",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimary,
                    modifier = Modifier.padding(start = 6.dp, bottom = 8.dp)
                )

                Surface(
                    color = CardWhite,
                    shape = RoundedCornerShape(22.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        RepeatRadioRow(
                            selected = durationType == RepeatDurationType.FOREVER,
                            onSelect = { durationType = RepeatDurationType.FOREVER }
                        ) {
                            Text("Forever", fontSize = 17.sp, color = TextPrimary)
                        }

                        HorizontalDivider(color = DividerGray, modifier = Modifier.padding(horizontal = 16.dp))

                        RepeatRadioRow(
                            selected = durationType == RepeatDurationType.COUNT,
                            onSelect = { durationType = RepeatDurationType.COUNT }
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("Specific number of times", fontSize = 17.sp, color = TextPrimary)
                                if (durationType == RepeatDurationType.COUNT) {
                                    Spacer(modifier = Modifier.width(10.dp))
                                    OutlinedTextField(
                                        value = durationCountText,
                                        onValueChange = { durationCountText = it.filter { c -> c.isDigit() }.take(3) },
                                        singleLine = true,
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        modifier = Modifier.width(72.dp),
                                        shape = RoundedCornerShape(10.dp)
                                    )
                                }
                            }
                        }

                        HorizontalDivider(color = DividerGray, modifier = Modifier.padding(horizontal = 16.dp))

                        RepeatRadioRow(
                            selected = durationType == RepeatDurationType.UNTIL,
                            onSelect = {
                                durationType = RepeatDurationType.UNTIL
                                val c = Calendar.getInstance().apply { timeInMillis = untilMillis }
                                DatePickerDialog(
                                    context,
                                    { _, y, m, d ->
                                        c.set(y, m, d, 23, 59, 59)
                                        untilMillis = c.timeInMillis
                                    },
                                    c.get(Calendar.YEAR),
                                    c.get(Calendar.MONTH),
                                    c.get(Calendar.DAY_OF_MONTH)
                                ).show()
                            }
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Until", fontSize = 17.sp, color = TextPrimary)
                                if (durationType == RepeatDurationType.UNTIL) {
                                    val fmt = SimpleDateFormat("EEE, MMM d, yyyy", Locale.getDefault())
                                    Text(
                                        text = fmt.format(Date(untilMillis)),
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.SemiBold,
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

    // Dialog to pick 1..31 dates for Every X month -> Select dates to repeat
    if (showMonthDatePickerDialog) {
        val allDays = (1..31).toList()
        AlertDialog(
            onDismissRequest = { showMonthDatePickerDialog = false },
            title = { Text("Select dates to repeat", fontWeight = FontWeight.Bold) },
            text = {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(7),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(240.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    items(allDays) { day ->
                        val checked = specificDates.contains(day)
                        Box(
                            modifier = Modifier
                                .aspectRatio(1f)
                                .clip(CircleShape)
                                .background(if (checked) AccentBlue else BgGray)
                                .clickable {
                                    specificDates = if (checked && specificDates.size > 1) {
                                        specificDates - day
                                    } else {
                                        specificDates + day
                                    }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = day.toString(),
                                fontSize = 13.sp,
                                fontWeight = if (checked) FontWeight.Bold else FontWeight.Normal,
                                color = if (checked) Color.White else TextPrimary
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showMonthDatePickerDialog = false }) {
                    Text("Done", fontWeight = FontWeight.Bold, color = AccentBlue)
                }
            }
        )
    }

    // Dialog to pick Jan..Dec months for Every X year -> Select months to repeat
    if (showYearMonthPickerDialog) {
        val monthItems = listOf(
            1 to "Jan", 2 to "Feb", 3 to "Mar", 4 to "Apr",
            5 to "May", 6 to "Jun", 7 to "Jul", 8 to "Aug",
            9 to "Sep", 10 to "Oct", 11 to "Nov", 12 to "Dec"
        )
        AlertDialog(
            onDismissRequest = { showYearMonthPickerDialog = false },
            title = {
                Text(
                    "Select months to repeat on the ${ordinalSuffix(dayOfMonth)} day",
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp
                )
            },
            text = {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(210.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(monthItems) { (mNum, mLabel) ->
                        val checked = yearlyMonths.contains(mNum)
                        Box(
                            modifier = Modifier
                                .height(42.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(if (checked) AccentBlue else BgGray)
                                .clickable {
                                    yearlyMonths = if (checked && yearlyMonths.size > 1) {
                                        yearlyMonths - mNum
                                    } else {
                                        yearlyMonths + mNum
                                    }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = mLabel,
                                fontSize = 14.sp,
                                fontWeight = if (checked) FontWeight.Bold else FontWeight.Medium,
                                color = if (checked) Color.White else TextPrimary
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showYearMonthPickerDialog = false }) {
                    Text("Done", fontWeight = FontWeight.Bold, color = AccentBlue)
                }
            }
        )
    }
}

@Composable
private fun RepeatRadioRow(
    selected: Boolean,
    onSelect: () -> Unit,
    content: @Composable () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onSelect)
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(22.dp)
                .border(
                    width = if (selected) 6.dp else 1.6.dp,
                    color = if (selected) AccentBlue else Color(0xFFBDBDBD),
                    shape = CircleShape
                )
        )
        Spacer(modifier = Modifier.width(16.dp))
        Box(modifier = Modifier.weight(1f)) {
            content()
        }
    }
}

@Composable
private fun RepeatPillButton(
    text: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = CardWhite,
        border = BorderStroke(
            width = if (selected) 1.5.dp else 1.dp,
            color = if (selected) AccentBlue else Color(0xFFD6D6D6)
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Text(
            text = text,
            fontSize = 15.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) AccentBlue else TextPrimary,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 11.dp)
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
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

    fun openInstantDateTimePicker() {
        val cal = Calendar.getInstance().apply {
            timeInMillis = triggerMillis ?: (System.currentTimeMillis() + 3600_000L)
        }
        DatePickerDialog(
            context,
            { _, year, month, dayOfMonth ->
                cal.set(Calendar.YEAR, year)
                cal.set(Calendar.MONTH, month)
                cal.set(Calendar.DAY_OF_MONTH, dayOfMonth)
                if (isAllDay) {
                    cal.set(Calendar.HOUR_OF_DAY, 9)
                    cal.set(Calendar.MINUTE, 0)
                    cal.set(Calendar.SECOND, 0)
                    onQuickReschedule(cal.timeInMillis)
                } else {
                    TimePickerDialog(
                        context,
                        { _, hourOfDay, minute ->
                            cal.set(Calendar.HOUR_OF_DAY, hourOfDay)
                            cal.set(Calendar.MINUTE, minute)
                            cal.set(Calendar.SECOND, 0)
                            onQuickReschedule(cal.timeInMillis)
                        },
                        cal.get(Calendar.HOUR_OF_DAY),
                        cal.get(Calendar.MINUTE),
                        false
                    ).show()
                }
            },
            cal.get(Calendar.YEAR),
            cal.get(Calendar.MONTH),
            cal.get(Calendar.DAY_OF_MONTH)
        ).show()
    }

    Scaffold(
        containerColor = BgGray,
        topBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(BgGray)
                    .statusBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                        tint = TextPrimary
                    )
                }
                Spacer(modifier = Modifier.weight(1f))
                IconButton(onClick = onToggleStar) {
                    Icon(
                        imageVector = if (isStarred) Icons.Default.Star else Icons.Outlined.StarBorder,
                        contentDescription = "Favorite",
                        tint = if (isStarred) Color(0xFFFFB300) else TextSecondary
                    )
                }
            }
        },
        bottomBar = {
            Surface(
                color = CardWhite,
                shadowElevation = 8.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    DetailBottomAction(
                        icon = Icons.Outlined.CheckCircle,
                        label = "Complete",
                        onClick = onComplete
                    )
                    DetailBottomAction(
                        icon = Icons.Outlined.Edit,
                        label = "Edit",
                        onClick = onEdit
                    )
                    DetailBottomAction(
                        icon = Icons.Outlined.Share,
                        label = "Share",
                        onClick = onShare
                    )
                    DetailBottomAction(
                        icon = Icons.Outlined.Delete,
                        label = "Delete",
                        tint = PastTimeOrange,
                        onClick = onDelete
                    )
                }
            }
        }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                color = CardWhite,
                shape = RoundedCornerShape(22.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Text(
                        text = title.ifBlank { "Checklist" },
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )

                    if (checklist.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            checklist.forEach { item ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onToggleChecklistItem(item.id) }
                                        .padding(vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = if (item.isChecked) Icons.Default.CheckBox else Icons.Default.CheckBoxOutlineBlank,
                                        contentDescription = null,
                                        tint = if (item.isChecked) AccentBlue else TextSecondary
                                    )
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Text(
                                        text = item.text,
                                        fontSize = 16.sp,
                                        color = if (item.isChecked) TextSecondary else TextPrimary,
                                        textDecoration = if (item.isChecked) TextDecoration.LineThrough else TextDecoration.None
                                    )
                                }
                            }
                        }
                    }

                    if (!imageUri.isNullOrBlank()) {
                        AsyncImage(
                            model = Uri.parse(imageUri),
                            contentDescription = "Reminder attachment",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(200.dp)
                                .clip(RoundedCornerShape(14.dp))
                        )
                    }
                }
            }

            // Tappable Date/Time & Quick Reschedule card
            Surface(
                color = CardWhite,
                shape = RoundedCornerShape(22.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { openInstantDateTimePicker() }
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.AccessTime,
                            contentDescription = null,
                            tint = AccentBlue
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            val timeText = triggerMillis?.let { millis ->
                                val fmt = if (isAllDay) {
                                    SimpleDateFormat("EEE, MMM d, yyyy", Locale.getDefault())
                                } else {
                                    SimpleDateFormat("EEE, MMM d, yyyy • h:mm a", Locale.getDefault())
                                }
                                fmt.format(Date(millis))
                            } ?: "No reminder time set"
                            Text(
                                text = timeText,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (triggerMillis != null) AccentBlue else TextSecondary
                            )
                            Text(
                                text = "Tap to change date & time",
                                fontSize = 12.sp,
                                color = TextSecondary
                            )
                        }
                        Icon(
                            imageVector = Icons.Default.ChevronRight,
                            contentDescription = null,
                            tint = TextSecondary
                        )
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        AssistChip(
                            onClick = { onQuickReschedule(System.currentTimeMillis() + 15 * 60_000L) },
                            label = { Text("+15 min", fontSize = 12.sp) }
                        )
                        AssistChip(
                            onClick = { onQuickReschedule(System.currentTimeMillis() + 60 * 60_000L) },
                            label = { Text("+1 hour", fontSize = 12.sp) }
                        )
                        AssistChip(
                            onClick = {
                                val cal = Calendar.getInstance().apply {
                                    add(Calendar.DAY_OF_YEAR, 1)
                                    set(Calendar.HOUR_OF_DAY, 9)
                                    set(Calendar.MINUTE, 0)
                                    set(Calendar.SECOND, 0)
                                }
                                onQuickReschedule(cal.timeInMillis)
                            },
                            label = { Text("Tomorrow 9 AM", fontSize = 12.sp) }
                        )
                    }

                    if (repeatRule.unit != RepeatUnit.NONE) {
                        HorizontalDivider(color = DividerGray)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Repeat, contentDescription = null, tint = TextSecondary)
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(
                                text = repeatRule.getSummaryText(triggerMillis),
                                fontSize = 14.sp,
                                color = TextPrimary
                            )
                        }
                    }

                    if (placeName.isNotBlank()) {
                        HorizontalDivider(color = DividerGray)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.LocationOn, contentDescription = null, tint = TextSecondary)
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(text = placeName, fontSize = 15.sp, color = TextPrimary)
                        }
                    }

                    HorizontalDivider(color = DividerGray)

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.NotificationsActive, contentDescription = null, tint = TextSecondary)
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(
                            text = "Alert strength: ${alertStrength.label}",
                            fontSize = 15.sp,
                            color = TextPrimary
                        )
                    }

                    HorizontalDivider(color = DividerGray)

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(12.dp)
                                .clip(CircleShape)
                                .background(Color(categoryColor))
                        )
                        Spacer(modifier = Modifier.width(14.dp))
                        Text(text = categoryName, fontSize = 15.sp, color = TextPrimary)
                    }
                }
            }

            val modFmt = SimpleDateFormat("MMM d, yyyy h:mm a", Locale.getDefault())
            Text(
                text = "Last modified: ${modFmt.format(Date(lastModifiedMillis))}",
                fontSize = 12.sp,
                color = TextSecondary,
                modifier = Modifier.padding(horizontal = 8.dp)
            )

            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

@Composable
private fun DetailBottomAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    tint: Color = TextPrimary,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 6.dp)
    ) {
        Icon(imageVector = icon, contentDescription = label, tint = tint, modifier = Modifier.size(22.dp))
        Spacer(modifier = Modifier.height(4.dp))
        Text(text = label, fontSize = 12.sp, color = tint, fontWeight = FontWeight.Medium)
    }
}
