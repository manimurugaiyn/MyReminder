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
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.VolumeUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

var BgGray by mutableStateOf(Color(0xFFF4F5F7))
var CardWhite by mutableStateOf(Color(0xFFFFFFFF))
var TextPrimary by mutableStateOf(Color(0xFF1A1C1E))
var TextSecondary by mutableStateOf(Color(0xFF6B7280))
var DividerGray by mutableStateOf(Color(0xFFE5E7EB))
var PastTimeOrange by mutableStateOf(Color(0xFFD97706))
val AccentBlue = Color(0xFF2563EB)

private enum class AppScreen {
    HOME,
    CREATE_EDIT,
    REPEAT,
    DETAIL
}

class MainActivity : ComponentActivity() {

    private var widgetActionState by mutableStateOf<String?>(null)
    private var widgetReminderIdState by mutableStateOf(-1L)
    private var widgetTriggerCounter by mutableStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AlarmScheduler.ensureNotificationChannels(this)
        handleWidgetIntent(intent)

        setContent {
            val darkTheme = isSystemInDarkTheme()
            LaunchedEffect(darkTheme) {
                if (darkTheme) {
                    BgGray = Color(0xFF121316)
                    CardWhite = Color(0xFF1E2025)
                    TextPrimary = Color(0xFFF1F3F5)
                    TextSecondary = Color(0xFF9CA3AF)
                    DividerGray = Color(0xFF2E3138)
                    PastTimeOrange = Color(0xFFF59E0B)
                    enableEdgeToEdge(
                        statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
                        navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                    )
                } else {
                    BgGray = Color(0xFFF4F5F7)
                    CardWhite = Color(0xFFFFFFFF)
                    TextPrimary = Color(0xFF1A1C1E)
                    TextSecondary = Color(0xFF6B7280)
                    DividerGray = Color(0xFFE5E7EB)
                    PastTimeOrange = Color(0xFFD97706)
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

            val colorScheme = if (darkTheme) {
                darkColorScheme(
                    primary = AccentBlue,
                    background = BgGray,
                    surface = CardWhite,
                    onBackground = TextPrimary,
                    onSurface = TextPrimary
                )
            } else {
                lightColorScheme(
                    primary = AccentBlue,
                    background = BgGray,
                    surface = CardWhite,
                    onBackground = TextPrimary,
                    onSurface = TextPrimary
                )
            }

            MaterialTheme(colorScheme = colorScheme) {
                MyReminderApp(
                    widgetAction = widgetActionState,
                    widgetReminderId = widgetReminderIdState,
                    widgetTriggerCounter = widgetTriggerCounter,
                    onWidgetActionConsumed = {
                        widgetActionState = null
                        widgetReminderIdState = -1L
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
        if (!action.isNullOrBlank()) {
            widgetActionState = action
            widgetReminderIdState = intent.getLongExtra(ReminderWidgetProvider.EXTRA_REMINDER_ID, -1L)
            widgetTriggerCounter += 1
        }
    }
}

@Composable
private fun MyReminderApp(
    widgetAction: String?,
    widgetReminderId: Long,
    widgetTriggerCounter: Int,
    onWidgetActionConsumed: () -> Unit
) {
    val context = LocalContext.current
    val db = remember { ReminderDatabase.getInstance(context) }
    val dao = remember { db.reminderDao() }
    val converters = remember { Converters() }
    val scope = rememberCoroutineScope()

    val activeReminders by dao.getActiveReminders().collectAsState(initial = emptyList())
    val completedReminders by dao.getCompletedReminders().collectAsState(initial = emptyList())
    val deletedReminders by dao.getDeletedReminders().collectAsState(initial = emptyList())
    val categories by dao.getAllCategories().collectAsState(initial = emptyList())

    var currentScreen by remember { mutableStateOf(AppScreen.HOME) }
    var selectedCategoryId by remember { mutableStateOf<Long?>(null) }
    var showCompleted by remember { mutableStateOf(false) }
    var showRecycle by remember { mutableStateOf(false) }
    var focusQuickAddTrigger by remember { mutableStateOf(0) }

    var editingReminderId by remember { mutableStateOf<Long?>(null) }
    var draftTitle by remember { mutableStateOf("") }
    var draftChecklist by remember { mutableStateOf<List<ChecklistItem>>(emptyList()) }
    var draftImageUri by remember { mutableStateOf<String?>(null) }
    var draftTriggerMillis by remember { mutableStateOf<Long?>(null) }
    var draftIsAllDay by remember { mutableStateOf(false) }
    var draftPlaceName by remember { mutableStateOf("") }
    var draftCategoryId by remember { mutableStateOf(1L) }
    var draftAlertStrength by remember { mutableStateOf(AlertStrength.MEDIUM) }
    var draftRepeatRule by remember { mutableStateOf(RepeatRule()) }
    var draftIsStarred by remember { mutableStateOf(false) }

    var detailReminderId by remember { mutableStateOf<Long?>(null) }
    val detailReminder = remember(detailReminderId, activeReminders, completedReminders, deletedReminders) {
        (activeReminders + completedReminders + deletedReminders).firstOrNull { it.id == detailReminderId }
    }

    var isImportingScreenshots by remember { mutableStateOf(false) }
    var importedCandidates by remember { mutableStateOf<List<ImportedReminderCandidate>>(emptyList()) }
    var selectedCandidateIndices by remember { mutableStateOf<Set<Int>>(emptySet()) }
    var showImportDialog by remember { mutableStateOf(false) }

    var showSettingsDialog by remember { mutableStateOf(false) }
    var showAboutDialog by remember { mutableStateOf(false) }
    var showEmptyRecycleDialog by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            val completedDays = AlertPreferences.getCompletedRetentionDays(context)
            if (completedDays > 0) {
                val cutoff = now - completedDays * 24L * 3600_000L
                dao.purgeOldCompletedReminders(cutoff)
            }
            val recycleDays = AlertPreferences.getRecycleRetentionDays(context)
            if (recycleDays > 0) {
                val cutoff = now - recycleDays * 24L * 3600_000L
                dao.purgeOldDeletedReminders(cutoff)
            }
            ReminderWidgetProvider.notifyAllWidgets(context)
        }
    }

    LaunchedEffect(widgetTriggerCounter, widgetAction, widgetReminderId) {
        if (widgetTriggerCounter > 0 && widgetAction != null) {
            when (widgetAction) {
                ReminderWidgetProvider.ACTION_QUICK_ADD -> {
                    showCompleted = false
                    showRecycle = false
                    currentScreen = AppScreen.HOME
                    focusQuickAddTrigger += 1
                }
                ReminderWidgetProvider.ACTION_OPEN_DETAIL -> {
                    if (widgetReminderId > 0L) {
                        detailReminderId = widgetReminderId
                        currentScreen = AppScreen.DETAIL
                    }
                }
            }
            onWidgetActionConsumed()
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    val voiceLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val matches = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
            val spoken = matches?.firstOrNull()?.trim().orEmpty()
            if (spoken.isNotBlank()) {
                val parsed = ReminderImporter.parseVoiceInput(spoken)
                editingReminderId = null
                draftTitle = parsed.title
                draftChecklist = emptyList()
                draftImageUri = null
                draftTriggerMillis = parsed.triggerTimeMillis
                draftIsAllDay = false
                draftPlaceName = ""
                draftCategoryId = selectedCategoryId ?: (categories.firstOrNull()?.id ?: 1L)
                draftAlertStrength = AlertStrength.STRONG
                draftRepeatRule = parsed.repeatRule
                draftIsStarred = false
                currentScreen = AppScreen.CREATE_EDIT
            }
        }
    }

    val audioPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            launchSpeechRecognizer(context, voiceLauncher)
        } else {
            Toast.makeText(context, "Microphone permission is needed for voice reminders", Toast.LENGTH_SHORT).show()
        }
    }

    val screenshotPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetMultipleContents()
    ) { uris: List<Uri> ->
        if (uris.isNotEmpty()) {
            scope.launch {
                isImportingScreenshots = true
                val extracted = withContext(Dispatchers.IO) {
                    ReminderImporter.extractRemindersFromScreenshots(context, uris)
                }
                isImportingScreenshots = false
                if (extracted.isEmpty()) {
                    Toast.makeText(context, "No reminders detected in selected screenshots", Toast.LENGTH_SHORT).show()
                } else {
                    importedCandidates = extracted
                    selectedCandidateIndices = extracted.indices.toSet()
                    showImportDialog = true
                }
            }
        }
    }

