package com.example.myreminder

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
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
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.DateFormatSymbols
import java.text.SimpleDateFormat
import java.util.*

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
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
    val dayOfWeek = baseCal.get(Calendar.DAY_OF_WEEK)
    val weekOfMonth = ((dayOfMonth - 1) / 7) + 1
    val monthZeroIndexed = baseCal.get(Calendar.MONTH)
    val monthFullName = DateFormatSymbols.getInstance().months[monthZeroIndexed]
    val monthShortName = DateFormatSymbols.getInstance().shortMonths[monthZeroIndexed]
    val dayName = DateFormatSymbols.getInstance().weekdays[dayOfWeek]

    var selectedUnit by remember {
        mutableStateOf(if (currentRule.unit == RepeatUnit.NONE) RepeatUnit.WEEK else currentRule.unit)
    }
    var isDontRepeat by remember { mutableStateOf(currentRule.unit == RepeatUnit.NONE) }
    var intervalText by remember { mutableStateOf(currentRule.interval.coerceAtLeast(1).toString()) }
    var weekDays by remember {
        mutableStateOf(
            if (currentRule.weekDays.isNotEmpty()) currentRule.weekDays.toSet()
            else setOf(dayOfWeek)
        )
    }
    var monthlyMode by remember { mutableStateOf(currentRule.monthlyMode) }
    var specificMonthDates by remember {
        mutableStateOf(
            if (currentRule.specificMonthDates.isNotEmpty()) currentRule.specificMonthDates.toSet()
            else setOf(dayOfMonth)
        )
    }
    var yearlyMode by remember { mutableStateOf(currentRule.yearlyMode) }
    var yearlyMonths by remember {
        mutableStateOf(
            if (currentRule.yearlyMonths.isNotEmpty()) currentRule.yearlyMonths.toSet()
            else setOf(monthZeroIndexed + 1)
        )
    }
    var durationType by remember { mutableStateOf(currentRule.durationType) }
    var durationCountText by remember { mutableStateOf(currentRule.durationCount.coerceAtLeast(1).toString()) }
    var untilDateMillis by remember {
        mutableStateOf(
            currentRule.untilDateMillis ?: Calendar.getInstance().apply {
                timeInMillis = baseTimeMillis
                add(Calendar.MONTH, 3)
            }.timeInMillis
        )
    }

    var showDateGridDialog by remember { mutableStateOf(false) }
    var showMonthGridDialog by remember { mutableStateOf(false) }

    fun buildCurrentRule(): RepeatRule {
        val parsedInterval = intervalText.toIntOrNull()?.coerceAtLeast(1) ?: 1
        val parsedCount = durationCountText.toIntOrNull()?.coerceAtLeast(1) ?: 5
        return RepeatRule(
            unit = if (isDontRepeat) RepeatUnit.NONE else selectedUnit,
            interval = parsedInterval,
            weekDays = weekDays.toList().sorted(),
            monthlyMode = monthlyMode,
            specificMonthDates = specificMonthDates.toList().sorted(),
            yearlyMode = yearlyMode,
            yearlyMonths = yearlyMonths.toList().sorted(),
            durationType = durationType,
            durationCount = parsedCount,
            untilDateMillis = if (durationType == RepeatDurationType.UNTIL) untilDateMillis else null
        )
    }

    val previewRule = buildCurrentRule()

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
                IconButton(onClick = { onSaveRule(buildCurrentRule()) }) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Save Repeat",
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
                TextButton(onClick = { onSaveRule(buildCurrentRule()) }) {
                    Text(
                        text = "Done",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = AccentBlue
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
                .padding(horizontal = 18.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(
                text = if (previewRule.unit == RepeatUnit.NONE) {
                    "This reminder will not repeat."
                } else {
                    "This reminder will repeat ${previewRule.getSummaryText(baseTimeMillis).lowercase(Locale.getDefault())}."
                },
                fontSize = 15.sp,
                color = TextSecondary,
                modifier = Modifier.padding(horizontal = 6.dp)
            )

            Surface(
                color = CardWhite,
                shape = RoundedCornerShape(22.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    // Don't repeat
                    RepeatUnitRow(
                        selected = isDontRepeat,
                        onSelect = { isDontRepeat = true }
                    ) {
                        Text(
                            text = "Don't repeat",
                            fontSize = 17.sp,
                            color = TextPrimary
                        )
                    }

                    HorizontalDivider(color = DividerGray, modifier = Modifier.padding(horizontal = 18.dp))

                    // Minute, Hour, Day, Week, Month, Year
                    val units = listOf(
                        RepeatUnit.MINUTE to "minute",
                        RepeatUnit.HOUR to "hour",
                        RepeatUnit.DAY to "day",
                        RepeatUnit.WEEK to "week",
                        RepeatUnit.MONTH to "month",
                        RepeatUnit.YEAR to "year"
                    )

                    units.forEachIndexed { idx, (unit, singularLabel) ->
                        val isRowSelected = !isDontRepeat && selectedUnit == unit
                        RepeatUnitRow(
                            selected = isRowSelected,
                            onSelect = {
                                isDontRepeat = false
                                selectedUnit = unit
                            }
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = "Every",
                                    fontSize = 17.sp,
                                    color = TextPrimary
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Box(
                                    modifier = Modifier
                                        .width(42.dp)
                                        .padding(bottom = 2.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    BasicTextField(
                                        value = if (isRowSelected) intervalText else "1",
                                        onValueChange = { raw ->
                                            isDontRepeat = false
                                            selectedUnit = unit
                                            intervalText = raw.filter { it.isDigit() }.take(3)
                                        },
                                        textStyle = TextStyle(
                                            fontSize = 17.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = if (isRowSelected) AccentBlue else TextPrimary,
                                            textAlign = TextAlign.Center
                                        ),
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    HorizontalDivider(
                                        color = if (isRowSelected) AccentBlue else TextSecondary,
                                        thickness = 1.5.dp,
                                        modifier = Modifier.align(Alignment.BottomCenter)
                                    )
                                }
                                Spacer(modifier = Modifier.width(10.dp))
                                val countNum = if (isRowSelected) (intervalText.toIntOrNull() ?: 1) else 1
                                Text(
                                    text = if (countNum > 1) "${singularLabel}s" else singularLabel,
                                    fontSize = 17.sp,
                                    color = TextPrimary
                                )
                            }
                        }

                        // Sub-options for Week: S M T W T F S circles
                        if (isRowSelected && unit == RepeatUnit.WEEK) {
                            val dayItems = listOf(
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
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                dayItems.forEach { (calDay, letter) ->
                                    val active = weekDays.contains(calDay)
                                    Box(
                                        modifier = Modifier
                                            .size(38.dp)
                                            .clip(CircleShape)
                                            .background(if (active) AccentBlue.copy(alpha = 0.12f) else Color.Transparent)
                                            .border(
                                                width = if (active) 1.5.dp else 0.dp,
                                                color = if (active) AccentBlue else Color.Transparent,
                                                shape = CircleShape
                                            )
                                            .clickable {
                                                weekDays = if (active && weekDays.size > 1) {
                                                    weekDays - calDay
                                                } else {
                                                    weekDays + calDay
                                                }
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = letter,
                                            fontSize = 15.sp,
                                            fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                                            color = if (active) AccentBlue else TextPrimary
                                        )
                                    }
                                }
                            }
                        }

                        // Sub-options for Month: 3 pill buttons matching Samsung Reminder
                        if (isRowSelected && unit == RepeatUnit.MONTH) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 24.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                RepeatOptionPill(
                                    text = "Repeat on the ${dayOfMonth.ordinalSuffix()}",
                                    selected = monthlyMode == MonthlyMode.DAY_OF_MONTH,
                                    onClick = { monthlyMode = MonthlyMode.DAY_OF_MONTH }
                                )
                                RepeatOptionPill(
                                    text = "Repeat on the ${weekOfMonth.ordinalSuffix()} $dayName",
                                    selected = monthlyMode == MonthlyMode.NTH_WEEKDAY,
                                    onClick = { monthlyMode = MonthlyMode.NTH_WEEKDAY }
                                )
                                val datesLabel = if (monthlyMode == MonthlyMode.SPECIFIC_DATES && specificMonthDates.isNotEmpty()) {
                                    "Repeat on the ${specificMonthDates.sorted().joinToString(", ") { it.ordinalSuffix() }}"
                                } else {
                                    "Select dates to repeat"
                                }
                                RepeatOptionPill(
                                    text = datesLabel,
                                    selected = monthlyMode == MonthlyMode.SPECIFIC_DATES,
                                    onClick = {
                                        monthlyMode = MonthlyMode.SPECIFIC_DATES
                                        showDateGridDialog = true
                                    }
                                )
                            }
                        }

                        // Sub-options for Year: 3 pill buttons matching Samsung Reminder
                        if (isRowSelected && unit == RepeatUnit.YEAR) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 24.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                RepeatOptionPill(
                                    text = "Repeat on $monthShortName ${dayOfMonth.ordinalSuffix()}",
                                    selected = yearlyMode == YearlyMode.DATE_OF_YEAR,
                                    onClick = { yearlyMode = YearlyMode.DATE_OF_YEAR }
                                )
                                RepeatOptionPill(
                                    text = "Repeat on the ${weekOfMonth.ordinalSuffix()} $dayName of $monthShortName",
                                    selected = yearlyMode == YearlyMode.NTH_WEEKDAY_OF_MONTH,
                                    onClick = { yearlyMode = YearlyMode.NTH_WEEKDAY_OF_MONTH }
                                )
                                val monthsLabel = if (yearlyMode == YearlyMode.SPECIFIC_MONTHS && yearlyMonths.isNotEmpty()) {
                                    val shortNames = DateFormatSymbols.getInstance().shortMonths
                                    val picked = yearlyMonths.sorted().mapNotNull { shortNames.getOrNull(it - 1) }
                                    "Repeat in ${picked.joinToString(", ")} on the ${dayOfMonth.ordinalSuffix()}"
                                } else {
                                    "Select months to repeat on the ${dayOfMonth.ordinalSuffix()} day"
                                }
                                RepeatOptionPill(
                                    text = monthsLabel,
                                    selected = yearlyMode == YearlyMode.SPECIFIC_MONTHS,
                                    onClick = {
                                        yearlyMode = YearlyMode.SPECIFIC_MONTHS
                                        showMonthGridDialog = true
                                    }
                                )
                            }
                        }

                        if (idx < units.lastIndex) {
                            HorizontalDivider(color = DividerGray, modifier = Modifier.padding(horizontal = 18.dp))
                        }
                    }
                }
            }

            if (!isDontRepeat) {
                Text(
                    text = "Duration",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary,
                    modifier = Modifier.padding(start = 6.dp)
                )

                Surface(
                    color = CardWhite,
                    shape = RoundedCornerShape(22.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        RepeatUnitRow(
                            selected = durationType == RepeatDurationType.FOREVER,
                            onSelect = { durationType = RepeatDurationType.FOREVER }
                        ) {
                            Text("Forever", fontSize = 17.sp, color = TextPrimary)
                        }

                        HorizontalDivider(color = DividerGray, modifier = Modifier.padding(horizontal = 18.dp))

                        RepeatUnitRow(
                            selected = durationType == RepeatDurationType.COUNT,
                            onSelect = { durationType = RepeatDurationType.COUNT }
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("Specific number of times", fontSize = 17.sp, color = TextPrimary)
                                if (durationType == RepeatDurationType.COUNT) {
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Box(
                                        modifier = Modifier.width(48.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        BasicTextField(
                                            value = durationCountText,
                                            onValueChange = { raw ->
                                                durationCountText = raw.filter { it.isDigit() }.take(3)
                                            },
                                            textStyle = TextStyle(
                                                fontSize = 17.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = AccentBlue,
                                                textAlign = TextAlign.Center
                                            ),
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                            singleLine = true,
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                        HorizontalDivider(
                                            color = AccentBlue,
                                            thickness = 1.5.dp,
                                            modifier = Modifier.align(Alignment.BottomCenter)
                                        )
                                    }
                                }
                            }
                        }

                        HorizontalDivider(color = DividerGray, modifier = Modifier.padding(horizontal = 18.dp))

                        RepeatUnitRow(
                            selected = durationType == RepeatDurationType.UNTIL,
                            onSelect = {
                                durationType = RepeatDurationType.UNTIL
                                val cal = Calendar.getInstance().apply { timeInMillis = untilDateMillis }
                                DatePickerDialog(
                                    context,
                                    { _, y, m, d ->
                                        val picked = Calendar.getInstance().apply {
                                            set(y, m, d, 23, 59, 59)
                                        }
                                        untilDateMillis = picked.timeInMillis
                                    },
                                    cal.get(Calendar.YEAR),
                                    cal.get(Calendar.MONTH),
                                    cal.get(Calendar.DAY_OF_MONTH)
                                ).show()
                            }
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("Until", fontSize = 17.sp, color = TextPrimary)
                                if (durationType == RepeatDurationType.UNTIL) {
                                    Spacer(modifier = Modifier.width(12.dp))
                                    val fmt = SimpleDateFormat("MMM d, yyyy", Locale.getDefault())
                                    Text(
                                        text = fmt.format(Date(untilDateMillis)),
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = AccentBlue
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(24.dp))
        }
    }

    if (showDateGridDialog) {
        AlertDialog(
            onDismissRequest = { showDateGridDialog = false },
            title = { Text("Select dates to repeat", fontWeight = FontWeight.Bold) },
            text = {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(7),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.heightIn(max = 280.dp)
                ) {
                    items((1..31).toList()) { dateNum ->
                        val active = specificMonthDates.contains(dateNum)
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(if (active) AccentBlue else BgGray)
                                .clickable {
                                    specificMonthDates = if (active && specificMonthDates.size > 1) {
                                        specificMonthDates - dateNum
                                    } else {
                                        specificMonthDates + dateNum
                                    }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = dateNum.toString(),
                                fontSize = 13.sp,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                                color = if (active) Color.White else TextPrimary
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showDateGridDialog = false }) {
                    Text("Done", fontWeight = FontWeight.Bold, color = AccentBlue)
                }
            }
        )
    }

    if (showMonthGridDialog) {
        val shortMonths = DateFormatSymbols.getInstance().shortMonths
        AlertDialog(
            onDismissRequest = { showMonthGridDialog = false },
            title = { Text("Select months (${dayOfMonth.ordinalSuffix()} day)", fontWeight = FontWeight.Bold) },
            text = {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(4),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.heightIn(max = 220.dp)
                ) {
                    items((1..12).toList()) { mNum ->
                        val active = yearlyMonths.contains(mNum)
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(14.dp))
                                .background(if (active) AccentBlue else BgGray)
                                .clickable {
                                    yearlyMonths = if (active && yearlyMonths.size > 1) {
                                        yearlyMonths - mNum
                                    } else {
                                        yearlyMonths + mNum
                                    }
                                }
                                .padding(vertical = 10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = shortMonths.getOrNull(mNum - 1) ?: mNum.toString(),
                                fontSize = 14.sp,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                                color = if (active) Color.White else TextPrimary
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showMonthGridDialog = false }) {
                    Text("Done", fontWeight = FontWeight.Bold, color = AccentBlue)
                }
            }
        )
    }
}

@Composable
private fun RepeatUnitRow(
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
                    width = if (selected) 6.dp else 1.5.dp,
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
private fun RepeatOptionPill(
    text: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(50),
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
            color = if (selected) AccentBlue else TextSecondary,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 11.dp)
        )
    }
}

