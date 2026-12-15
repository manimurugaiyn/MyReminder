package com.example.myreminder

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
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
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.core.content.ContextCompat
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.*

val BgGray = Color(0xFFF6F6F6)
val CardWhite = Color(0xFFFFFFFF)
val AccentBlue = Color(0xFF2962FF)
val TextPrimary = Color(0xFF1A1A1A)
val TextSecondary = Color(0xFF6E6E73)
val PastTimeOrange = Color(0xFFD84315)
val DividerGray = Color(0xFFECECEC)

enum class AppScreen {
    HOME,
    EDIT,
    DETAIL,
    REPEAT
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AlarmScheduler.createNotificationChannels(this)

        setContent {
            MaterialTheme(
                colorScheme = lightColorScheme(
                    primary = AccentBlue,
                    background = BgGray,
                    surface = CardWhite
                )
            ) {
                MyReminderApp()
            }
        }
    }
}

@Composable
fun MyReminderApp() {
    val context = LocalContext.current
    val db = remember { ReminderDatabase.getInstance(context) }
    val dao = remember { db.reminderDao() }
    val converters = remember { Converters() }
    val scope = rememberCoroutineScope()

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    val activeReminders by dao.getActiveReminders().collectAsState(initial = emptyList())
    val completedReminders by dao.getCompletedReminders().collectAsState(initial = emptyList())
    val categories by dao.getAllCategories().collectAsState(initial = emptyList())

    var currentScreen by remember { mutableStateOf(AppScreen.HOME) }
    var selectedCategoryId by remember { mutableStateOf<Long?>(1L) } // 1L = My reminders
    var showCompleted by remember { mutableStateOf(false) }

    // Draft / Editing state
    var editingId by remember { mutableStateOf<Long?>(null) }
    var draftTitle by remember { mutableStateOf("") }
    var draftChecklist by remember { mutableStateOf<List<ChecklistItem>>(emptyList()) }
    var draftImageUri by remember { mutableStateOf<String?>(null) }
    var draftTriggerMillis by remember { mutableStateOf<Long?>(null) }
    var draftIsAllDay by remember { mutableStateOf(false) }
    var draftPlace by remember { mutableStateOf("") }
    var draftCategoryId by remember { mutableStateOf(1L) }
    var draftAlertStrength by remember { mutableStateOf(AlertStrength.LIGHT) }
    var draftRepeatRule by remember { mutableStateOf(RepeatRule()) }
    var draftIsStarred by remember { mutableStateOf(false) }
    var draftCreatedAt by remember { mutableStateOf(System.currentTimeMillis()) }
    var draftLastModified by remember { mutableStateOf(System.currentTimeMillis()) }

    fun openNewReminder(
        initialTitle: String = "",
        initialChecklist: List<ChecklistItem> = emptyList(),
        initialTimeMillis: Long? = null,
        initialPlace: String = "",
        initialImageUri: String? = null,
        initialCategoryId: Long = selectedCategoryId ?: 1L
    ) {
        editingId = null
        draftTitle = initialTitle
        draftChecklist = initialChecklist
        draftImageUri = initialImageUri
        draftTriggerMillis = initialTimeMillis
        draftIsAllDay = false
        draftPlace = initialPlace
        draftCategoryId = initialCategoryId
        draftAlertStrength = AlertStrength.LIGHT
        draftRepeatRule = RepeatRule()
        draftIsStarred = false
        draftCreatedAt = System.currentTimeMillis()
        draftLastModified = System.currentTimeMillis()
        currentScreen = AppScreen.EDIT
    }

    fun loadReminderIntoDraft(reminder: ReminderEntity) {
        editingId = reminder.id
        draftTitle = reminder.title
        draftChecklist = converters.jsonToChecklist(reminder.checklistJson)
        draftImageUri = reminder.imageUri
        draftTriggerMillis = reminder.triggerTimeMillis
        draftIsAllDay = reminder.isAllDay
        draftPlace = reminder.placeName ?: ""
        draftCategoryId = reminder.categoryId
        draftAlertStrength = reminder.alertStrength
        draftRepeatRule = converters.jsonToRepeatRule(reminder.repeatRuleJson)
        draftIsStarred = reminder.isStarred
        draftCreatedAt = reminder.createdAtMillis
        draftLastModified = reminder.lastModifiedMillis
    }

    fun saveDraftReminder() {
        val cleanChecklist = draftChecklist.filter { it.text.isNotBlank() }
        if (draftTitle.isBlank() && cleanChecklist.isEmpty()) {
            currentScreen = AppScreen.HOME
            return
        }
        val now = System.currentTimeMillis()
        val entity = ReminderEntity(
            id = editingId ?: 0L,
            title = draftTitle.trim(),
            checklistJson = converters.checklistToJson(cleanChecklist),
            imageUri = draftImageUri,
            triggerTimeMillis = draftTriggerMillis,
            isAllDay = draftIsAllDay,
            placeName = draftPlace.trim().ifBlank { null },
            categoryId = draftCategoryId,
            alertStrength = draftAlertStrength,
            repeatRuleJson = converters.repeatRuleToJson(draftRepeatRule),
            isStarred = draftIsStarred,
            isCompleted = false,
            createdAtMillis = draftCreatedAt,
            lastModifiedMillis = now
        )
        scope.launch {
            val savedId = dao.insertReminder(entity)
            val savedEntity = entity.copy(id = if (entity.id == 0L) savedId else entity.id)
            if (savedEntity.triggerTimeMillis != null) {
                AlarmScheduler.scheduleReminder(context, savedEntity)
            } else {
                AlarmScheduler.cancelReminder(context, savedEntity.id)
            }
            currentScreen = AppScreen.HOME
        }
    }

    when (currentScreen) {
        AppScreen.HOME -> {
            HomeScreen(
                activeReminders = activeReminders,
                completedReminders = completedReminders,
                categories = categories,
                selectedCategoryId = selectedCategoryId,
                showCompleted = showCompleted,
                converters = converters,
                onSelectCategory = { catId, completedFlag ->
                    selectedCategoryId = catId
                    showCompleted = completedFlag
                },
                onAddCategory = { name ->
                    scope.launch {
                        val newId = dao.insertCategory(
                            CategoryEntity(
                                name = name.trim(),
                                colorHex = 0xFF7E57C2,
                                iconType = "BELL"
                            )
                        )
                        selectedCategoryId = newId
                        showCompleted = false
                    }
                },
                onToggleComplete = { reminder ->
                    scope.launch {
                        val nextCompleted = !reminder.isCompleted
                        val updated = reminder.copy(
                            isCompleted = nextCompleted,
                            lastModifiedMillis = System.currentTimeMillis()
                        )
                        dao.updateReminder(updated)
                        if (nextCompleted) {
                            AlarmScheduler.cancelReminder(context, updated.id)
                        } else if (updated.triggerTimeMillis != null) {
                            AlarmScheduler.scheduleReminder(context, updated)
                        }
                    }
                },
                onOpenDetail = { reminder ->
                    loadReminderIntoDraft(reminder)
                    currentScreen = AppScreen.DETAIL
                },
                onQuickSave = { title, catId ->
                    if (title.isNotBlank()) {
                        scope.launch {
                            dao.insertReminder(
                                ReminderEntity(
                                    title = title.trim(),
                                    categoryId = catId
                                )
                            )
                        }
                    }
                },
                onExpandToFullEditor = { title, addChecklist, addTime, addPlace, imgUri, catId ->
                    val defaultTime = if (addTime) {
                        Calendar.getInstance().apply {
                            add(Calendar.HOUR_OF_DAY, 1)
                            set(Calendar.MINUTE, 0)
                            set(Calendar.SECOND, 0)
                        }.timeInMillis
                    } else null
                    val initialItems = if (addChecklist) listOf(ChecklistItem(text = "")) else emptyList()
                    openNewReminder(
                        initialTitle = title,
                        initialChecklist = initialItems,
                        initialTimeMillis = defaultTime,
                        initialPlace = if (addPlace) " " else "",
                        initialImageUri = imgUri,
                        initialCategoryId = catId
                    )
                }
            )
        }

        AppScreen.EDIT -> {
            CreateEditScreen(
                isEditing = editingId != null,
                title = draftTitle,
                onTitleChange = { draftTitle = it },
                checklist = draftChecklist,
                onChecklistChange = { draftChecklist = it },
                imageUri = draftImageUri,
                onImageUriChange = { draftImageUri = it },
                triggerMillis = draftTriggerMillis,
                onTriggerMillisChange = { draftTriggerMillis = it },
                isAllDay = draftIsAllDay,
                onIsAllDayChange = { draftIsAllDay = it },
                placeName = draftPlace,
                onPlaceNameChange = { draftPlace = it },
                categories = categories,
                selectedCategoryId = draftCategoryId,
                onCategorySelect = { draftCategoryId = it },
                alertStrength = draftAlertStrength,
                onAlertStrengthChange = { draftAlertStrength = it },
                repeatRule = draftRepeatRule,
                isStarred = draftIsStarred,
                onToggleStar = { draftIsStarred = !draftIsStarred },
                onOpenRepeatScreen = { currentScreen = AppScreen.REPEAT },
                onCancel = { currentScreen = AppScreen.HOME },
                onSave = { saveDraftReminder() }
            )
        }

        AppScreen.REPEAT -> {
            RepeatScreen(
                baseTimeMillis = draftTriggerMillis ?: System.currentTimeMillis(),
                currentRule = draftRepeatRule,
                onSaveRule = { newRule ->
                    draftRepeatRule = newRule
                    currentScreen = AppScreen.EDIT
                },
                onBack = { currentScreen = AppScreen.EDIT }
            )
        }

        AppScreen.DETAIL -> {
            DetailScreen(
                title = draftTitle,
                checklist = draftChecklist,
                imageUri = draftImageUri,
                triggerMillis = draftTriggerMillis,
                isAllDay = draftIsAllDay,
                placeName = draftPlace,
                categoryName = categories.firstOrNull { it.id == draftCategoryId }?.name ?: "My reminders",
                categoryColor = categories.firstOrNull { it.id == draftCategoryId }?.colorHex ?: 0xFFFF9800,
                alertStrength = draftAlertStrength,
                repeatRule = draftRepeatRule,
                isStarred = draftIsStarred,
                lastModifiedMillis = draftLastModified,
                onToggleStar = {
                    draftIsStarred = !draftIsStarred
                    editingId?.let { id ->
                        scope.launch {
                            dao.getReminderById(id)?.let {
                                dao.updateReminder(it.copy(isStarred = draftIsStarred))
                            }
                        }
                    }
                },
                onToggleChecklistItem = { itemId ->
                    draftChecklist = draftChecklist.map {
                        if (it.id == itemId) it.copy(isChecked = !it.isChecked) else it
                    }
                    editingId?.let { id ->
                        scope.launch {
                            dao.getReminderById(id)?.let {
                                dao.updateReminder(
                                    it.copy(
                                        checklistJson = converters.checklistToJson(draftChecklist),
                                        lastModifiedMillis = System.currentTimeMillis()
                                    )
                                )
                            }
                        }
                    }
                },
                onBack = { currentScreen = AppScreen.HOME },
                onComplete = {
                    editingId?.let { id ->
                        scope.launch {
                            dao.getReminderById(id)?.let {
                                dao.updateReminder(
                                    it.copy(
                                        isCompleted = true,
                                        lastModifiedMillis = System.currentTimeMillis()
                                    )
                                )
                                AlarmScheduler.cancelReminder(context, id)
                            }
                            currentScreen = AppScreen.HOME
                        }
                    }
                },
                onEdit = { currentScreen = AppScreen.EDIT },
                onShare = {
                    val shareText = buildString {
                        append(draftTitle)
                        if (draftChecklist.isNotEmpty()) {
                            append("
")
                            draftChecklist.forEach {
                                append(if (it.isChecked) "[x] " else "[ ] ")
                                append(it.text).append("
")
                            }
                        }
                        draftTriggerMillis?.let {
                            val fmt = SimpleDateFormat("EEE, MMM d, h:mm a", Locale.getDefault())
                            append("
Time: ").append(fmt.format(Date(it)))
                        }
                    }
                    val sendIntent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, shareText)
                    }
                    context.startActivity(Intent.createChooser(sendIntent, "Share reminder"))
                },
                onDelete = {
                    editingId?.let { id ->
                        scope.launch {
                            dao.getReminderById(id)?.let {
                                dao.deleteReminder(it)
                                AlarmScheduler.cancelReminder(context, id)
                            }
                            currentScreen = AppScreen.HOME
                        }
                    }
                }
            )
        }
    }
}