    val exportBackupLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val success = withContext(Dispatchers.IO) {
                    exportRemindersToJson(context, uri, activeReminders + completedReminders + deletedReminders, categories)
                }
                Toast.makeText(
                    context,
                    if (success) "Backup exported successfully" else "Failed to export backup",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    val restoreBackupLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val count = withContext(Dispatchers.IO) {
                    importRemindersFromJson(context, uri, dao)
                }
                ReminderWidgetProvider.notifyAllWidgets(context)
                Toast.makeText(
                    context,
                    if (count >= 0) "Restored $count reminders" else "Invalid backup file",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    BackHandler(enabled = currentScreen != AppScreen.HOME) {
        currentScreen = when (currentScreen) {
            AppScreen.REPEAT -> AppScreen.CREATE_EDIT
            AppScreen.CREATE_EDIT -> if (editingReminderId != null && detailReminderId != null) AppScreen.DETAIL else AppScreen.HOME
            AppScreen.DETAIL -> AppScreen.HOME
            AppScreen.HOME -> AppScreen.HOME
        }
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
                isImporting = isImportingScreenshots,
                focusQuickAddTrigger = focusQuickAddTrigger,
                onSelectCategory = { catId, completed, recycle ->
                    selectedCategoryId = catId
                    showCompleted = completed
                    showRecycle = recycle
                },
                onAddCategory = { name ->
                    scope.launch {
                        withContext(Dispatchers.IO) {
                            dao.insertCategory(
                                CategoryEntity(
                                    name = name.trim(),
                                    colorHex = 0xFF2563EB,
                                    iconType = "DEFAULT",
                                    isShared = false
                                )
                            )
                        }
                    }
                },
                onToggleComplete = { reminder ->
                    scope.launch {
                        val now = System.currentTimeMillis()
                        val updated = reminder.copy(
                            isCompleted = !reminder.isCompleted,
                            completedAtMillis = if (!reminder.isCompleted) now else null,
                            lastModifiedMillis = now
                        )
                        withContext(Dispatchers.IO) {
                            dao.updateReminder(updated)
                            if (updated.isCompleted) {
                                AlarmScheduler.cancelReminder(context, updated.id)
                            } else if (updated.triggerTimeMillis != null && updated.triggerTimeMillis > now) {
                                AlarmScheduler.scheduleReminder(context, updated)
                            }
                            ReminderWidgetProvider.notifyAllWidgets(context)
                        }
                    }
                },
                onOpenDetail = { reminder ->
                    detailReminderId = reminder.id
                    currentScreen = AppScreen.DETAIL
                },
                onMoveToRecycle = { reminder ->
                    scope.launch {
                        val now = System.currentTimeMillis()
                        val recycled = reminder.copy(
                            isDeleted = true,
                            deletedAtMillis = now,
                            lastModifiedMillis = now
                        )
                        withContext(Dispatchers.IO) {
                            dao.updateReminder(recycled)
                            AlarmScheduler.cancelReminder(context, recycled.id)
                            ReminderWidgetProvider.notifyAllWidgets(context)
                        }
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
                        withContext(Dispatchers.IO) {
                            dao.updateReminder(restored)
                            if (!restored.isCompleted && restored.triggerTimeMillis != null && restored.triggerTimeMillis > now) {
                                AlarmScheduler.scheduleReminder(context, restored)
                            }
                            ReminderWidgetProvider.notifyAllWidgets(context)
                        }
                        Toast.makeText(context, "Reminder restored", Toast.LENGTH_SHORT).show()
                    }
                },
                onDeleteForever = { reminder ->
                    scope.launch {
                        withContext(Dispatchers.IO) {
                            AlarmScheduler.cancelReminder(context, reminder.id)
                            dao.deleteReminder(reminder)
                            ReminderWidgetProvider.notifyAllWidgets(context)
                        }
                    }
                },
                onEmptyRecycleBinClick = {
                    showEmptyRecycleDialog = true
                },
                onQuickSave = { rawText, catId ->
                    scope.launch {
                        val parsed = ReminderImporter.parseVoiceInput(rawText)
                        val now = System.currentTimeMillis()
                        val entity = ReminderEntity(
                            title = parsed.title.ifBlank { rawText.trim() },
                            triggerTimeMillis = parsed.triggerTimeMillis,
                            isAllDay = false,
                            placeName = null,
                            categoryId = catId,
                            alertStrength = AlertStrength.MEDIUM.name,
                            repeatRuleJson = converters.repeatRuleToJson(parsed.repeatRule),
                            checklistJson = "",
                            imageUri = null,
                            isStarred = false,
                            isCompleted = false,
                            createdAtMillis = now,
                            lastModifiedMillis = now
                        )
                        withContext(Dispatchers.IO) {
                            val newId = dao.insertReminder(entity)
                            val saved = entity.copy(id = newId)
                            if (saved.triggerTimeMillis != null && saved.triggerTimeMillis > now) {
                                AlarmScheduler.scheduleReminder(context, saved)
                            }
                            ReminderWidgetProvider.notifyAllWidgets(context)
                        }
                        Toast.makeText(context, "Reminder saved", Toast.LENGTH_SHORT).show()
                    }
                },
                onExpandToFullEditor = { initialText, openChecklist, openTime, openPlace, imgUri, catId ->
                    editingReminderId = null
                    draftTitle = initialText
                    draftChecklist = if (openChecklist) listOf(ChecklistItem(text = "")) else emptyList()
                    draftImageUri = imgUri
                    draftTriggerMillis = if (openTime) {
                        Calendar.getInstance().apply {
                            add(Calendar.HOUR_OF_DAY, 1)
                            set(Calendar.MINUTE, 0)
                            set(Calendar.SECOND, 0)
                        }.timeInMillis
                    } else null
                    draftIsAllDay = false
                    draftPlaceName = if (openPlace) " " else ""
                    draftCategoryId = catId
                    draftAlertStrength = AlertStrength.MEDIUM
                    draftRepeatRule = RepeatRule()
                    draftIsStarred = false
                    currentScreen = AppScreen.CREATE_EDIT
                },
                onVoiceInputClick = {
                    if (ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.RECORD_AUDIO
                        ) == PackageManager.PERMISSION_GRANTED
                    ) {
                        launchSpeechRecognizer(context, voiceLauncher)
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
                placeName = draftPlaceName,
                onPlaceNameChange = { draftPlaceName = it },
                categories = categories,
                selectedCategoryId = draftCategoryId,
                onCategorySelect = { draftCategoryId = it },
                alertStrength = draftAlertStrength,
                onAlertStrengthChange = { draftAlertStrength = it },
                repeatRule = draftRepeatRule,
                isStarred = draftIsStarred,
                onToggleStar = { draftIsStarred = !draftIsStarred },
                onOpenRepeatScreen = { currentScreen = AppScreen.REPEAT },
                onCancel = {
                    currentScreen = if (editingReminderId != null && detailReminderId != null) {
                        AppScreen.DETAIL
                    } else {
                        AppScreen.HOME
                    }
                },
                onSave = {
                    val cleanChecklist = draftChecklist.filter { it.text.isNotBlank() }
                    if (draftTitle.isBlank() && cleanChecklist.isEmpty()) {
                        Toast.makeText(context, "Enter a title or checklist item", Toast.LENGTH_SHORT).show()
                    } else {
                        scope.launch {
                            val now = System.currentTimeMillis()
                            val existing = editingReminderId?.let { id ->
                                (activeReminders + completedReminders + deletedReminders).firstOrNull { it.id == id }
                            }
                            val entity = ReminderEntity(
                                id = editingReminderId ?: 0L,
                                title = draftTitle.trim(),
                                triggerTimeMillis = draftTriggerMillis,
                                isAllDay = draftIsAllDay,
                                placeName = draftPlaceName.trim().ifBlank { null },
                                categoryId = draftCategoryId,
                                alertStrength = draftAlertStrength.name,
                                repeatRuleJson = converters.repeatRuleToJson(draftRepeatRule),
                                checklistJson = converters.checklistToJson(cleanChecklist),
                                imageUri = draftImageUri,
                                isStarred = draftIsStarred,
                                isCompleted = existing?.isCompleted ?: false,
                                completedAtMillis = existing?.completedAtMillis,
                                isDeleted = false,
                                deletedAtMillis = null,
                                createdAtMillis = existing?.createdAtMillis ?: now,
                                lastModifiedMillis = now
                            )
                            withContext(Dispatchers.IO) {
                                val savedId = if (editingReminderId != null) {
                                    dao.updateReminder(entity)
                                    entity.id
                                } else {
                                    dao.insertReminder(entity)
                                }
                                val finalEntity = entity.copy(id = savedId)
                                AlarmScheduler.cancelReminder(context, savedId)
                                if (!finalEntity.isCompleted && finalEntity.triggerTimeMillis != null && finalEntity.triggerTimeMillis > now) {
                                    AlarmScheduler.scheduleReminder(context, finalEntity)
                                }
                                ReminderWidgetProvider.notifyAllWidgets(context)
                            }
                            currentScreen = AppScreen.HOME
                        }
                    }
                }
            )
        }

        AppScreen.REPEAT -> {
            RepeatScreen(
                initialRule = draftRepeatRule,
                baseTriggerMillis = draftTriggerMillis,
                onBack = { currentScreen = AppScreen.CREATE_EDIT },
                onDone = { updatedRule ->
                    draftRepeatRule = updatedRule
                    currentScreen = AppScreen.CREATE_EDIT
                }
            )
        }

        AppScreen.DETAIL -> {
            val target = detailReminder
            if (target == null) {
                currentScreen = AppScreen.HOME
            } else {
                val matchedCategory = categories.firstOrNull { it.id == target.categoryId }
                DetailScreen(
                    reminder = target,
                    category = matchedCategory,
                    converters = converters,
                    onBack = { currentScreen = AppScreen.HOME },
                    onEdit = {
                        editingReminderId = target.id
                        draftTitle = target.title
                        draftChecklist = converters.jsonToChecklist(target.checklistJson)
                        draftImageUri = target.imageUri
                        draftTriggerMillis = target.triggerTimeMillis
                        draftIsAllDay = target.isAllDay
                        draftPlaceName = target.placeName.orEmpty()
                        draftCategoryId = target.categoryId
                        draftAlertStrength = AlertStrength.fromName(target.alertStrength)
                        draftRepeatRule = converters.jsonToRepeatRule(target.repeatRuleJson)
                        draftIsStarred = target.isStarred
                        currentScreen = AppScreen.CREATE_EDIT
                    },
                    onToggleComplete = {
                        scope.launch {
                            val now = System.currentTimeMillis()
                            val updated = target.copy(
                                isCompleted = !target.isCompleted,
                                completedAtMillis = if (!target.isCompleted) now else null,
                                lastModifiedMillis = now
                            )
                            withContext(Dispatchers.IO) {
                                dao.updateReminder(updated)
                                if (updated.isCompleted) {
                                    AlarmScheduler.cancelReminder(context, updated.id)
                                } else if (updated.triggerTimeMillis != null && updated.triggerTimeMillis > now) {
                                    AlarmScheduler.scheduleReminder(context, updated)
                                }
                                ReminderWidgetProvider.notifyAllWidgets(context)
                            }
                        }
                    },
                    onRescheduleMillis = { newMillis ->
                        scope.launch {
                            val now = System.currentTimeMillis()
                            val updated = target.copy(
                                triggerTimeMillis = newMillis,
                                isAllDay = false,
                                isCompleted = false,
                                completedAtMillis = null,
                                lastModifiedMillis = now
                            )
                            withContext(Dispatchers.IO) {
                                dao.updateReminder(updated)
                                AlarmScheduler.cancelReminder(context, updated.id)
                                if (newMillis > now) {
                                    AlarmScheduler.scheduleReminder(context, updated)
                                }
                                ReminderWidgetProvider.notifyAllWidgets(context)
                            }
                            Toast.makeText(context, "Reminder rescheduled", Toast.LENGTH_SHORT).show()
                        }
                    },
                    onShare = {
                        val shareLines = mutableListOf<String>()
                        if (target.title.isNotBlank()) shareLines.add(target.title)
                        target.triggerTimeMillis?.let { millis ->
                            val fmt = SimpleDateFormat("EEE, MMM d, yyyy h:mm a", Locale.getDefault())
                            shareLines.add("Time: ${fmt.format(Date(millis))}")
                        }
                        if (!target.placeName.isNullOrBlank()) {
                            shareLines.add("Place: ${target.placeName}")
                        }
                        val items = converters.jsonToChecklist(target.checklistJson)
                        items.forEach { item ->
                            shareLines.add("${if (item.isChecked) "[x]" else "[ ]"} ${item.text}")
                        }
                        val sendIntent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, shareLines.joinToString(Character.toString(10.toChar())))
                        }
                        context.startActivity(Intent.createChooser(sendIntent, "Share reminder"))
                    },
                    onDelete = {
                        scope.launch {
                            val now = System.currentTimeMillis()
                            val recycled = target.copy(
                                isDeleted = true,
                                deletedAtMillis = now,
                                lastModifiedMillis = now
                            )
                            withContext(Dispatchers.IO) {
                                dao.updateReminder(recycled)
                                AlarmScheduler.cancelReminder(context, recycled.id)
                                ReminderWidgetProvider.notifyAllWidgets(context)
                            }
                            currentScreen = AppScreen.HOME
                            Toast.makeText(context, "Moved to Recycle", Toast.LENGTH_SHORT).show()
                        }
                    }
                )
            }
        }
    }

    if (showImportDialog) {
        AlertDialog(
            onDismissRequest = { showImportDialog = false },
            title = { Text("Import ${importedCandidates.size} reminders") },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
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
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = candidate.title,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 15.sp
                                )
                                candidate.triggerTimeMillis?.let { millis ->
                                    val fmt = SimpleDateFormat("EEE, MMM d, yyyy h:mm a", Locale.getDefault())
                                    Text(
                                        text = fmt.format(Date(millis)),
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
                        val toImport = importedCandidates.filterIndexed { idx, _ -> idx in selectedCandidateIndices }
                        showImportDialog = false
                        scope.launch {
                            val now = System.currentTimeMillis()
                            val targetCatId = selectedCategoryId ?: (categories.firstOrNull()?.id ?: 1L)
                            withContext(Dispatchers.IO) {
                                toImport.forEach { item ->
                                    val entity = ReminderEntity(
                                        title = item.title,
                                        triggerTimeMillis = item.triggerTimeMillis,
                                        isAllDay = false,
                                        placeName = null,
                                        categoryId = targetCatId,
                                        alertStrength = AlertStrength.MEDIUM.name,
                                        repeatRuleJson = converters.repeatRuleToJson(item.repeatRule),
                                        checklistJson = "",
                                        imageUri = null,
                                        isStarred = false,
                                        isCompleted = false,
                                        createdAtMillis = now,
                                        lastModifiedMillis = now
                                    )
                                    val newId = dao.insertReminder(entity)
                                    val saved = entity.copy(id = newId)
                                    if (saved.triggerTimeMillis != null && saved.triggerTimeMillis > now) {
                                        AlarmScheduler.scheduleReminder(context, saved)
                                    }
                                }
                                ReminderWidgetProvider.notifyAllWidgets(context)
                            }
                            Toast.makeText(context, "Imported ${toImport.size} reminders", Toast.LENGTH_SHORT).show()
                        }
                    }
                ) {
                    Text("Import (${selectedCandidateIndices.size})", color = AccentBlue, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showImportDialog = false }) {
                    Text("Cancel", color = TextSecondary)
                }
            }
        )
    }

    if (showSettingsDialog) {
        SettingsAndSoundDialog(
            onDismiss = { showSettingsDialog = false }
        )
    }

    if (showAboutDialog) {
        val aboutLines = listOf(
            "MyReminder v${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})",
            "",
            "• Voice & Screenshot OCR reminder import",
            "• Custom weekly, monthly & yearly repeat rules",
            "• Galaxy Watch 9 alert & custom ringtone/vibration",
            "• Recycle bin with configurable auto-delete days",
            "• System Dark/Light theme & Home Screen Widget"
        ).joinToString(Character.toString(10.toChar()))

        AlertDialog(
            onDismissRequest = { showAboutDialog = false },
            title = { Text("About MyReminder") },
            text = {
                Text(
                    text = aboutLines,
                    fontSize = 14.sp,
                    lineHeight = 20.sp
                )
            },
            confirmButton = {
                TextButton(onClick = { showAboutDialog = false }) {
                    Text("OK", color = AccentBlue, fontWeight = FontWeight.Bold)
                }
            }
        )
    }

    if (showEmptyRecycleDialog) {
        AlertDialog(
            onDismissRequest = { showEmptyRecycleDialog = false },
            title = { Text("Empty Recycle?") },
            text = { Text("Permanently delete all ${deletedReminders.size} items in Recycle? This cannot be undone.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showEmptyRecycleDialog = false
                        scope.launch {
                            withContext(Dispatchers.IO) {
                                dao.emptyRecycleBin()
                            }
                            Toast.makeText(context, "Recycle emptied", Toast.LENGTH_SHORT).show()
                        }
                    }
                ) {
                    Text("Empty", color = PastTimeOrange, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showEmptyRecycleDialog = false }) {
                    Text("Cancel", color = TextSecondary)
                }
            }
        )
    }
}