@Composable
private fun RememberedUriImage(
    uriString: String,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val bitmap: ImageBitmap? = remember(uriString) {
        try {
            val uri = Uri.parse(uriString)
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream)?.asImageBitmap()
            }
        } catch (_: Exception) {
            null
        }
    }
    if (bitmap != null) {
        Image(
            bitmap = bitmap,
            contentDescription = "Reminder image",
            contentScale = ContentScale.Crop,
            modifier = modifier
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

    fun openDirectDateTimePicker() {
        val cal = Calendar.getInstance().apply {
            timeInMillis = triggerMillis ?: (System.currentTimeMillis() + 3_600_000L)
        }
        DatePickerDialog(
            context,
            { _, year, month, day ->
                TimePickerDialog(
                    context,
                    { _, hour, minute ->
                        val updated = Calendar.getInstance().apply {
                            set(year, month, day, hour, minute, 0)
                            set(Calendar.MILLISECOND, 0)
                        }
                        onQuickReschedule(updated.timeInMillis)
                    },
                    cal.get(Calendar.HOUR_OF_DAY),
                    cal.get(Calendar.MINUTE),
                    false
                ).show()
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
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                IconButton(onClick = onBack) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                        tint = TextPrimary
                    )
                }
                IconButton(onClick = onToggleStar) {
                    Icon(
                        imageVector = if (isStarred) Icons.Default.Star else Icons.Outlined.StarBorder,
                        contentDescription = "Star",
                        tint = if (isStarred) Color(0xFFFFB300) else TextPrimary
                    )
                }
            }
        },
        bottomBar = {
            Surface(
                color = BgGray,
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(vertical = 8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    DetailBottomAction(Icons.Outlined.CheckCircle, "Complete", onComplete)
                    DetailBottomAction(Icons.Outlined.Edit, "Edit", onEdit)
                    DetailBottomAction(Icons.Outlined.Share, "Share", onShare)
                    DetailBottomAction(Icons.Outlined.Delete, "Delete", onDelete)
                }
            }
        }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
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
                        text = title.ifBlank { "Untitled reminder" },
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
                                    Checkbox(
                                        checked = item.isChecked,
                                        onCheckedChange = { onToggleChecklistItem(item.id) }
                                    )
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
                        RememberedUriImage(
                            uriString = imageUri,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(180.dp)
                                .clip(RoundedCornerShape(14.dp))
                        )
                    }

                    HorizontalDivider(color = DividerGray)

                    // Tappable Date & Time Row
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { openDirectDateTimePicker() }
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Outlined.AccessTime, contentDescription = null, tint = AccentBlue)
                        Spacer(modifier = Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            if (triggerMillis != null) {
                                val fmt = if (isAllDay) {
                                    SimpleDateFormat("EEEE, MMM d, yyyy", Locale.getDefault())
                                } else {
                                    SimpleDateFormat("EEEE, MMM d, yyyy • h:mm a", Locale.getDefault())
                                }
                                Text(
                                    text = fmt.format(Date(triggerMillis)),
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = TextPrimary
                                )
                            } else {
                                Text(
                                    text = "Tap to set date & time",
                                    fontSize = 15.sp,
                                    color = AccentBlue
                                )
                            }
                            if (repeatRule.unit != RepeatUnit.NONE) {
                                Text(
                                    text = repeatRule.getSummaryText(triggerMillis),
                                    fontSize = 13.sp,
                                    color = TextSecondary
                                )
                            }
                        }
                        Icon(Icons.Default.Edit, contentDescription = "Change time", tint = TextSecondary, modifier = Modifier.size(16.dp))
                    }

                    // Quick-reschedule chips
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

                    if (placeName.isNotBlank()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.LocationOn, contentDescription = null, tint = TextSecondary)
                            Spacer(modifier = Modifier.width(14.dp))
                            Text(text = placeName, fontSize = 15.sp, color = TextPrimary)
                        }
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.NotificationsActive, contentDescription = null, tint = TextSecondary)
                        Spacer(modifier = Modifier.width(14.dp))
                        Text(text = "Alert: ${alertStrength.label}", fontSize = 15.sp, color = TextPrimary)
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(14.dp)
                                .clip(CircleShape)
                                .background(Color(categoryColor))
                        )
                        Spacer(modifier = Modifier.width(18.dp))
                        Text(text = categoryName, fontSize = 15.sp, color = TextPrimary)
                    }
                }
            }

            val modFmt = SimpleDateFormat("MMM d, yyyy 'at' h:mm a", Locale.getDefault())
            Text(
                text = "Last modified: ${modFmt.format(Date(lastModifiedMillis))}",
                fontSize = 12.sp,
                color = TextSecondary,
                modifier = Modifier.padding(start = 8.dp)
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
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 6.dp)
    ) {
        Icon(imageVector = icon, contentDescription = label, tint = TextPrimary, modifier = Modifier.size(22.dp))
        Spacer(modifier = Modifier.height(4.dp))
        Text(text = label, fontSize = 12.sp, color = TextPrimary)
    }
}
