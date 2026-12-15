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
import java.util.Calendar
import java.util.Locale

var BgGray by mutableStateOf(Color(0xFFF4F5F7))
var CardWhite by mutableStateOf(Color(0xFFFFFFFF))
var TextPrimary by mutableStateOf(Color(0xFF1A1C1E))
var TextSecondary by mutableStateOf(Color(0xFF6B7280))
var DividerGray by mutableStateOf(Color(0xFFE5E7EB))
var PastTimeOrange by mutableStateOf(Color(0xFFE65100))
val AccentBlue = Color(0xFF2563EB)

private enum class ActiveScreen {
    HOME,
    CREATE_EDIT,
    REPEAT,
    DETAIL
}

class MainActivity : ComponentActivity() {

    private var widgetActionState by mutableStateOf<Pair<String, Long>?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        handleWidgetIntent(intent)

        setContent {
            val isDark = isSystemInDarkTheme()
            LaunchedEffect(isDark) {
                if (isDark) {
                    BgGray = Color(0xFF121316)
                    CardWhite = Color(0xFF1E2025)
                    TextPrimary = Color(0xFFF3F4F6)
                    TextSecondary = Color(0xFF9CA3AF)
                    DividerGray = Color(0xFF2E323B)
                    PastTimeOrange = Color(0xFFFF8A65)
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
                    onWidgetActionConsumed = { widgetActionState = null }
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
        val action = intent?.getStringExtra(ReminderWidgetProvider.EXTRA_WIDGET_ACTION) ?: return
        val reminderId = intent.getLongExtra(ReminderWidgetProvider.EXTRA_REMINDER_ID, -1L)
        widgetActionState = action to reminderId
    }
}

@Composable
private fun MyReminderApp(
    widgetAction: Pair<String, Long>?,
    onWidgetActionConsumed: () -> Unit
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

    var currentScreen by remember { mutableStateOf(ActiveScreen.HOME) }
    var previousScreenBeforeEdit by remember { mutableStateOf(ActiveScreen.HOME) }

    var selectedCategoryId by remember { mutableStateOf<Long?>(null) }
    var showCompleted by remember { mutableStateOf(false) }
    var showRecycle by remember { mutableStateOf(false) }
    var focusQuickAddTrigger by remember { mutableStateOf(0) }

    var detailReminderId by remember { mutableStateOf<Long?>(null) }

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

    // Dialog & import states
    var isImporting by remember { mutableStateOf(false) }
    var importedCandidates by remember { mutableStateOf<List<ImportedReminderCandidate>>(emptyList()) }
    var selectedCandidateIndices by remember { mutableStateOf<Set<Int>>(emptySet()) }
    var showImportDialog by remember { mutableStateOf(false) }

    var showSettingsDialog by remember { mutableStateOf(false) }
    var showAboutDialog by remember { mutableStateOf(false) }
    var showEmptyRecycleConfirm by remember { mutableStateOf(false) }

    var currentRingtoneTitle by remember { mutableStateOf(AlertPreferences.getRingtoneTitle(context)) }
    var selectedVibrationIndex by remember { mutableStateOf(AlertPreferences.getVibrationIndex(context)) }
    var watchPulseEnabled by remember { mutableStateOf(AlertPreferences.isWatchPulseEnabled(context)) }
    var completedRetentionDays by remember { mutableStateOf(AlertPreferences.getCompletedRetentionDays(context)) }
    var recycleRetentionDays by remember { mutableStateOf(AlertPreferences.getRecycleRetentionDays(context)) }
    var widgetTheme by remember { mutableStateOf(WidgetColorTheme.fromKey(AlertPreferences.getWidgetThemeKey(context))) }

    // Notification permission request on Android 13+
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
        withContext(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            if (completedRetentionDays > 0) {
                dao.purgeOldCompletedReminders(now - completedRetentionDays * 86_400_000L)
            }
            if (recycleRetentionDays > 0) {
                dao.purgeOldDeletedReminders(now - recycleRetentionDays * 86_400_000L)
            }
        }
        ReminderWidgetProvider.notifyAllWidgets(context)
    }

    // Handle widget deep links
    LaunchedEffect(widgetAction) {
        val actionPair = widgetAction ?: return@LaunchedEffect
        val (action, remId) = actionPair
        if (action == ReminderWidgetProvider.ACTION_QUICK_ADD) {
            selectedCategoryId = null
            showCompleted = false
            showRecycle = false
            currentScreen = ActiveScreen.HOME
            focusQuickAddTrigger += 1
        } else if (action == ReminderWidgetProvider.ACTION_OPEN_DETAIL && remId > 0L) {
            detailReminderId = remId
            currentScreen = ActiveScreen.DETAIL
        }
        onWidgetActionConsumed()
    }

    // Predictive back-swipe navigation
    BackHandler(enabled = currentScreen != ActiveScreen.HOME) {
        currentScreen = when (currentScreen) {
            ActiveScreen.REPEAT -> ActiveScreen.CREATE_EDIT
            ActiveScreen.CREATE_EDIT -> previousScreenBeforeEdit
            ActiveScreen.DETAIL -> ActiveScreen.HOME
            ActiveScreen.HOME -> ActiveScreen.HOME
        }
    }

    // System Ringtone Picker launcher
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
            currentRingtoneTitle = AlertPreferences.getRingtoneTitle(context)
        }
    }

    // Voice recognition launcher
    val voiceLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val spoken = result.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()
                ?.trim()
                .orEmpty()
            if (spoken.isNotEmpty()) {
                val parsed = ReminderImporter.parseVoiceInput(spoken)
                scope.launch {
                    val entity = ReminderEntity(
                        title = parsed.title,
                        triggerTimeMillis = parsed.triggerTimeMillis,
                        categoryId = selectedCategoryId ?: 1L,
                        alertStrength = AlertStrength.MEDIUM.name
                    )
                    val newId = withContext(Dispatchers.IO) { dao.insertReminder(entity) }
                    if (entity.triggerTimeMillis != null) {
                        AlarmScheduler.scheduleReminder(context, entity.copy(id = newId))
                    }
                    ReminderWidgetProvider.notifyAllWidgets(context)
                    Toast.makeText(context, "Added: ${parsed.title}", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    val audioPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            launchVoiceRecognizer(context, voiceLauncher)
        } else {
            Toast.makeText(context, "Microphone permission is required for voice reminders", Toast.LENGTH_SHORT).show()
        }
    }

    // Screenshot OCR picker launcher
    val screenshotPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetMultipleContents()
    ) { uris ->
        if (uris.isNotEmpty()) {
            isImporting = true
            scope.launch {
                val extracted = withContext(Dispatchers.IO) {
                    ReminderImporter.extractRemindersFromScreenshots(context, uris)
                }
                isImporting = false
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

    // JSON Backup Export launcher
    val exportBackupLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val jsonText = withContext(Dispatchers.IO) {
                    buildBackupJson(dao.getActiveRemindersSync())
                }
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(jsonText.toByteArray(Charsets.UTF_8))
                    }
                }
                Toast.makeText(context, "Backup exported", Toast.LENGTH_SHORT).show()
            }
        }
    }

    // JSON Backup Restore launcher
    val restoreBackupLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val raw = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }.orEmpty()
                }
                val restoredCount = withContext(Dispatchers.IO) {
                    restoreFromBackupJson(context, dao, raw)
                }
                ReminderWidgetProvider.notifyAllWidgets(context)
                Toast.makeText(context, "Restored $restoredCount reminders", Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun openEditorForNew(
        prefillTitle: String,
        addChecklist: Boolean,
        addTime: Boolean,
        addPlace: Boolean,
        imageUri: String?,
        catId: Long
    ) {
        editingReminderId = null
        editTitle = prefillTitle
        editChecklist = if (addChecklist) listOf(ChecklistItem(text = "")) else emptyList()
        editImageUri = imageUri
        editTriggerMillis = if (addTime) {
            Calendar.getInstance().apply {
                add(Calendar.HOUR_OF_DAY, 1)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
            }.timeInMillis
        } else null
        editIsAllDay = false
        editPlaceName = if (addPlace) " " else ""
        editCategoryId = catId
        editAlertStrength = AlertStrength.MEDIUM
        editRepeatRule = RepeatRule()
        editIsStarred = false
        previousScreenBeforeEdit = ActiveScreen.HOME
        currentScreen = ActiveScreen.CREATE_EDIT
    }

    fun openEditorForExisting(reminder: ReminderEntity, fromScreen: ActiveScreen) {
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
        previousScreenBeforeEdit = fromScreen
        currentScreen = ActiveScreen.CREATE_EDIT
    }

    when (currentScreen) {
        ActiveScreen.HOME -> {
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
                        val palette = listOf(0xFF2563EB, 0xFF059669, 0xFFD97706, 0xFF7C3AED, 0xFFDC2626)
                        val color = palette[categories.size % palette.size]
                        withContext(Dispatchers.IO) {
                            dao.insertCategory(
                                CategoryEntity(
                                    name = name.trim(),
                                    colorHex = color,
                                    iconType = "LIST"
                                )
                            )
                        }
                    }
                },
                onToggleComplete = { reminder ->
                    scope.launch {
                        val nowCompleted = !reminder.isCompleted
                        val updated = reminder.copy(
                            isCompleted = nowCompleted,
                            completedAtMillis = if (nowCompleted) System.currentTimeMillis() else null,
                            lastModifiedMillis = System.currentTimeMillis()
                        )
                        withContext(Dispatchers.IO) { dao.updateReminder(updated) }
                        if (nowCompleted) {
                            AlarmScheduler.cancelReminder(context, reminder.id)
                        } else if (updated.triggerTimeMillis != null && updated.triggerTimeMillis > System.currentTimeMillis()) {
                            AlarmScheduler.scheduleReminder(context, updated)
                        }
                        ReminderWidgetProvider.notifyAllWidgets(context)
                    }
                },
                onOpenDetail = { reminder ->
                    detailReminderId = reminder.id
                    currentScreen = ActiveScreen.DETAIL
                },
                onMoveToRecycle = { reminder ->
                    scope.launch {
                        val recycled = reminder.copy(
                            isDeleted = true,
                            deletedAtMillis = System.currentTimeMillis(),
                            lastModifiedMillis = System.currentTimeMillis()
                        )
                        withContext(Dispatchers.IO) { dao.updateReminder(recycled) }
                        AlarmScheduler.cancelReminder(context, reminder.id)
                        ReminderWidgetProvider.notifyAllWidgets(context)
                        Toast.makeText(context, "Moved to Recycle", Toast.LENGTH_SHORT).show()
                    }
                },
                onRestoreDeleted = { reminder ->
                    scope.launch {
                        val restored = reminder.copy(
                            isDeleted = false,
                            deletedAtMillis = null,
                            lastModifiedMillis = System.currentTimeMillis()
                        )
                        withContext(Dispatchers.IO) { dao.updateReminder(restored) }
                        if (!restored.isCompleted && restored.triggerTimeMillis != null &&
                            restored.triggerTimeMillis > System.currentTimeMillis()
                        ) {
                            AlarmScheduler.scheduleReminder(context, restored)
                        }
                        ReminderWidgetProvider.notifyAllWidgets(context)
                        Toast.makeText(context, "Restored reminder", Toast.LENGTH_SHORT).show()
                    }
                },
                onDeleteForever = { reminder ->
                    scope.launch {
                        withContext(Dispatchers.IO) { dao.deleteById(reminder.id) }
                        AlarmScheduler.cancelReminder(context, reminder.id)
                        ReminderWidgetProvider.notifyAllWidgets(context)
                    }
                },
                onEmptyRecycleBinClick = {
                    showEmptyRecycleConfirm = true
                },
                onQuickSave = { rawText, catId ->
                    scope.launch {
                        val parsed = ReminderImporter.parseVoiceInput(rawText)
                        val entity = ReminderEntity(
                            title = parsed.title,
                            triggerTimeMillis = parsed.triggerTimeMillis,
                            categoryId = catId,
                            alertStrength = AlertStrength.MEDIUM.name
                        )
                        val newId = withContext(Dispatchers.IO) { dao.insertReminder(entity) }
                        if (entity.triggerTimeMillis != null) {
                            AlarmScheduler.scheduleReminder(context, entity.copy(id = newId))
                        }
                        ReminderWidgetProvider.notifyAllWidgets(context)
                    }
                },
                onExpandToFullEditor = { title, addCheck, addTime, addPlace, imgUri, catId ->
                    openEditorForNew(title, addCheck, addTime, addPlace, imgUri, catId)
                },
                onVoiceInputClick = {
                    if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO)
                        == PackageManager.PERMISSION_GRANTED
                    ) {
                        launchVoiceRecognizer(context, voiceLauncher)
                    } else {
                        audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    }
                },
                onImportScreenshotsClick = {
                    screenshotPickerLauncher.launch("image/*")
                },
                onExportBackupClick = {
                    exportBackupLauncher.launch("myreminder_backup.json")
                },
                onRestoreBackupClick = {
                    restoreBackupLauncher.launch(arrayOf("application/json", "*/*"))
                },
                onSoundVibrationSettingsClick = {
                    currentRingtoneTitle = AlertPreferences.getRingtoneTitle(context)
                    selectedVibrationIndex = AlertPreferences.getVibrationIndex(context)
                    watchPulseEnabled = AlertPreferences.isWatchPulseEnabled(context)
                    completedRetentionDays = AlertPreferences.getCompletedRetentionDays(context)
                    recycleRetentionDays = AlertPreferences.getRecycleRetentionDays(context)
                    widgetTheme = WidgetColorTheme.fromKey(AlertPreferences.getWidgetThemeKey(context))
                    showSettingsDialog = true
                },
                onAboutClick = {
                    showAboutDialog = true
                }
            )
        }

        ActiveScreen.CREATE_EDIT -> {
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
                onOpenRepeatScreen = {
                    currentScreen = ActiveScreen.REPEAT
                },
                onCancel = {
                    currentScreen = previousScreenBeforeEdit
                },
                onSave = {
                    val cleanTitle = editTitle.trim()
                    val cleanChecklist = editChecklist.filter { it.text.isNotBlank() }
                    if (cleanTitle.isEmpty() && cleanChecklist.isEmpty()) {
                        Toast.makeText(context, "Enter a title or checklist item", Toast.LENGTH_SHORT).show()
                    } else {
                        scope.launch {
                            val now = System.currentTimeMillis()
                            val existing = editingReminderId?.let { id ->
                                withContext(Dispatchers.IO) { dao.getReminderById(id) }
                            }
                            val entity = ReminderEntity(
                                id = editingReminderId ?: 0L,
                                title = cleanTitle,
                                checklistJson = converters.checklistToJson(cleanChecklist),
                                imageUri = editImageUri,
                                triggerTimeMillis = editTriggerMillis,
                                isAllDay = editIsAllDay,
                                placeName = editPlaceName.trim().ifEmpty { null },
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
                            val savedId = withContext(Dispatchers.IO) { dao.insertReminder(entity) }
                            val finalEntity = entity.copy(id = if (entity.id == 0L) savedId else entity.id)
                            if (!finalEntity.isCompleted && finalEntity.triggerTimeMillis != null) {
                                AlarmScheduler.scheduleReminder(context, finalEntity)
                            } else {
                                AlarmScheduler.cancelReminder(context, finalEntity.id)
                            }
                            ReminderWidgetProvider.notifyAllWidgets(context)
                            detailReminderId = finalEntity.id
                            currentScreen = previousScreenBeforeEdit
                        }
                    }
                }
            )
        }

        ActiveScreen.REPEAT -> {
            RepeatScreen(
                initialRule = editRepeatRule,
                baseTriggerMillis = editTriggerMillis ?: System.currentTimeMillis(),
                onDone = { updatedRule ->
                    editRepeatRule = updatedRule
                    currentScreen = ActiveScreen.CREATE_EDIT
                },
                onCancel = {
                    currentScreen = ActiveScreen.CREATE_EDIT
                }
            )
        }

        ActiveScreen.DETAIL -> {
            val allKnown = activeReminders + completedReminders + deletedReminders
            val currentReminder = allKnown.firstOrNull { it.id == detailReminderId }
            if (currentReminder == null) {
                LaunchedEffect(Unit) { currentScreen = ActiveScreen.HOME }
            } else {
                val category = categories.firstOrNull { it.id == currentReminder.categoryId }
                DetailScreen(
                    reminder = currentReminder,
                    category = category,
                    converters = converters,
                    onBack = { currentScreen = ActiveScreen.HOME },
                    onEdit = { openEditorForExisting(currentReminder, ActiveScreen.DETAIL) },
                    onToggleComplete = {
                        scope.launch {
                            val nowCompleted = !currentReminder.isCompleted
                            val updated = currentReminder.copy(
                                isCompleted = nowCompleted,
                                completedAtMillis = if (nowCompleted) System.currentTimeMillis() else null,
                                lastModifiedMillis = System.currentTimeMillis()
                            )
                            withContext(Dispatchers.IO) { dao.updateReminder(updated) }
                            if (nowCompleted) {
                                AlarmScheduler.cancelReminder(context, currentReminder.id)
                            } else if (updated.triggerTimeMillis != null &&
                                updated.triggerTimeMillis > System.currentTimeMillis()
                            ) {
                                AlarmScheduler.scheduleReminder(context, updated)
                            }
                            ReminderWidgetProvider.notifyAllWidgets(context)
                        }
                    },
                    onToggleChecklistItem = { itemId ->
                        scope.launch {
                            val currentList = converters.jsonToChecklist(currentReminder.checklistJson)
                            val updatedList = currentList.map { item ->
                                if (item.id == itemId) item.copy(isChecked = !item.isChecked) else item
                            }
                            val updated = currentReminder.copy(
                                checklistJson = converters.checklistToJson(updatedList),
                                lastModifiedMillis = System.currentTimeMillis()
                            )
                            withContext(Dispatchers.IO) { dao.updateReminder(updated) }
                            ReminderWidgetProvider.notifyAllWidgets(context)
                        }
                    },
                    onRescheduleMillis = { newMillis ->
                        scope.launch {
                            val updated = currentReminder.copy(
                                triggerTimeMillis = newMillis,
                                isCompleted = false,
                                completedAtMillis = null,
                                lastModifiedMillis = System.currentTimeMillis()
                            )
                            withContext(Dispatchers.IO) { dao.updateReminder(updated) }
                            AlarmScheduler.scheduleReminder(context, updated)
                            ReminderWidgetProvider.notifyAllWidgets(context)
                            Toast.makeText(context, "Reminder rescheduled", Toast.LENGTH_SHORT).show()
                        }
                    },
                    onDelete = {
                        scope.launch {
                            val recycled = currentReminder.copy(
                                isDeleted = true,
                                deletedAtMillis = System.currentTimeMillis(),
                                lastModifiedMillis = System.currentTimeMillis()
                            )
                            withContext(Dispatchers.IO) { dao.updateReminder(recycled) }
                            AlarmScheduler.cancelReminder(context, currentReminder.id)
                            ReminderWidgetProvider.notifyAllWidgets(context)
                            currentScreen = ActiveScreen.HOME
                            Toast.makeText(context, "Moved to Recycle", Toast.LENGTH_SHORT).show()
                        }
                    },
                    onShare = {
                        val shareText = buildString {
                            append(currentReminder.title)
                            if (!currentReminder.placeName.isNullOrBlank()) {
                                append(" @ ${currentReminder.placeName}")
                            }
                        }
                        val sendIntent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, shareText)
                        }
                        context.startActivity(Intent.createChooser(sendIntent, "Share reminder"))
                    }
                )
            }
        }
    }

    // Screenshot Import Review Dialog
    if (showImportDialog) {
        AlertDialog(
            onDismissRequest = { showImportDialog = false },
            title = { Text("Import Reminders (${selectedCandidateIndices.size}/${importedCandidates.size})") },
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
                                val sub = listOfNotNull(
                                    candidate.displayTimeText,
                                    candidate.repeatSummary
                                ).joinToString(" • ")
                                if (sub.isNotEmpty()) {
                                    Text(text = sub, fontSize = 12.sp, color = TextSecondary)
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
                        showImportDialog = false
                        scope.launch {
                            withContext(Dispatchers.IO) {
                                toSave.forEach { item ->
                                    val entity = ReminderEntity(
                                        title = item.title,
                                        triggerTimeMillis = item.triggerTimeMillis,
                                        categoryId = selectedCategoryId ?: 1L,
                                        alertStrength = AlertStrength.MEDIUM.name,
                                        repeatRuleJson = converters.repeatRuleToJson(item.repeatRule)
                                    )
                                    val id = dao.insertReminder(entity)
                                    if (entity.triggerTimeMillis != null &&
                                        entity.triggerTimeMillis > System.currentTimeMillis()
                                    ) {
                                        AlarmScheduler.scheduleReminder(context, entity.copy(id = id))
                                    }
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
                TextButton(onClick = { showImportDialog = false }) {
                    Text("Cancel", color = TextSecondary)
                }
            }
        )
    }

    // Empty Recycle Bin confirmation
    if (showEmptyRecycleConfirm) {
        AlertDialog(
            onDismissRequest = { showEmptyRecycleConfirm = false },
            title = { Text("Empty Recycle?") },
            text = { Text("Permanently delete all reminders in Recycle? This cannot be undone.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showEmptyRecycleConfirm = false
                        scope.launch {
                            withContext(Dispatchers.IO) { dao.emptyRecycleBin() }
                            Toast.makeText(context, "Recycle emptied", Toast.LENGTH_SHORT).show()
                        }
                    }
                ) {
                    Text("Delete Forever", color = PastTimeOrange, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showEmptyRecycleConfirm = false }) {
                    Text("Cancel", color = TextSecondary)
                }
            }
        )
    }

    // Settings & Sound Dialog
    if (showSettingsDialog) {
        DisposableEffect(Unit) {
            onDispose { AlertPreferences.stopTestAlert() }
        }
        AlertDialog(
            onDismissRequest = {
                AlertPreferences.stopTestAlert()
                showSettingsDialog = false
            },
            title = { Text("Settings & Sound") },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 440.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    // Ringtone selector
                    Text("Reminder Ringtone", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    OutlinedButton(
                        onClick = {
                            val existingUri = AlertPreferences.getRingtoneUri(context)
                            val pickerIntent = Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
                                putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALL)
                                putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
                                putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, true)
                                putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, existingUri)
                            }
                            ringtonePickerLauncher.launch(pickerIntent)
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Outlined.VolumeUp, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(currentRingtoneTitle, maxLines = 1)
                    }

                    // Vibration pattern selector
                    Text("Vibration Pattern", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    AlertPreferences.VIBRATION_LABELS.forEachIndexed { idx, label ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    selectedVibrationIndex = idx
                                    AlertPreferences.setVibrationIndex(context, idx)
                                }
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = selectedVibrationIndex == idx,
                                onClick = {
                                    selectedVibrationIndex = idx
                                    AlertPreferences.setVibrationIndex(context, idx)
                                }
                            )
                            Text(label, fontSize = 14.sp)
                        }
                    }

                    // Galaxy Watch 8s continuous pulse toggle
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Remind Every 8s on Watch", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                            Text(
                                "Re-alerts Galaxy Watch every 8 seconds until dismissed",
                                fontSize = 12.sp,
                                color = TextSecondary
                            )
                        }
                        Switch(
                            checked = watchPulseEnabled,
                            onCheckedChange = { enabled ->
                                watchPulseEnabled = enabled
                                AlertPreferences.setWatchPulseEnabled(context, enabled)
                            }
                        )
                    }

                    // Test sound & vibration button
                    OutlinedButton(
                        onClick = { AlertPreferences.playTestAlert(context) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Outlined.NotificationsActive, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Test Ringtone & Vibration (3s)")
                    }

                    HorizontalDivider(color = DividerGray)

                    // Widget Accent Color picker
                    Text("Home Screen Widget Accent Color", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        WidgetColorTheme.entries.forEach { themeOption ->
                            val isSelected = themeOption == widgetTheme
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
                                        widgetTheme = themeOption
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

                    // Auto-delete retention days
                    val dayOptions = listOf(7, 14, 30, 60, 90, 0)
                    Text("Auto-Delete Completed After", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        dayOptions.take(3).forEach { days ->
                            FilterChip(
                                selected = completedRetentionDays == days,
                                onClick = {
                                    completedRetentionDays = days
                                    AlertPreferences.setCompletedRetentionDays(context, days)
                                },
                                label = { Text("${days}d") }
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        dayOptions.drop(3).forEach { days ->
                            FilterChip(
                                selected = completedRetentionDays == days,
                                onClick = {
                                    completedRetentionDays = days
                                    AlertPreferences.setCompletedRetentionDays(context, days)
                                },
                                label = { Text(if (days == 0) "Never" else "${days}d") }
                            )
                        }
                    }

                    Text("Auto-Delete Recycle Items After", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        dayOptions.take(3).forEach { days ->
                            FilterChip(
                                selected = recycleRetentionDays == days,
                                onClick = {
                                    recycleRetentionDays = days
                                    AlertPreferences.setRecycleRetentionDays(context, days)
                                },
                                label = { Text("${days}d") }
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        dayOptions.drop(3).forEach { days ->
                            FilterChip(
                                selected = recycleRetentionDays == days,
                                onClick = {
                                    recycleRetentionDays = days
                                    AlertPreferences.setRecycleRetentionDays(context, days)
                                },
                                label = { Text(if (days == 0) "Never" else "${days}d") }
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        AlertPreferences.stopTestAlert()
                        showSettingsDialog = false
                    }
                ) {
                    Text("Done", color = AccentBlue, fontWeight = FontWeight.Bold)
                }
            }
        )
    }

    // About Dialog
    if (showAboutDialog) {
        val nl = Character.toString(10.toChar())
        val aboutText = listOf(
            "Version: ${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})",
            "Package: ${context.packageName}",
            "",
            "Features:",
            "- Voice note & natural-language quick add",
            "- On-device ML Kit screenshot OCR import",
            "- Custom weekly, monthly & yearly repeat rules",
            "- Custom ringtones, vibration & Galaxy Watch 9 pulse",
            "- Do Not Disturb respect & Recycle Bin retention",
            "- Automatic System Dark / Light mode & Home Screen Widget"
        ).joinToString(nl)

        AlertDialog(
            onDismissRequest = { showAboutDialog = false },
            title = { Text("About MyReminder") },
            text = { Text(aboutText, fontSize = 14.sp) },
            confirmButton = {
                TextButton(onClick = { showAboutDialog = false }) {
                    Text("Close", color = AccentBlue, fontWeight = FontWeight.Bold)
                }
            }
        )
    }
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
        Toast.makeText(context, "Speech recognition not available on this device", Toast.LENGTH_SHORT).show()
    }
}

private fun buildBackupJson(reminders: List<ReminderEntity>): String {
    val arr = JSONArray()
    reminders.forEach { r ->
        val obj = JSONObject()
        obj.put("title", r.title)
        obj.put("checklistJson", r.checklistJson)
        obj.put("triggerTimeMillis", r.triggerTimeMillis ?: JSONObject.NULL)
        obj.put("isAllDay", r.isAllDay)
        obj.put("placeName", r.placeName ?: JSONObject.NULL)
        obj.put("categoryId", r.categoryId)
        obj.put("alertStrength", r.alertStrength)
        obj.put("repeatRuleJson", r.repeatRuleJson)
        obj.put("isStarred", r.isStarred)
        arr.put(obj)
    }
    val root = JSONObject()
    root.put("version", 2)
    root.put("reminders", arr)
    return root.toString(2)
}

private suspend fun restoreFromBackupJson(
    context: Context,
    dao: ReminderDao,
    rawJson: String
): Int {
    if (rawJson.isBlank()) return 0
    return try {
        val root = JSONObject(rawJson)
        val arr = root.optJSONArray("reminders") ?: return 0
        var count = 0
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val title = obj.optString("title", "")
            val checklistJson = obj.optString("checklistJson", "")
            if (title.isBlank() && checklistJson.isBlank()) continue
            val triggerMillis = if (obj.has("triggerTimeMillis") && !obj.isNull("triggerTimeMillis")) {
                obj.optLong("triggerTimeMillis")
            } else null
            val place = if (obj.has("placeName") && !obj.isNull("placeName")) {
                obj.optString("placeName")
            } else null
            val entity = ReminderEntity(
                title = title,
                checklistJson = checklistJson,
                triggerTimeMillis = triggerMillis,
                isAllDay = obj.optBoolean("isAllDay", false),
                placeName = place,
                categoryId = obj.optLong("categoryId", 1L),
                alertStrength = obj.optString("alertStrength", AlertStrength.MEDIUM.name),
                repeatRuleJson = obj.optString("repeatRuleJson", ""),
                isStarred = obj.optBoolean("isStarred", false)
            )
            val id = dao.insertReminder(entity)
            if (triggerMillis != null && triggerMillis > System.currentTimeMillis()) {
                AlarmScheduler.scheduleReminder(context, entity.copy(id = id))
            }
            count++
        }
        count
    } catch (_: Exception) {
        0
    }
}
