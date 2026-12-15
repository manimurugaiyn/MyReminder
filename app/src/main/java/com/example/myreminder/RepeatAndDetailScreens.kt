package com.example.myreminder

import android.app.DatePickerDialog
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.VolumeUp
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
import androidx.compose.ui.window.Dialog
import java.text.SimpleDateFormat
import java.util.*

@OptIn(ExperimentalLayoutApi::class)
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
    var selectedMonthDays by remember { mutableStateOf(currentRule.selectedMonthDays.toSet()) }
    var durationType by remember { mutableStateOf(currentRule.durationType) }
    var repeatCountText by remember { mutableStateOf(currentRule.repeatCount.coerceAtLeast(1).toString()) }
    var untilMillis by remember {
        mutableStateOf(
            currentRule.repeatUntilMillis ?: (baseTimeMillis + 30L * 24 * 3600 * 1000L)
        )
    }
    var showDateGridDialog by remember { mutableStateOf(false) }

    val baseCal = remember(baseTimeMillis) {
        Calendar.getInstance().apply { timeInMillis = baseTimeMillis }
    }
    val dayOfMonth = baseCal.get(Calendar.DAY_OF_MONTH)
    val nthWeekInMonth = baseCal.get(Calendar.DAY_OF_WEEK_IN_MONTH)
    val dayOfWeekName = SimpleDateFormat("EEEE", Locale.getDefault()).format(baseCal.time)

    fun buildRule(): RepeatRule {
        val interval = intervalText.toIntOrNull()?.coerceAtLeast(1) ?: 1
        val count = repeatCountText.toIntOrNull()?.coerceAtLeast(1) ?: 5
        return RepeatRule(
            unit = selectedUnit,
            interval = interval,
            monthlyMode = monthlyMode,
            selectedMonthDays = selectedMonthDays.toList().sorted(),
            durationType = durationType,
            repeatCount = count,
            repeatUntilMillis = if (durationType == RepeatDurationType.UNTIL_DATE) untilMillis else null,
            completedOccurrences = 0
        )
    }

    val previewRule = buildRule()

    Scaffold(
        containerColor = BgGray,
        topBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(BgGray)
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { onSaveRule(previewRule) }) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Save and back",
                            tint = TextPrimary
                        )
                    }
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "Repeat",
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )
                }

                Text(
                    text = if (selectedUnit == RepeatUnit.NONE) {
                        "This reminder will not repeat."
                    } else {
                        "This reminder will repeat ${previewRule.getSummaryText(baseTimeMillis).lowercase(Locale.getDefault())}."
                    },
                    fontSize = 15.sp,
                    color = TextSecondary,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 6.dp)
                )
            }
        }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
        ) {
            Surface(
                color = CardWhite,
                shape = RoundedCornerShape(22.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(vertical = 8.dp)) {
                    RepeatUnit.entries.forEachIndexed { idx, unit ->
                        val isSelected = selectedUnit == unit
                        Column {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { selectedUnit = unit }
                                    .padding(horizontal = 20.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(22.dp)
                                        .border(
                                            width = if (isSelected) 6.dp else 1.5.dp,
                                            color = if (isSelected) AccentBlue else Color(0xFFBDBDBD),
                                            shape = CircleShape
                                        )
                                )
                                Spacer(modifier = Modifier.width(16.dp))

                                if (unit == RepeatUnit.NONE) {
                                    Text(
                                        text = "Don't repeat",
                                        fontSize = 17.sp,
                                        color = TextPrimary
                                    )
                                } else {
                                    Text(
                                        text = "Every ",
                                        fontSize = 17.sp,
                                        color = TextPrimary
                                    )
                                    Box(
                                        modifier = Modifier
                                            .width(42.dp)
                                            .padding(horizontal = 4.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        BasicTextField(
                                            value = if (isSelected) intervalText else "1",
                                            onValueChange = { raw ->
                                                selectedUnit = unit
                                                intervalText = raw.filter { it.isDigit() }.take(3)
                                            },
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                            textStyle = TextStyle(
                                                fontSize = 17.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = if (isSelected) AccentBlue else TextPrimary,
                                                textAlign = TextAlign.Center
                                            ),
                                            singleLine = true,
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                        HorizontalDivider(
                                            color = if (isSelected) AccentBlue else Color(0xFFBDBDBD),
                                            thickness = 1.5.dp,
                                            modifier = Modifier.align(Alignment.BottomCenter)
                                        )
                                    }
                                    val countNum = if (isSelected) (intervalText.toIntOrNull() ?: 1) else 1
                                    Text(
                                        text = " ${if (countNum == 1) unit.label else unit.plural}",
                                        fontSize = 17.sp,
                                        color = TextPrimary
                                    )
                                }
                            }

                            if (unit == RepeatUnit.MONTH && isSelected) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 52.dp, end = 20.dp, bottom = 12.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    MonthlyOptionPill(
                                        text = "Repeat on the ${RepeatRule.ordinal(dayOfMonth)}",
                                        isSelected = monthlyMode == MonthlyMode.ON_DAY_OF_MONTH,
                                        onClick = { monthlyMode = MonthlyMode.ON_DAY_OF_MONTH }
                                    )
                                    MonthlyOptionPill(
                                        text = "Repeat on the ${RepeatRule.ordinal(nthWeekInMonth)} $dayOfWeekName",
                                        isSelected = monthlyMode == MonthlyMode.ON_NTH_WEEKDAY,
                                        onClick = { monthlyMode = MonthlyMode.ON_NTH_WEEKDAY }
                                    )
                                    val customDatesLabel = if (selectedMonthDays.isEmpty()) {
                                        "Select dates to repeat"
                                    } else {
                                        "Dates: ${selectedMonthDays.sorted().joinToString(", ") { RepeatRule.ordinal(it) }}"
                                    }
                                    MonthlyOptionPill(
                                        text = customDatesLabel,
                                        isSelected = monthlyMode == MonthlyMode.SPECIFIC_DATES,
                                        onClick = {
                                            monthlyMode = MonthlyMode.SPECIFIC_DATES
                                            if (selectedMonthDays.isEmpty()) {
                                                selectedMonthDays = setOf(dayOfMonth)
                                            }
                                            showDateGridDialog = true
                                        }
                                    )
                                }
                            }

                            if (idx < RepeatUnit.entries.lastIndex) {
                                HorizontalDivider(
                                    color = DividerGray,
                                    modifier = Modifier.padding(start = 56.dp, end = 20.dp)
                                )
                            }
                        }
                    }
                }
            }

            if (selectedUnit != RepeatUnit.NONE) {
                Spacer(modifier = Modifier.height(20.dp))
                Text(
                    text = "Duration",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary,
                    modifier = Modifier.padding(start = 8.dp, bottom = 8.dp)
                )

                Surface(
                    color = CardWhite,
                    shape = RoundedCornerShape(22.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(vertical = 8.dp)) {
                        DurationRadioRow(
                            isSelected = durationType == RepeatDurationType.FOREVER,
                            label = "Forever",
                            onClick = { durationType = RepeatDurationType.FOREVER }
                        )
                        HorizontalDivider(color = DividerGray, modifier = Modifier.padding(start = 56.dp, end = 20.dp))

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { durationType = RepeatDurationType.COUNT }
                                .padding(horizontal = 20.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(22.dp)
                                    .border(
                                        width = if (durationType == RepeatDurationType.COUNT) 6.dp else 1.5.dp,
                                        color = if (durationType == RepeatDurationType.COUNT) AccentBlue else Color(0xFFBDBDBD),
                                        shape = CircleShape
                                    )
                            )
                            Spacer(modifier = Modifier.width(16.dp))
                            Text(
                                text = "Specific number of times",
                                fontSize = 17.sp,
                                color = TextPrimary,
                                modifier = Modifier.weight(1f)
                            )
                            if (durationType == RepeatDurationType.COUNT) {
                                OutlinedTextField(
                                    value = repeatCountText,
                                    onValueChange = { repeatCountText = it.filter { c -> c.isDigit() }.take(3) },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    singleLine = true,
                                    modifier = Modifier.width(72.dp),
                                    shape = RoundedCornerShape(12.dp)
                                )
                            }
                        }

                        HorizontalDivider(color = DividerGray, modifier = Modifier.padding(start = 56.dp, end = 20.dp))

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    durationType = RepeatDurationType.UNTIL_DATE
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
                                .padding(horizontal = 20.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(22.dp)
                                    .border(
                                        width = if (durationType == RepeatDurationType.UNTIL_DATE) 6.dp else 1.5.dp,
                                        color = if (durationType == RepeatDurationType.UNTIL_DATE) AccentBlue else Color(0xFFBDBDBD),
                                        shape = CircleShape
                                    )
                            )
                            Spacer(modifier = Modifier.width(16.dp))
                            Text(
                                text = "Until",
                                fontSize = 17.sp,
                                color = TextPrimary,
                                modifier = Modifier.weight(1f)
                            )
                            if (durationType == RepeatDurationType.UNTIL_DATE) {
                                val untilFmt = SimpleDateFormat("MMM d, yyyy", Locale.getDefault()).format(Date(untilMillis))
                                Text(
                                    text = untilFmt,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = AccentBlue
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(32.dp))
        }
    }

    if (showDateGridDialog) {
        Dialog(onDismissRequest = { showDateGridDialog = false }) {
            Surface(
                color = CardWhite,
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(20.dp)) {
                    Text(
                        text = "Select dates of month",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        for (day in 1..31) {
                            val picked = selectedMonthDays.contains(day)
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(CircleShape)
                                    .background(if (picked) AccentBlue else BgGray)
                                    .clickable {
                                        selectedMonthDays = if (picked && selectedMonthDays.size > 1) {
                                            selectedMonthDays - day
                                        } else {
                                            selectedMonthDays + day
                                        }
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = day.toString(),
                                    color = if (picked) Color.White else TextPrimary,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(16.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        TextButton(onClick = { showDateGridDialog = false }) {
                            Text("Done", color = AccentBlue, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MonthlyOptionPill(
    text: String,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        color = CardWhite,
        shape = RoundedCornerShape(22.dp),
        border = BorderStroke(
            width = if (isSelected) 1.5.dp else 1.dp,
            color = if (isSelected) AccentBlue else Color(0xFFD0D0D0)
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Text(
            text = text,
            fontSize = 15.sp,
            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (isSelected) AccentBlue else TextSecondary,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 11.dp)
        )
    }
}

@Composable
private fun DurationRadioRow(
    isSelected: Boolean,
    label: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(22.dp)
                .border(
                    width = if (isSelected) 6.dp else 1.5.dp,
                    color = if (isSelected) AccentBlue else Color(0xFFBDBDBD),
                    shape = CircleShape
                )
        )
        Spacer(modifier = Modifier.width(16.dp))
        Text(text = label, fontSize = 17.sp, color = TextPrimary)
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
    onBack: () -> Unit,
    onComplete: () -> Unit,
    onEdit: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit
) {
    Scaffold(
        containerColor = CardWhite,
        topBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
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
                        contentDescription = "Favorite",
                        tint = if (isStarred) Color(0xFFFFB300) else TextPrimary,
                        modifier = Modifier.size(26.dp)
                    )
                }
            }
        },
        bottomBar = {
            Surface(
                color = CardWhite,
                shadowElevation = 6.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceAround
                ) {
                    BottomActionItem(
                        icon = Icons.Default.Check,
                        label = "Complete",
                        onClick = onComplete
                    )
                    BottomActionItem(
                        icon = Icons.Outlined.Edit,
                        label = "Edit",
                        onClick = onEdit
                    )
                    BottomActionItem(
                        icon = Icons.Outlined.Share,
                        label = "Share",
                        onClick = onShare
                    )
                    BottomActionItem(
                        icon = Icons.Outlined.Delete,
                        label = "Delete",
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
                .padding(horizontal = 24.dp)
        ) {
            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = title.ifBlank { "Reminder" },
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
                color = TextPrimary
            )

            if (checklist.isNotEmpty()) {
                Spacer(modifier = Modifier.height(14.dp))
                checklist.forEach { item ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onToggleChecklistItem(item.id) }
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(20.dp)
                                .clip(CircleShape)
                                .border(1.5.dp, Color(0xFF9E9E9E), CircleShape)
                                .background(if (item.isChecked) AccentBlue else Color.Transparent),
                            contentAlignment = Alignment.Center
                        ) {
                            if (item.isChecked) {
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(12.dp)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(
                            text = item.text,
                            fontSize = 17.sp,
                            color = if (item.isChecked) TextSecondary else TextPrimary,
                            textDecoration = if (item.isChecked) TextDecoration.LineThrough else TextDecoration.None
                        )
                    }
                }
            }

            if (imageUri != null) {
                Spacer(modifier = Modifier.height(14.dp))
                Surface(
                    color = BgGray,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Outlined.Image, contentDescription = null, tint = AccentBlue)
                        Spacer(modifier = Modifier.width(10.dp))
                        Text("Image attachment linked", fontSize = 15.sp, color = TextPrimary)
                    }
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            if (triggerMillis != null) {
                val fmt = if (isAllDay) {
                    SimpleDateFormat("EEE, MMM d", Locale.getDefault())
                } else {
                    SimpleDateFormat("EEE, MMM d, h:mm a", Locale.getDefault())
                }
                DetailInfoRow(
                    icon = Icons.Outlined.CalendarToday,
                    iconTint = TextSecondary,
                    text = fmt.format(Date(triggerMillis))
                )
                HorizontalDivider(color = DividerGray)
            }

            if (repeatRule.unit != RepeatUnit.NONE) {
                DetailInfoRow(
                    icon = Icons.Default.Repeat,
                    iconTint = TextSecondary,
                    text = repeatRule.getSummaryText(triggerMillis)
                )
                HorizontalDivider(color = DividerGray)
            }

            if (placeName.isNotBlank()) {
                DetailInfoRow(
                    icon = Icons.Outlined.LocationOn,
                    iconTint = TextSecondary,
                    text = placeName
                )
                HorizontalDivider(color = DividerGray)
            }

            if (triggerMillis != null) {
                DetailInfoRow(
                    icon = Icons.AutoMirrored.Filled.VolumeUp,
                    iconTint = TextSecondary,
                    text = alertStrength.label
                )
                HorizontalDivider(color = DividerGray)
            }

            DetailInfoRow(
                icon = Icons.Default.Notifications,
                iconTint = Color(categoryColor),
                text = categoryName
            )
            HorizontalDivider(color = DividerGray)

            Spacer(modifier = Modifier.height(16.dp))

            val modifiedFmt = SimpleDateFormat("MM/dd/yy", Locale.getDefault()).format(Date(lastModifiedMillis))
            Text(
                text = "Last modified: $modifiedFmt",
                fontSize = 14.sp,
                color = TextSecondary,
                modifier = Modifier.fillMaxWidth(),
                textAlign = TextAlign.End
            )
        }
    }
}

@Composable
private fun DetailInfoRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    iconTint: Color,
    text: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 18.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(22.dp))
        Spacer(modifier = Modifier.width(16.dp))
        Text(text = text, fontSize = 17.sp, color = TextPrimary)
    }
}

@Composable
private fun BottomActionItem(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(imageVector = icon, contentDescription = label, tint = TextPrimary, modifier = Modifier.size(24.dp))
        Spacer(modifier = Modifier.height(4.dp))
        Text(text = label, fontSize = 13.sp, color = TextPrimary)
    }
}