@Composable
private fun SettingsAndSoundDialog(
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var ringtoneTitle by remember { mutableStateOf(AlertPreferences.getRingtoneTitle(context)) }
    var selectedVibIndex by remember { mutableStateOf(AlertPreferences.getVibrationIndex(context)) }
    var watchPulseEnabled by remember { mutableStateOf(AlertPreferences.isWatchPulseEnabled(context)) }
    var completedRetention by remember { mutableStateOf(AlertPreferences.getCompletedRetentionDays(context)) }
    var recycleRetention by remember { mutableStateOf(AlertPreferences.getRecycleRetentionDays(context)) }
    var selectedWidgetTheme by remember { mutableStateOf(WidgetColorTheme.fromKey(AlertPreferences.getWidgetThemeKey(context))) }

    DisposableEffect(Unit) {
        onDispose {
            AlertPreferences.stopTestAlert()
        }
    }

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

    val retentionOptions = listOf(0 to "Never", 7 to "7d", 14 to "14d", 30 to "30d", 90 to "90d")

    AlertDialog(
        onDismissRequest = {
            AlertPreferences.stopTestAlert()
            onDismiss()
        },
        title = { Text("Settings & sound") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 440.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text("Alarm Ringtone", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = AccentBlue)
                Surface(
                    color = BgGray,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            val currentUri = AlertPreferences.getRingtoneUri(context)
                            val intent = Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
                                putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALARM)
                                putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, "Select Reminder Ringtone")
                                putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, true)
                                putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
                                putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, currentUri)
                            }
                            ringtonePickerLauncher.launch(intent)
                        }
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Outlined.VolumeUp, contentDescription = null, tint = AccentBlue)
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(ringtoneTitle, fontSize = 14.sp, color = TextPrimary)
                        }
                        Text("Change", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = AccentBlue)
                    }
                }

                Text("Vibration Pattern", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = AccentBlue)
                AlertPreferences.VIBRATION_LABELS.forEachIndexed { idx, label ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                selectedVibIndex = idx
                                AlertPreferences.setVibrationIndex(context, idx)
                            }
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = selectedVibIndex == idx,
                            onClick = {
                                selectedVibIndex = idx
                                AlertPreferences.setVibrationIndex(context, idx)
                            }
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(label, fontSize = 14.sp)
                    }
                }

                OutlinedButton(
                    onClick = { AlertPreferences.playTestAlert(context) },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Outlined.NotificationsActive, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Test Ringtone & Vibration (3s)")
                }

                HorizontalDivider(color = DividerGray)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Remind every 8 seconds on Watch", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        Text("Re-alerts Galaxy Watch until dismissed", fontSize = 12.sp, color = TextSecondary)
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

                Text("Widget Accent Color", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = AccentBlue)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    WidgetColorTheme.entries.forEach { themeOption ->
                        val isSelected = themeOption == selectedWidgetTheme
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(Color(themeOption.headerColorInt))
                                .border(
                                    width = if (isSelected) 3.dp else 1.dp,
                                    color = if (isSelected) TextPrimary else DividerGray,
                                    shape = CircleShape
                                )
                                .clickable {
                                    selectedWidgetTheme = themeOption
                                    AlertPreferences.setWidgetThemeKey(context, themeOption.key())
                                    ReminderWidgetProvider.notifyAllWidgets(context)
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = themeOption.label,
                                    tint = Color.White,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }

                HorizontalDivider(color = DividerGray)

                Text("Auto-delete Completed Reminders", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = AccentBlue)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    retentionOptions.forEach { (days, label) ->
                        FilterChip(
                            selected = completedRetention == days,
                            onClick = {
                                completedRetention = days
                                AlertPreferences.setCompletedRetentionDays(context, days)
                            },
                            label = { Text(label, fontSize = 12.sp) }
                        )
                    }
                }

                Text("Auto-delete Recycle Items", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = AccentBlue)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    retentionOptions.forEach { (days, label) ->
                        FilterChip(
                            selected = recycleRetention == days,
                            onClick = {
                                recycleRetention = days
                                AlertPreferences.setRecycleRetentionDays(context, days)
                            },
                            label = { Text(label, fontSize = 12.sp) }
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    AlertPreferences.stopTestAlert()
                    onDismiss()
                }
            ) {
                Text("Done", color = AccentBlue, fontWeight = FontWeight.Bold)
            }
        }
    )
}

