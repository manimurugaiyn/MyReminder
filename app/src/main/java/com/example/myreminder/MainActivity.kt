package com.example.myreminder

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.speech.RecognizerIntent
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

val AccentBlue = Color(0xFF2979FF)

var BgGray by mutableStateOf(Color(0xFFF4F6F9))
var CardWhite by mutableStateOf(Color(0xFFFFFFFF))
var TextPrimary by mutableStateOf(Color(0xFF1A1C1E))
var TextSecondary by mutableStateOf(Color(0xFF5F6368))
var DividerGray by mutableStateOf(Color(0xFFE0E3E7))
var PastTimeOrange by mutableStateOf(Color(0xFFE65100))

private enum class AppScreen {
    HOME, CREATE_EDIT, REPEAT, DETAIL
}

class MainActivity : ComponentActivity() {
    private val widgetActionState = mutableStateOf<String?>(null)
    private val widgetReminderIdState = mutableStateOf<Long?>(null)
    private val widgetEventCounter = mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AlarmScheduler.createNotificationChannels(this)
        handleWidgetIntent(intent)

        setContent {
            val isDark = isSystemInDarkTheme()

            LaunchedEffect(isDark) {
                if (isDark) {
                    BgGray = Color(0xFF121316)
                    CardWhite = Color(0xFF1E2025)
                    TextPrimary = Color(0xFFF1F3F4)
                    TextSecondary = Color(0xFF9AA0A6)
                    DividerGray = Color(0xFF2E3138)
                    PastTimeOrange = Color(0xFFFF8A65)
                    enableEdgeToEdge(
                        statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
                        navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                    )
                } else {
                    BgGray = Color(0xFFF4F6F9)
                    CardWhite = Color(0xFFFFFFFF)
                    TextPrimary = Color(0xFF1A1C1E)
                    TextSecondary = Color(0xFF5F6368)
                    DividerGray = Color(0xFFE0E3E7)
                    PastTimeOrange = Color(0xFFE65100)
                    enableEdgeToEdge(
                        statusBarStyle = SystemBarStyle.light(
                            android.graphics.Color.TRANSPARENT,
                            android.graphics.Color.TRANSPARENT
                        ),
                        navigationBarStyle = SystemBarStyle.light(
                            android.graphics.Color.TRANSPARENT,
                            android.graphics.Color.TRANSPARENT
                        )
                    )
                }
            }

            val colorScheme = if (isDark) {
                darkColorScheme(
                    primary = AccentBlue,
                    background = Color(0xFF121316),
                    surface = Color(0xFF1E2025),
                    onBackground = Color(0xFFF1F3F4),
                    onSurface = Color(0xFFF1F3F4)
                )
            } else {
                lightColorScheme(
                    primary = AccentBlue,
                    background = Color(0xFFF4F6F9),
                    surface = Color(0xFFFFFFFF),
                    onBackground = Color(0xFF1A1C1E),
                    onSurface = Color(0xFF1A1C1E)
                )
            }

            MaterialTheme(colorScheme = colorScheme) {
                MyReminderApp(
                    widgetAction = widgetActionState.value,
                    widgetReminderId = widgetReminderIdState.value,
                    widgetEventCounter = widgetEventCounter.intValue,
                    onConsumeWidgetEvent = {
                        widgetActionState.value = null
                        widgetReminderIdState.value = null
                    }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleWidgetIntent(intent)
    }

    private fun handleWidgetIntent(intent: Intent?) {
        val action = intent?.getStringExtra(ReminderWidgetProvider.EXTRA_WIDGET_ACTION)
        if (action != null) {
            widgetActionState.value = action
            val id = intent.getLongExtra(ReminderWidgetProvider.EXTRA_REMINDER_ID, -1L)
            widgetReminderIdState.value = if (id > 0L) id else null
            widgetEventCounter.intValue += 1
        }
    }
}

@Composable
private fun MyReminderApp(
    widgetAction: String?,
    widgetReminderId: Long?,
    widgetEventCounter: Int,
    onConsumeWidgetEvent: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val db = remember { ReminderDatabase.getInstance(context) }
    val dao = remember { db.reminderDao() }
    val converters = remember { Converters() }

    val activeReminders by dao.getActiveReminders().collectAsState(initial = emptyList())
    val completedReminders by dao.getCompletedReminders().collectAsState(initial = emptyList())
    val deletedReminders by dao.getDeletedReminders().collectAsState(initial = emptyList())
    val categories by dao.getAllCategories().collectAsState(initial = emptyList())

    var currentScreen by remember { mutableStateOf(AppScreen.HOME) }
    var selectedCategoryId by remember { mutableStateOf<Long?>(null) }
    var showCompleted by remember { mutableStateOf(false) }
    var showRecycle by remember { mutableStateOf(false) }
    var focusQuickAddTrigger by remember { mutableIntStateOf(0) }

    // Editor state
    var editingReminderId by remember { mutableStateOf<Long?>(null) }
    var editTitle by remember { mutableStateOf("") }
    var editChecklist by remember { mutableStateOf<List<ChecklistItem>>(emptyList()) }
    var editImageUri by remember { mutableStateOf<String?>(null) }
    var editTriggerMillis by remember { mutableStateOf<Long?>(null) }
    var editIsAllDay by remember { mutableStateOf(false) }
    var editPlaceName by remember { mutableStateOf("") }
    var editCategoryId by remember { mutableStateOf(1L) }
    var editAlertStrength by remember { mutableStateOf(AlertStrength.MEDIUM) }
    var editRepeatRule by remember { mutableStateOf(RepeatRule()) }
    var editIsStarred by remember { mutableStateOf(false) }

    // Detail screen state
    var detailReminderId by remember { mutableStateOf<Long?>(null) }
    val allKnownReminders = remember(activeReminders, completedReminders, deletedReminders) {
        activeReminders + completedReminders + deletedReminders
    }
    val detailReminder = remember(detailReminderId, allKnownReminders) {
        allKnownReminders.firstOrNull { it.id == detailReminderId }
    }

    // Dialog states
    var showSettingsDialog by remember { mutableStateOf(false) }
    var showAboutDialog by remember { mutableStateOf(false) }
    var isImporting by remember { mutableStateOf(false) }
    var importedCandidates by remember { mutableStateOf<List<ImportedReminderCandidate>>(emptyList()) }
    var selectedCandidateIndices by remember { mutableStateOf<Set<Int>>(emptySet()) }

    // Request notification permission on Android 13+
    val notifPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        // Auto-purge expired Completed and Recycle items based on user retention settings
        val now = System.currentTimeMillis()
        val completedDays = AlertPreferences.getCompletedRetentionDays(context)
        if (completedDays > 0) {
            dao.purgeOldCompletedReminders(now - completedDays * 86_400_000L)
        }
        val recycleDays = AlertPreferences.getRecycleRetentionDays(context)
        if (recycleDays > 0) {
            dao.purgeOldDeletedReminders(now - recycleDays * 86_400_000L)
        }
        ReminderWidgetProvider.notifyAllWidgets(context)
    }

    // Handle Home Screen widget intents
    LaunchedEffect(widgetEventCounter) {
        if (widgetEventCounter > 0 && widgetAction != null) {
            when (widgetAction) {
                ReminderWidgetProvider.ACTION_QUICK_ADD -> {
                    showCompleted = false
                    showRecycle = false
                    currentScreen = AppScreen.HOME
                    focusQuickAddTrigger += 1
                }
                ReminderWidgetProvider.ACTION_OPEN_DETAIL -> {
                    val targetId = widgetReminderId
                    if (targetId != null && targetId > 0L) {
                        detailReminderId = targetId
                        currentScreen = AppScreen.DETAIL
                    }
                }
            }
            onConsumeWidgetEvent()
        }
    }

    // Predictive back-swipe navigation
    BackHandler(enabled = currentScreen != AppScreen.HOME) {
        currentScreen = when (currentScreen) {
            AppScreen.REPEAT -> AppScreen.CREATE_EDIT
            AppScreen.CREATE_EDIT -> if (editingReminderId != null && detailReminderId == editingReminderId) AppScreen.DETAIL else AppScreen.HOME
            AppScreen.DETAIL -> AppScreen.HOME
            AppScreen.HOME -> AppScreen.HOME
        }
    }

    // Voice recognition launcher
    val speechLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val matches = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
            val spoken = matches?.firstOrNull()?.trim().orEmpty()
            if (spoken.isNotBlank()) {
                val parsed = ReminderImporter.parseVoiceInput(spoken)
                editingReminderId = null
                editTitle = parsed.title
                editChecklist = emptyList()
                editImageUri = null
                editTriggerMillis = parsed.triggerTimeMillis
                editIsAllDay = false
                editPlaceName = ""
                editCategoryId = selectedCategoryId ?: categories.firstOrNull()?.id ?: 1L
                editAlertStrength = AlertStrength.MEDIUM
                editRepeatRule = parsed.repeatRule
                editIsStarred = false
                currentScreen = AppScreen.CREATE_EDIT
            }
        }
    }

    val audioPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            launchVoiceRecognizer(context, speechLauncher)
        } else {
            Toast.makeText(context, "Microphone permission is needed for voice reminders", Toast.LENGTH_SHORT).show()
        }
    }

    // Screenshot OCR picker
    val screenshotPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetMultipleContents()
    ) { uris: List<Uri> ->
        if (uris.isNotEmpty()) {
            scope.launch {
                isImporting = true
                val extracted = withContext(Dispatchers.IO) {
                    ReminderImporter.extractRemindersFromScreenshots(context, uris)
                }
                isImporting = false
                if (extracted.isEmpty()) {
                    Toast.makeText(context, "No reminders detected in selected screenshots", Toast.LENGTH_SHORT).show()
                } else {
                    importedCandidates = extracted
                    selectedCandidateIndices = extracted.indices.toSet()
                }
            }
        }
    }

    // JSON Backup export launcher
    val exportBackupLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val success = withContext(Dispatchers.IO) {
                    exportRemindersJson(context, uri, allKnownReminders)
                }
                Toast.makeText(
                    context,
                    if (success) "Backup exported (${allKnownReminders.size} reminders)" else "Failed to export backup",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    // JSON Backup restore launcher
    val restoreBackupLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val importedCount = withContext(Dispatchers.IO) {
                    restoreRemindersJson(context, uri, dao)
                }
                ReminderWidgetProvider.notifyAllWidgets(context)
                Toast.makeText(
                    context,
                    if (importedCount > 0) "Restored $importedCount reminders" else "No valid reminders found in backup",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    fun startNewEditor(
        initialTitle: String = "",
        withChecklist: Boolean = false,
        withTime: Boolean = false,
        withPlace: Boolean = false,
        withImageUri: String? = null,
        categoryId: Long = 1L
    ) {
        editingReminderId = null
        editTitle = initialTitle
        editChecklist = if (withChecklist) listOf(ChecklistItem(text = "")) else emptyList()
        editImageUri = withImageUri
        editTriggerMillis = if (withTime) System.currentTimeMillis() + 3_600_000L else null
        editIsAllDay = false
        editPlaceName = if (withPlace) " " else ""
        editCategoryId = categoryId
        editAlertStrength = AlertStrength.MEDIUM
        editRepeatRule = RepeatRule()
        editIsStarred = false
        currentScreen = AppScreen.CREATE_EDIT
    }

    fun openEditorForExisting(reminder: ReminderEntity) {
        editingReminderId = reminder.id
        editTitle = reminder.title
        editChecklist = converters.jsonToChecklist(reminder.checklistJson)
        editImageUri = reminder.imageUri
        editTriggerMillis = reminder.triggerTimeMillis
        editIsAllDay = reminder.isAllDay
        editPlaceName = reminder.placeName.orEmpty()
        editCategoryId = reminder.categoryId
        editAlertStrength = AlertStrength.fromName(reminder.alertStrength)
        editRepeatRule = converters.jsonToRepeatRule(reminder.repeatRuleJson)
        editIsStarred = reminder.isStarred
        currentScreen = AppScreen.CREATE_EDIT
    }

    when (currentScreen) {
        AppScreen.HOME -> {
            HomeScreen(
                activeReminders = activeReminders,
                completedReminders = completedReminders,
                deletedReminders = deletedReminders,
                categories = categories,
                selectedCategoryId = selectedCategoryId,
                showCompleted = showCompleted,
                showRecycle = showRecycle,
                converters = converters,
                isImporting = isImporting,
                focusQuickAddTrigger = focusQuickAddTrigger,
                onSelectCategory = { catId, completed, recycle ->
                    selectedCategoryId = catId
                    showCompleted = completed
                    showRecycle = recycle
                },
                onAddCategory = { name ->
                    scope.launch {
                        val palette = listOf(0xFF2979FF, 0xFF43A047, 0xFFFF9800, 0xFF8E24AA, 0xFF00897B)
                        val color = palette[categories.size % palette.size]
                        dao.insertCategory(CategoryEntity(name = name.trim(), colorHex = color))
                    }
                },
                onToggleComplete = { reminder ->
                    scope.launch {
                        val now = System.currentTimeMillis()
                        val newCompleted = !reminder.isCompleted
                        val updated = reminder.copy(
                            isCompleted = newCompleted,
                            completedAtMillis = if (newCompleted) now else null,
                            lastModifiedMillis = now
                        )
                        dao.updateReminder(updated)
                        if (newCompleted) {
                            AlarmScheduler.cancelReminder(context, reminder.id)
                        } else if (updated.triggerTimeMillis != null && updated.triggerTimeMillis > now) {
                            AlarmScheduler.scheduleReminder(context, updated)
                        }
                        ReminderWidgetProvider.notifyAllWidgets(context)
                    }
                },
                onOpenDetail = { reminder ->
                    detailReminderId = reminder.id
                    currentScreen = AppScreen.DETAIL
                },
                onMoveToRecycle = { reminder ->
                    scope.launch {
                        val now = System.currentTimeMillis()
                        dao.updateReminder(
                            reminder.copy(
                                isDeleted = true,
                                deletedAtMillis = now,
                                lastModifiedMillis = now
                            )
                        )
                        AlarmScheduler.cancelReminder(context, reminder.id)
                        ReminderWidgetProvider.notifyAllWidgets(context)
                        Toast.makeText(context, "Moved to Recycle", Toast.LENGTH_SHORT).show()
                    }
                },
                onRestoreDeleted = { reminder ->
                    scope.launch {
                        val now = System.currentTimeMillis()
                        val restored = reminder.copy(
                            isDeleted = false,
                            deletedAtMillis = null,
                            lastModifiedMillis = now
                        )
                        dao.updateReminder(restored)
                        if (!restored.isCompleted && restored.triggerTimeMillis != null && restored.triggerTimeMillis > now) {
                            AlarmScheduler.scheduleReminder(context, restored)
                        }
                        ReminderWidgetProvider.notifyAllWidgets(context)
                        Toast.makeText(context, "Reminder restored", Toast.LENGTH_SHORT).show()
                    }
                },
                onDeleteForever = { reminder ->
                    scope.launch {
                        AlarmScheduler.cancelReminder(context, reminder.id)
                        dao.deleteReminder(reminder)
                        ReminderWidgetProvider.notifyAllWidgets(context)
                    }
                },
                onEmptyRecycleBinClick = {
                    scope.launch {
                        deletedReminders.forEach { AlarmScheduler.cancelReminder(context, it.id) }
                        dao.emptyRecycleBin()
                        ReminderWidgetProvider.notifyAllWidgets(context)
                        Toast.makeText(context, "Recycle emptied", Toast.LENGTH_SHORT).show()
                    }
                },
                onQuickSave = { rawText, catId ->
                    scope.launch {
                        val parsed = ReminderImporter.parseVoiceInput(rawText)
                        val now = System.currentTimeMillis()
                        val entity = ReminderEntity(
                            title = parsed.title.ifBlank { rawText.trim() },
                            triggerTimeMillis = parsed.triggerTimeMillis,
                            categoryId = catId,
                            alertStrength = AlertStrength.MEDIUM.name,
                            repeatRuleJson = converters.repeatRuleToJson(parsed.repeatRule),
                            createdAtMillis = now,
                            lastModifiedMillis = now
                        )
                        val newId = dao.insertReminder(entity)
                        if (entity.triggerTimeMillis != null && entity.triggerTimeMillis > now) {
                            AlarmScheduler.scheduleReminder(context, entity.copy(id = newId))
                        }
                        ReminderWidgetProvider.notifyAllWidgets(context)
                    }
                },
                onExpandToFullEditor = { title, withCheck, withTime, withPlace, imgUri, catId ->
                    startNewEditor(title, withCheck, withTime, withPlace, imgUri, catId)
                },
                onVoiceInputClick = {
                    if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                        launchVoiceRecognizer(context, speechLauncher)
                    } else {
                        audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    }
                },
                onImportScreenshotsClick = {
                    screenshotPickerLauncher.launch("image/*")
                },
                onExportBackupClick = {
                    val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.getDefault()).format(Date())
                    exportBackupLauncher.launch("myreminder_backup_$stamp.json")
                },
                onRestoreBackupClick = {
                    restoreBackupLauncher.launch(arrayOf("application/json", "*/*"))
                },
                onSoundVibrationSettingsClick = {
                    showSettingsDialog = true
                },
                onAboutClick = {
                    showAboutDialog = true
                }
            )
        }

        AppScreen.CREATE_EDIT -> {
            CreateEditScreen(
                isEditing = editingReminderId != null,
                title = editTitle,
                onTitleChange = { editTitle = it },
                checklist = editChecklist,
                onChecklistChange = { editChecklist = it },
                imageUri = editImageUri,
                onImageUriChange = { editImageUri = it },
                triggerMillis = editTriggerMillis,
                onTriggerMillisChange = { editTriggerMillis = it },
                isAllDay = editIsAllDay,
                onIsAllDayChange = { editIsAllDay = it },
                placeName = editPlaceName,
                onPlaceNameChange = { editPlaceName = it },
                categories = categories,
                selectedCategoryId = editCategoryId,
                onCategorySelect = { editCategoryId = it },
                alertStrength = editAlertStrength,
                onAlertStrengthChange = { editAlertStrength = it },
                repeatRule = editRepeatRule,
                isStarred = editIsStarred,
                onToggleStar = { editIsStarred = !editIsStarred },
                onOpenRepeatScreen = { currentScreen = AppScreen.REPEAT },
                onCancel = {
                    currentScreen = if (editingReminderId != null && detailReminderId == editingReminderId) {
                        AppScreen.DETAIL
                    } else {
                        AppScreen.HOME
                    }
                },
                onSave = {
                    val cleanedChecklist = editChecklist.filter { it.text.isNotBlank() }
                    if (editTitle.isBlank() && cleanedChecklist.isEmpty()) {
                        Toast.makeText(context, "Enter a title or checklist item", Toast.LENGTH_SHORT).show()
                    } else {
                        scope.launch {
                            val now = System.currentTimeMillis()
                            val existing = editingReminderId?.let { dao.getReminderById(it) }
                            val entity = ReminderEntity(
                                id = editingReminderId ?: 0L,
                                title = editTitle.trim(),
                                checklistJson = converters.checklistToJson(cleanedChecklist),
                                imageUri = editImageUri,
                                triggerTimeMillis = editTriggerMillis,
                                isAllDay = editIsAllDay,
                                placeName = editPlaceName.trim().ifBlank { null },
                                categoryId = editCategoryId,
                                alertStrength = editAlertStrength.name,
                                repeatRuleJson = converters.repeatRuleToJson(editRepeatRule),
                                isStarred = editIsStarred,
                                isCompleted = existing?.isCompleted ?: false,
                                completedAtMillis = existing?.completedAtMillis,
                                isDeleted = false,
                                deletedAtMillis = null,
                                createdAtMillis = existing?.createdAtMillis ?: now,
                                lastModifiedMillis = now
                            )
                            val savedId = if (editingReminderId == null) {
                                dao.insertReminder(entity)
                            } else {
                                dao.updateReminder(entity)
                                entity.id
                            }
                            val savedEntity = entity.copy(id = savedId)
                            if (!savedEntity.isCompleted && savedEntity.triggerTimeMillis != null && savedEntity.triggerTimeMillis > now) {
                                AlarmScheduler.scheduleReminder(context, savedEntity)
                            } else {
                                AlarmScheduler.cancelReminder(context, savedId)
                            }
                            ReminderWidgetProvider.notifyAllWidgets(context)
                            currentScreen = AppScreen.HOME
                        }
                    }
                }
            )
        }

        AppScreen.REPEAT -> {
            RepeatScreen(
                initialRule = editRepeatRule,
                triggerMillis = editTriggerMillis ?: System.currentTimeMillis(),
                onBack = { currentScreen = AppScreen.CREATE_EDIT },
                onDone = { newRule ->
                    editRepeatRule = newRule
                    currentScreen = AppScreen.CREATE_EDIT
                }
            )
        }

        AppScreen.DETAIL -> {
            val target = detailReminder
            if (target == null) {
                LaunchedEffect(Unit) { currentScreen = AppScreen.HOME }
            } else {
                DetailScreen(
                    reminder = target,
                    categories = categories,
                    converters = converters,
                    onBack = { currentScreen = AppScreen.HOME },
                    onEdit = { openEditorForExisting(target) },
                    onToggleComplete = {
                        scope.launch {
                            val now = System.currentTimeMillis()
                            val newCompleted = !target.isCompleted
                            val updated = target.copy(
                                isCompleted = newCompleted,
                                completedAtMillis = if (newCompleted) now else null,
                                lastModifiedMillis = now
                            )
                            dao.updateReminder(updated)
                            if (newCompleted) {
                                AlarmScheduler.cancelReminder(context, target.id)
                            } else if (updated.triggerTimeMillis != null && updated.triggerTimeMillis > now) {
                                AlarmScheduler.scheduleReminder(context, updated)
                            }
                            ReminderWidgetProvider.notifyAllWidgets(context)
                        }
                    },
                    onToggleStar = {
                        scope.launch {
                            dao.updateReminder(
                                target.copy(
                                    isStarred = !target.isStarred,
                                    lastModifiedMillis = System.currentTimeMillis()
                                )
                            )
                        }
                    },
                    onDelete = {
                        scope.launch {
                            val now = System.currentTimeMillis()
                            dao.updateReminder(
                                target.copy(
                                    isDeleted = true,
                                    deletedAtMillis = now,
                                    lastModifiedMillis = now
                                )
                            )
                            AlarmScheduler.cancelReminder(context, target.id)
                            ReminderWidgetProvider.notifyAllWidgets(context)
                            currentScreen = AppScreen.HOME
                            Toast.makeText(context, "Moved to Recycle", Toast.LENGTH_SHORT).show()
                        }
                    },
                    onReschedule = { newMillis ->
                        scope.launch {
                            val now = System.currentTimeMillis()
                            val updated = target.copy(
                                triggerTimeMillis = newMillis,
                                isCompleted = false,
                                completedAtMillis = null,
                                lastModifiedMillis = now
                            )
                            dao.updateReminder(updated)
                            if (newMillis > now) {
                                AlarmScheduler.scheduleReminder(context, updated)
                            }
                            ReminderWidgetProvider.notifyAllWidgets(context)
                        }
                    },
                    onToggleChecklistItem = { itemId ->
                        scope.launch {
                            val items = converters.jsonToChecklist(target.checklistJson).map {
                                if (it.id == itemId) it.copy(isChecked = !it.isChecked) else it
                            }
                            dao.updateReminder(
                                target.copy(
                                    checklistJson = converters.checklistToJson(items),
                                    lastModifiedMillis = System.currentTimeMillis()
                                )
                            )
                        }
                    }
                )
            }
        }
    }

    // Screenshot OCR Review Dialog
    if (importedCandidates.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { importedCandidates = emptyList() },
            title = { Text("Import Reminders (${selectedCandidateIndices.size}/${importedCandidates.size})") },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 380.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val fmt = SimpleDateFormat("EEE, MMM d, yyyy h:mm a", Locale.getDefault())
                    importedCandidates.forEachIndexed { idx, candidate ->
                        val checked = idx in selectedCandidateIndices
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    selectedCandidateIndices = if (checked) {
                                        selectedCandidateIndices - idx
                                    } else {
                                        selectedCandidateIndices + idx
                                    }
                                }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = { isChecked ->
                                    selectedCandidateIndices = if (isChecked) {
                                        selectedCandidateIndices + idx
                                    } else {
                                        selectedCandidateIndices - idx
                                    }
                                }
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = candidate.title,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 15.sp,
                                    color = TextPrimary
                                )
                                if (candidate.triggerTimeMillis != null) {
                                    Text(
                                        text = fmt.format(Date(candidate.triggerTimeMillis)),
                                        fontSize = 13.sp,
                                        color = AccentBlue
                                    )
                                }
                                if (candidate.repeatRule.unit != RepeatUnit.NONE) {
                                    Text(
                                        text = candidate.repeatRule.getSummaryText(candidate.triggerTimeMillis),
                                        fontSize = 12.sp,
                                        color = TextSecondary
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val toSave = importedCandidates.filterIndexed { idx, _ -> idx in selectedCandidateIndices }
                        importedCandidates = emptyList()
                        scope.launch {
                            val now = System.currentTimeMillis()
                            val catId = selectedCategoryId ?: categories.firstOrNull()?.id ?: 1L
                            toSave.forEach { item ->
                                val entity = ReminderEntity(
                                    title = item.title,
                                    triggerTimeMillis = item.triggerTimeMillis,
                                    categoryId = catId,
                                    alertStrength = AlertStrength.MEDIUM.name,
                                    repeatRuleJson = converters.repeatRuleToJson(item.repeatRule),
                                    createdAtMillis = now,
                                    lastModifiedMillis = now
                                )
                                val newId = dao.insertReminder(entity)
                                if (entity.triggerTimeMillis != null && entity.triggerTimeMillis > now) {
                                    AlarmScheduler.scheduleReminder(context, entity.copy(id = newId))
                                }
                            }
                            ReminderWidgetProvider.notifyAllWidgets(context)
                            Toast.makeText(context, "Imported ${toSave.size} reminders", Toast.LENGTH_SHORT).show()
                        }
                    }
                ) {
                    Text("Import", color = AccentBlue, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { importedCandidates = emptyList() }) {
                    Text("Cancel", color = TextSecondary)
                }
            }
        )
    }

    if (showSettingsDialog) {
        SettingsAndSoundDialog(
            onDismiss = {
                AlertPreferences.stopTestAlert()
                showSettingsDialog = false
            }
        )
    }

    if (showAboutDialog) {
        AboutDialog(onDismiss = { showAboutDialog = false })
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SettingsAndSoundDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    var ringtoneTitle by remember { mutableStateOf(AlertPreferences.getRingtoneTitle(context)) }
    var vibrationIndex by remember { mutableIntStateOf(AlertPreferences.getVibrationIndex(context)) }
    var watchPulseEnabled by remember { mutableStateOf(AlertPreferences.isWatchPulseEnabled(context)) }
    var completedDays by remember { mutableIntStateOf(AlertPreferences.getCompletedRetentionDays(context)) }
    var recycleDays by remember { mutableIntStateOf(AlertPreferences.getRecycleRetentionDays(context)) }
    var selectedWidgetTheme by remember {
        mutableStateOf(WidgetColorTheme.fromKey(AlertPreferences.getWidgetThemeKey(context)))
    }
    var isTestingSound by remember { mutableStateOf(false) }

    val ringtonePickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val pickedUri: Uri? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                result.data?.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri::class.java)
            } else {
                @Suppress("DEPRECATION")
                result.data?.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
            }
            AlertPreferences.setRingtoneUri(context, pickedUri)
            ringtoneTitle = AlertPreferences.getRingtoneTitle(context)
        }
    }

    val retentionOptions = listOf(0 to "Never", 7 to "7d", 14 to "14d", 30 to "30d", 60 to "60d", 90 to "90d")

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            color = CardWhite,
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(
                    text = "Settings & Sound",
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary
                )

                // Ringtone Picker Row
                Surface(
                    color = BgGray,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            val intent = Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
                                putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALL)
                                putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, "Select Reminder Ringtone")
                                putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, true)
                                putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
                                putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, AlertPreferences.getRingtoneUri(context))
                            }
                            ringtonePickerLauncher.launch(intent)
                        }
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Outlined.MusicNote, contentDescription = null, tint = AccentBlue)
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Ringtone", fontSize = 14.sp, color = TextSecondary)
                            Text(ringtoneTitle, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                        }
                    }
                }

                // Vibration Pattern Selector
                Text("Vibration pattern", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                AlertPreferences.VIBRATION_LABELS.forEachIndexed { idx, label ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                vibrationIndex = idx
                                AlertPreferences.setVibrationIndex(context, idx)
                            }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = vibrationIndex == idx,
                            onClick = {
                                vibrationIndex = idx
                                AlertPreferences.setVibrationIndex(context, idx)
                            }
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(label, fontSize = 15.sp, color = TextPrimary)
                    }
                }

                // Test Sound & Vibration Button
                OutlinedButton(
                    onClick = {
                        if (isTestingSound) {
                            AlertPreferences.stopTestAlert()
                            isTestingSound = false
                        } else {
                            AlertPreferences.playTestAlert(context)
                            isTestingSound = true
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text(if (isTestingSound) "Stop Sound & Vibration Test" else "Test Sound & Vibration")
                }

                HorizontalDivider(color = DividerGray)

                // Galaxy Watch 8s Repeat Toggle
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Remind every 8 seconds on Watch", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                        Text("Re-alerts Strong reminders until dismissed", fontSize = 12.sp, color = TextSecondary)
                    }
                    Switch(
                        checked = watchPulseEnabled,
                        onCheckedChange = {
                            watchPulseEnabled = it
                            AlertPreferences.setWatchPulseEnabled(context, it)
                        }
                    )
                }

                HorizontalDivider(color = DividerGray)

                // Home Screen Widget Accent Color
                Text("Home screen widget color", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    WidgetColorTheme.entries.forEach { theme ->
                        val isSelected = theme == selectedWidgetTheme
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(Color(theme.headerColorInt))
                                .border(
                                    width = if (isSelected) 3.dp else 1.dp,
                                    color = if (isSelected) TextPrimary else DividerGray,
                                    shape = CircleShape
                                )
                                .clickable {
                                    selectedWidgetTheme = theme
                                    AlertPreferences.setWidgetThemeKey(context, theme.key())
                                    ReminderWidgetProvider.notifyAllWidgets(context)
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = theme.label,
                                    tint = Color.White,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
                Text(
                    text = "Selected: ${selectedWidgetTheme.label}",
                    fontSize = 13.sp,
                    color = TextSecondary
                )

                HorizontalDivider(color = DividerGray)

                // Auto-Delete Retention Settings
                Text("Auto-delete Completed reminders after", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    retentionOptions.forEach { (days, label) ->
                        FilterChip(
                            selected = completedDays == days,
                            onClick = {
                                completedDays = days
                                AlertPreferences.setCompletedRetentionDays(context, days)
                            },
                            label = { Text(label) }
                        )
                    }
                }

                Text("Auto-delete Recycle items after", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    retentionOptions.forEach { (days, label) ->
                        FilterChip(
                            selected = recycleDays == days,
                            onClick = {
                                recycleDays = days
                                AlertPreferences.setRecycleRetentionDays(context, days)
                            },
                            label = { Text(label) }
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(onClick = onDismiss) {
                        Text("Done", color = AccentBlue, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun AboutDialog(onDismiss: () -> Unit) {
    val lines = listOf(
        "Version: ${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})",
        "Package: ${BuildConfig.APPLICATION_ID}",
        "",
        "Included Features:",
        "- System Dark & Light Mode",
        "- Home Screen Widget with Quick Add & Accent Colors",
        "- Custom Ringtone, Vibration & Galaxy Watch 9 Alerts",
        "- Do Not Disturb & Ringer Mode Respect",
        "- Custom Weekly, Monthly & Yearly Repeat Rules",
        "- Recycle Bin with Auto-Delete Retention",
        "- Voice Note & Screenshot OCR Import",
        "- JSON Backup & Restore"
    )
    val newline = Character.toString(10.toChar())
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("About MyReminder") },
        text = { Text(lines.joinToString(newline), fontSize = 14.sp, lineHeight = 20.sp) },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close", color = AccentBlue, fontWeight = FontWeight.Bold)
            }
        }
    )
}

private fun launchVoiceRecognizer(
    context: Context,
    launcher: androidx.activity.result.ActivityResultLauncher<Intent>
) {
    val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
        putExtra(RecognizerIntent.EXTRA_PROMPT, "Speak your reminder...")
    }
    try {
        launcher.launch(intent)
    } catch (_: Exception) {
        Toast.makeText(context, "Speech recognition is not available on this device", Toast.LENGTH_SHORT).show()
    }
}

private fun exportRemindersJson(context: Context, uri: Uri, reminders: List<ReminderEntity>): Boolean {
    return try {
        val arr = JSONArray()
        reminders.forEach { r ->
            val obj = JSONObject()
            obj.put("title", r.title)
            if (r.triggerTimeMillis != null) obj.put("triggerTimeMillis", r.triggerTimeMillis)
            obj.put("isAllDay", r.isAllDay)
            if (r.placeName != null) obj.put("placeName", r.placeName)
            obj.put("categoryId", r.categoryId)
            obj.put("alertStrength", r.alertStrength)
            obj.put("repeatRuleJson", r.repeatRuleJson)
            obj.put("checklistJson", r.checklistJson)
            obj.put("isStarred", r.isStarred)
            obj.put("isCompleted", r.isCompleted)
            if (r.completedAtMillis != null) obj.put("completedAtMillis", r.completedAtMillis)
            obj.put("isDeleted", r.isDeleted)
            if (r.deletedAtMillis != null) obj.put("deletedAtMillis", r.deletedAtMillis)
            obj.put("createdAtMillis", r.createdAtMillis)
            obj.put("lastModifiedMillis", r.lastModifiedMillis)
            arr.put(obj)
        }
        val root = JSONObject().apply {
            put("version", BuildConfig.VERSION_CODE)
            put("exportedAtMillis", System.currentTimeMillis())
            put("reminders", arr)
        }
        context.contentResolver.openOutputStream(uri)?.use { out ->
            out.write(root.toString(2).toByteArray(Charsets.UTF_8))
        }
        true
    } catch (_: Exception) {
        false
    }
}

private suspend fun restoreRemindersJson(context: Context, uri: Uri, dao: ReminderDao): Int {
    return try {
        val raw = context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use {
            it.readText()
        } ?: return 0
        val root = JSONObject(raw)
        val arr = root.optJSONArray("reminders") ?: return 0
        val now = System.currentTimeMillis()
        var count = 0
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val title = obj.optString("title", "").trim()
            val checklistJson = obj.optString("checklistJson", "")
            if (title.isBlank() && checklistJson.isBlank()) continue
            val triggerMillis = if (obj.has("triggerTimeMillis") && !obj.isNull("triggerTimeMillis")) {
                obj.optLong("triggerTimeMillis")
            } else null
            val entity = ReminderEntity(
                title = title,
                triggerTimeMillis = triggerMillis,
                isAllDay = obj.optBoolean("isAllDay", false),
                placeName = obj.optString("placeName", "").ifBlank { null },
                categoryId = obj.optLong("categoryId", 1L).coerceAtLeast(1L),
                alertStrength = AlertStrength.fromName(obj.optString("alertStrength")).name,
                repeatRuleJson = obj.optString("repeatRuleJson", ""),
                checklistJson = checklistJson,
                isStarred = obj.optBoolean("isStarred", false),
                isCompleted = obj.optBoolean("isCompleted", false),
                completedAtMillis = if (obj.has("completedAtMillis") && !obj.isNull("completedAtMillis")) {
                    obj.optLong("completedAtMillis")
                } else null,
                isDeleted = obj.optBoolean("isDeleted", false),
                deletedAtMillis = if (obj.has("deletedAtMillis") && !obj.isNull("deletedAtMillis")) {
                    obj.optLong("deletedAtMillis")
                } else null,
                createdAtMillis = obj.optLong("createdAtMillis", now),
                lastModifiedMillis = now
            )
            val newId = dao.insertReminder(entity)
            if (!entity.isDeleted && !entity.isCompleted && triggerMillis != null && triggerMillis > now) {
                AlarmScheduler.scheduleReminder(context, entity.copy(id = newId))
            }
            count++
        }
        count
    } catch (_: Exception) {
        0
    }
}