private fun launchSpeechRecognizer(
    context: Context,
    launcher: androidx.activity.result.ActivityResultLauncher<Intent>
) {
    val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
        putExtra(RecognizerIntent.EXTRA_PROMPT, "Speak your reminder (e.g., Pay rent tomorrow at 9 AM)")
    }
    try {
        launcher.launch(intent)
    } catch (_: Exception) {
        Toast.makeText(context, "Speech recognition is not available on this device", Toast.LENGTH_SHORT).show()
    }
}

private fun exportRemindersToJson(
    context: Context,
    uri: Uri,
    reminders: List<ReminderEntity>,
    categories: List<CategoryEntity>
): Boolean {
    return try {
        val root = JSONObject()
        root.put("version", BuildConfig.VERSION_CODE)
        root.put("exportedAtMillis", System.currentTimeMillis())

        val catArr = JSONArray()
        categories.forEach { cat ->
            val obj = JSONObject()
            obj.put("id", cat.id)
            obj.put("name", cat.name)
            obj.put("colorHex", cat.colorHex)
            obj.put("iconType", cat.iconType)
            obj.put("isShared", cat.isShared)
            catArr.put(obj)
        }
        root.put("categories", catArr)

        val remArr = JSONArray()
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
            remArr.put(obj)
        }
        root.put("reminders", remArr)

        context.contentResolver.openOutputStream(uri)?.use { out ->
            out.write(root.toString(2).toByteArray(Charsets.UTF_8))
        }
        true
    } catch (_: Exception) {
        false
    }
}

private suspend fun importRemindersFromJson(
    context: Context,
    uri: Uri,
    dao: ReminderDao
): Int {
    return try {
        val raw = context.contentResolver.openInputStream(uri)?.use { input ->
            input.bufferedReader(Charsets.UTF_8).readText()
        } ?: return -1

        val root = JSONObject(raw)
        val remArr = root.optJSONArray("reminders") ?: return -1
        var count = 0
        val now = System.currentTimeMillis()
        for (i in 0 until remArr.length()) {
            val obj = remArr.optJSONObject(i) ?: continue
            val triggerMillis = if (obj.has("triggerTimeMillis") && !obj.isNull("triggerTimeMillis")) {
                obj.optLong("triggerTimeMillis")
            } else null

            val entity = ReminderEntity(
                title = obj.optString("title", "Untitled reminder"),
                triggerTimeMillis = triggerMillis,
                isAllDay = obj.optBoolean("isAllDay", false),
                placeName = if (obj.has("placeName") && !obj.isNull("placeName")) obj.optString("placeName") else null,
                categoryId = obj.optLong("categoryId", 1L),
                alertStrength = obj.optString("alertStrength", AlertStrength.MEDIUM.name),
                repeatRuleJson = obj.optString("repeatRuleJson", ""),
                checklistJson = obj.optString("checklistJson", ""),
                imageUri = null,
                isStarred = obj.optBoolean("isStarred", false),
                isCompleted = obj.optBoolean("isCompleted", false),
                completedAtMillis = if (obj.has("completedAtMillis") && !obj.isNull("completedAtMillis")) obj.optLong("completedAtMillis") else null,
                isDeleted = obj.optBoolean("isDeleted", false),
                deletedAtMillis = if (obj.has("deletedAtMillis") && !obj.isNull("deletedAtMillis")) obj.optLong("deletedAtMillis") else null,
                createdAtMillis = obj.optLong("createdAtMillis", now),
                lastModifiedMillis = now
            )
            val newId = dao.insertReminder(entity)
            val saved = entity.copy(id = newId)
            if (!saved.isDeleted && !saved.isCompleted && saved.triggerTimeMillis != null && saved.triggerTimeMillis > now) {
                AlarmScheduler.scheduleReminder(context, saved)
            }
            count++
        }
        count
    } catch (_: Exception) {
        -1
    }
}
