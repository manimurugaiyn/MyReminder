package com.example.myreminder

import android.Manifest
import android.app.Activity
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
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Stop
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
import java.text.SimpleDateFormat
import java.util.*

val AccentBlue = Color(0xFF1A73E8)
var BgGray by mutableStateOf(Color(0xFFF5F6F8))
var CardWhite by mutableStateOf(Color(0xFFFFFFFF))
var TextPrimary by mutableStateOf(Color(0xFF1F1F1F))
var TextSecondary by mutableStateOf(Color(0xFF5F6368))
var DividerGray by mutableStateOf(Color(0xFFE0E0E0))
var PastTimeOrange by mutableStateOf(Color(0xFFE65100))

private enum class AppScreen {
    HOME,
    CREATE_EDIT,
    REPEAT,
    DETAIL
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AlarmScheduler.ensureNotificationChannels(this)

        setContent {
            val darkTheme = isSystemInDarkTheme()

            SideEffect {
                if (darkTheme) {
                    BgGray = Color(0xFF121316)
                    CardWhite = Color(0xFF1E2025)
                    TextPrimary = Color(0xFFF1F3F4)
                    TextSecondary = Color(0xFF9AA0A6)
                    DividerGray = Color(0xFF2E3138)
                    PastTimeOrange = Color(0xFFFF8A65)
                } else {
                    BgGray = Color(0xFFF5F6F8)
                    CardWhite = Color(0xFFFFFFFF)
                    TextPrimary = Color(0xFF1F1F1F)
                    TextSecondary = Color(0xFF5F6368)
                    DividerGray = Color(0xFFE0E0E0)
                    PastTimeOrange = Color(0xFFE65100)
                }

                enableEdgeToEdge(
                    statusBarStyle = if (darkTheme) {
                        SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
                    },
                    navigationBarStyle = if (darkTheme) {
                        SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
                    }
                )
            }

            val colorScheme = if (darkTheme) {
                darkColorScheme(
                    primary = Color(0xFF8AB4F8),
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
                MyReminderApp(initialIntent = intent)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
    }
}

@Composable
private fun MyReminderApp(initialIntent: Intent?) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val db = remember { ReminderDatabase.getInstance(context) }
    val dao = remember { db.reminderDao() }
    val converters = remember { Converters() }

    val activeReminders by dao.getActiveReminders().collectAsState(initial = emptyList())
    val completedReminders by dao.getCompletedReminders().collectAsState(initial = emptyList())
    val deletedReminders by dao.getDeletedReminders().collectAsState(initial = emptyList())
    val categories by dao.getAllCategories().collectAsState(initial = emptyList())

    var selectedCategoryId by remember { mutableStateOf<Long?>(null) }
    var showCompleted by remember { mutableStateOf(false) }
    var showRecycle by remember { mutableStateOf(false) }

    var currentScreen by remember { mutableStateOf(AppScreen.HOME) }
    var detailReminderId by remember { mutableStateOf<Long?>(null) }
    var focusQuickAddTrigger by remember { mutableIntStateOf(0) }

    // Editor state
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

    // Dialog states
    var isImporting by remember { mutableStateOf(false) }
    var importedCandidates by remember { mutableStateOf<List<ImportedReminderCandidate>>(emptyList()) }
    var selectedCandidateIndices by remember { mutableStateOf<Set<Int>>(emptySet()) }
    var showImportDialog by remember { mutableStateOf(false) }

    var showSettingsDialog by remember { mutableStateOf(false) }
    var showAboutDialog by remember { mutableStateOf(false) }
    var showEmptyRecycleConfirm by remember { mutableStateOf(false) }

    // Request notification permission on Android 13+
    val notifPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        // Auto-purge expired Completed and Recycle items based on user retention settings
        withContext(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            val compDays = AlertPreferences.getCompletedRetentionDays(context)
            if (compDays > 0) {
                dao.purgeOldCompletedReminders(now - compDays * 86_400_000L)
            }
            val delDays = AlertPreferences.getRecycleRetentionDays(context)
            if (delDays > 0) {
                dao.purgeOldDeletedReminders(now - delDays * 86_400_000L)
            }
        }
    }

    // Handle widget deep links
    LaunchedEffect(initialIntent) {
        val action = initialIntent?.getStringExtra(ReminderWidgetProvider.EXTRA_WIDGET_ACTION)
        if (action == ReminderWidgetProvider.ACTION_QUICK_ADD) {
            selectedCategoryId = null
            showCompleted = false
            showRecycle = false
            currentScreen = AppScreen.HOME
            focusQuickAddTrigger++
        } else if (action == ReminderWidgetProvider.ACTION_OPEN_DETAIL) {
            val id = initialIntent.getLongExtra(ReminderWidgetProvider.EXTRA_REMINDER_ID, -1L)
            if (id > 0L) {
                detailReminderId = id
                currentScreen = AppScreen.DETAIL
            }
        }
    }

    // Predictive Back-Swipe handling
    BackHandler(enabled = currentScreen != AppScreen.HOME) {
        currentScreen = when (currentScreen) {
            AppScreen.REPEAT -> AppScreen.CREATE_EDIT
            AppScreen.CREATE_EDIT -> if (editingReminderId != null && detailReminderId == editingReminderId) AppScreen.DETAIL else AppScreen.HOME
            AppScreen.DETAIL -> AppScreen.HOME
            AppScreen.HOME -> AppScreen.HOME
        }
    }

    fun openEditorForNew(
        initialTitle: String = "",
        openChecklist: Boolean = false,
        openTime: Boolean = false,
        openPlace: Boolean = false,
        imageUri: String? = null,
        categoryId: Long = 1L,
        presetTriggerMillis: Long? = null
    ) {
        editingReminderId = null
        draftTitle = initialTitle
        draftChecklist = if (openChecklist) listOf(ChecklistItem(text = "")) else emptyList()
        draftImageUri = imageUri
        draftTriggerMillis = presetTriggerMillis ?: if (openTime) {
            Calendar.getInstance().apply {
                add(Calendar.HOUR_OF_DAY, 1)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
            }.timeInMillis
        } else null
        draftIsAllDay = false
        draftPlaceName = if (openPlace) " " else ""
        draftCategoryId = categoryId
        draftAlertStrength = AlertStrength.MEDIUM
        draftRepeatRule = RepeatRule()
        draftIsStarred = false
        currentScreen = AppScreen.CREATE_EDIT
    }

    fun openEditorForExisting(reminder: ReminderEntity) {
        editingReminderId = reminder.id
        draftTitle = reminder.title
        draftChecklist = converters.jsonToChecklist(reminder.checklistJson)
        draftImageUri = reminder.imageUri
        draftTriggerMillis = reminder.triggerTimeMillis
        draftIsAllDay = reminder.isAllDay
        draftPlaceName = reminder.placeName ?: ""
        draftCategoryId = reminder.categoryId
        draftAlertStrength = AlertStrength.fromName(reminder.alertStrength)
        draftRepeatRule = converters.jsonToRepeatRule(reminder.repeatRuleJson)
        draftIsStarred = reminder.isStarred
        currentScreen = AppScreen.CREATE_EDIT
    }

    // Voice input launcher
    val voiceLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val spoken = result.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()
                .orEmpty()
            if (spoken.isNotBlank()) {
                val parsed = ReminderImporter.parseVoiceInput(spoken)
                val catId = selectedCategoryId ?: (categories.firstOrNull()?.id ?: 1L)
                openEditorForNew(
                    initialTitle = parsed.title,
                    imageUri = null,
                    categoryId = catId,
                    presetTriggerMillis = parsed.triggerAtMillis
                )
            }
        }
    }

    // Screenshot OCR picker
    val screenshotLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetMultipleContents()
    ) { uris: List<Uri> ->
        if (uris.isNotEmpty()) {
            isImporting = true
            scope.launch {
                val candidates = ReminderImporter.extractRemindersFromScreenshots(context, uris)
                isImporting = false
                if (candidates.isEmpty()) {
                    Toast.makeText(context, "No reminders detected in selected images", Toast.LENGTH_SHORT).show()
                } else {
                    importedCandidates = candidates
                    selectedCandidateIndices = candidates.indices.toSet()
                    showImportDialog = true
                }
            }
        }
    }

    // JSON Backup Export launcher
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch(Dispatchers.IO) {
                try {
                    val all = dao.getActiveRemindersSync()
                    val arr = JSONArray()
                    all.forEach { r ->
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
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(arr.toString(2).toByteArray(Charsets.UTF_8))
                    }
                    withContext(Dispatchers.Main) {
                        Toast.makeText(context, "Exported ${all.size} reminders", Toast.LENGTH_SHORT).show()
                    }
                } catch (e: Exception) {
                    withContext(Dispatchers.Main) {
                        Toast.makeText(context, "Export failed: ${e.message}", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }

    // JSON Backup Restore launcher
    val restoreLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch(Dispatchers.IO) {
                try {
                    val text = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }.orEmpty()
                    val arr = JSONArray(text)
                    var count = 0
                    val defaultCatId = categories.firstOrNull()?.id ?: 1L
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val title = obj.optString("title").trim()
                        if (title.isBlank()) continue
                        val trigger = if (obj.has("triggerTimeMillis") && !obj.isNull("triggerTimeMillis")) {
                            obj.optLong("triggerTimeMillis")
                        } else null
                        val entity = ReminderEntity(
                            title = title,
                            checklistJson = obj.optString("checklistJson"),
                            triggerTimeMillis = trigger,
                            isAllDay = obj.optBoolean("isAllDay", false),
                            placeName = if (obj.has("placeName") && !obj.isNull("placeName")) obj.optString("placeName") else null,
                            categoryId = obj.optLong("categoryId", defaultCatId),
                            alertStrength = obj.optString("alertStrength", AlertStrength.MEDIUM.name),
                            repeatRuleJson = obj.optString("repeatRuleJson"),
                            isStarred = obj.optBoolean("isStarred", false)
                        )
                        val newId = dao.insertReminder(entity)
                        val saved = entity.copy(id = newId)
                        if (saved.triggerTimeMillis != null && saved.triggerTimeMillis > System.currentTimeMillis()) {
                            AlarmScheduler.scheduleReminder(context, saved)
                        }
                        count++
                    }
                    ReminderWidgetProvider.notifyAllWidgets(context)
                    withContext(Dispatchers.Main) {
                        Toast.makeText(context, "Restored $count reminders", Toast.LENGTH_SHORT).show()
                    }
                } catch (e: Exception) {
                    withContext(Dispatchers.Main) {
                        Toast.makeText(context, "Restore failed: ${e.message}", Toast.LENGTH_SHORT).show()
                    }
                }
            }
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
                isImporting = isImporting,
                focusQuickAddTrigger = focusQuickAddTrigger,
                onSelectCategory = { catId, comp, rec ->
                    selectedCategoryId = catId
                    showCompleted = comp
                    showRecycle = rec
                },
                onAddCategory = { name ->
                    scope.launch(Dispatchers.IO) {
                        dao.insertCategory(CategoryEntity(name = name.trim()))
                    }
                },
                onToggleComplete = { reminder ->
                    scope.launch(Dispatchers.IO) {
                        val nowCompleted = !reminder.isCompleted
                        val updated = reminder.copy(
                            isCompleted = nowCompleted,
                            completedAtMillis = if (nowCompleted) System.currentTimeMillis() else null,
                            lastModifiedMillis = System.currentTimeMillis()
                        )
                        dao.updateReminder(updated)
                        if (nowCompleted) {
                            AlarmScheduler.cancelReminder(context, updated.id)
                        } else if (updated.triggerTimeMillis != null && updated.triggerTimeMillis > System.currentTimeMillis()) {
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
                    scope.launch(Dispatchers.IO) {
                        AlarmScheduler.cancelReminder(context, reminder.id)
                        dao.updateReminder(
                            reminder.copy(
                                isDeleted = true,
                                deletedAtMillis = System.currentTimeMillis(),
                                lastModifiedMillis = System.currentTimeMillis()
                            )
                        )
                        ReminderWidgetProvider.notifyAllWidgets(context)
                    }
                },
                onRestoreDeleted = { reminder ->
                    scope.launch(Dispatchers.IO) {
                        val restored = reminder.copy(
                            isDeleted = false,
                            deletedAtMillis = null,
                            lastModifiedMillis = System.currentTimeMillis()
                        )
                        dao.updateReminder(restored)
                        if (!restored.isCompleted && restored.triggerTimeMillis != null && restored.triggerTimeMillis > System.currentTimeMillis()) {
                            AlarmScheduler.scheduleReminder(context, restored)
                        }
                        ReminderWidgetProvider.notifyAllWidgets(context)
                    }
                },
                onDeleteForever = { reminder ->
                    scope.launch(Dispatchers.IO) {
                        AlarmScheduler.cancelReminder(context, reminder.id)
                        dao.deleteReminder(reminder)
                        ReminderWidgetProvider.notifyAllWidgets(context)
                    }
                },
                onEmptyRecycleBinClick = {
                    showEmptyRecycleConfirm = true
                },
                onQuickSave = { rawText, catId ->
                    val parsed = ReminderImporter.parseVoiceInput(rawText)
                    val titleToSave = parsed.title.ifBlank { rawText.trim() }
                    if (titleToSave.isNotBlank()) {
                        scope.launch(Dispatchers.IO) {
                            val entity = ReminderEntity(
                                title = titleToSave,
                                triggerTimeMillis = parsed.triggerAtMillis,
                                categoryId = catId
                            )
                            val newId = dao.insertReminder(entity)
                            val saved = entity.copy(id = newId)
                            if (saved.triggerTimeMillis != null && saved.triggerTimeMillis > System.currentTimeMillis()) {
                                AlarmScheduler.scheduleReminder(context, saved)
                            }
                            ReminderWidgetProvider.notifyAllWidgets(context)
                        }
                    }
                },
                onExpandToFullEditor = { text, openCheck, openTime, openPlace, imgUri, catId ->
                    openEditorForNew(text, openCheck, openTime, openPlace, imgUri, catId)
                },
                onVoiceInputClick = {
                    try {
                        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                            putExtra(RecognizerIntent.EXTRA_PROMPT, "Speak your reminder...")
                        }
                        voiceLauncher.launch(intent)
                    } catch (_: Exception) {
                        Toast.makeText(context, "Speech recognition not available on this device", Toast.LENGTH_SHORT).show()
                    }
                },
                onImportScreenshotsClick = {
                    screenshotLauncher.launch("image/*")
                },
                onExportBackupClick = {
                    exportLauncher.launch("myreminder_backup.json")
                },
                onRestoreBackupClick = {
                    restoreLauncher.launch(arrayOf("application/json", "*/*"))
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
                    currentScreen = if (editingReminderId != null && detailReminderId == editingReminderId) {
                        AppScreen.DETAIL
                    } else {
                        AppScreen.HOME
                    }
                },
                onSave = {
                    val cleanTitle = draftTitle.trim()
                    val cleanChecklist = draftChecklist.filter { it.text.isNotBlank() }
                    if (cleanTitle.isBlank() && cleanChecklist.isEmpty()) {
                        Toast.makeText(context, "Enter a title or checklist item", Toast.LENGTH_SHORT).show()
                    } else {
                        scope.launch(Dispatchers.IO) {
                            val existing = editingReminderId?.let { dao.getReminderById(it) }
                            val entity = ReminderEntity(
                                id = existing?.id ?: 0L,
                                title = cleanTitle,
                                checklistJson = converters.checklistToJson(cleanChecklist),
                                imageUri = draftImageUri,
                                triggerTimeMillis = draftTriggerMillis,
                                isAllDay = draftIsAllDay,
                                placeName = draftPlaceName.trim().ifBlank { null },
                                categoryId = draftCategoryId,
                                alertStrength = draftAlertStrength.name,
                                repeatRuleJson = converters.repeatRuleToJson(draftRepeatRule),
                                isStarred = draftIsStarred,
                                isCompleted = existing?.isCompleted ?: false,
                                completedAtMillis = existing?.completedAtMillis,
                                isDeleted = false,
                                deletedAtMillis = null,
                                createdAtMillis = existing?.createdAtMillis ?: System.currentTimeMillis(),
                                lastModifiedMillis = System.currentTimeMillis()
                            )
                            val savedId = if (existing == null) {
                                dao.insertReminder(entity)
                            } else {
                                dao.updateReminder(entity)
                                existing.id
                            }
                            val finalEntity = entity.copy(id = savedId)
                            AlarmScheduler.cancelReminder(context, savedId)
                            if (!finalEntity.isCompleted && finalEntity.triggerTimeMillis != null && finalEntity.triggerTimeMillis > System.currentTimeMillis()) {
                                AlarmScheduler.scheduleReminder(context, finalEntity)
                            }
                            ReminderWidgetProvider.notifyAllWidgets(context)
                            withContext(Dispatchers.Main) {
                                detailReminderId = savedId
                                currentScreen = AppScreen.HOME
                            }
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
                    if (updatedRule.unit != RepeatUnit.NONE && draftTriggerMillis == null) {
                        draftTriggerMillis = Calendar.getInstance().apply {
                            add(Calendar.HOUR_OF_DAY, 1)
                            set(Calendar.MINUTE, 0)
                            set(Calendar.SECOND, 0)
                        }.timeInMillis
                    }
                    currentScreen = AppScreen.CREATE_EDIT
                }
            )
        }

        AppScreen.DETAIL -> {
            val allKnown = activeReminders + completedReminders + deletedReminders
            val currentReminder = allKnown.firstOrNull { it.id == detailReminderId }
            if (currentReminder == null) {
                LaunchedEffect(Unit) { currentScreen = AppScreen.HOME }
            } else {
                DetailScreen(
                    reminder = currentReminder,
                    categories = categories,
                    converters = converters,
                    onBack = { currentScreen = AppScreen.HOME },
                    onToggleComplete = {
                        scope.launch(Dispatchers.IO) {
                            val nowCompleted = !currentReminder.isCompleted
                            val updated = currentReminder.copy(
                                isCompleted = nowCompleted,
                                completedAtMillis = if (nowCompleted) System.currentTimeMillis() else null,
                                lastModifiedMillis = System.currentTimeMillis()
                            )
                            dao.updateReminder(updated)
                            if (nowCompleted) {
                                AlarmScheduler.cancelReminder(context, updated.id)
                            } else if (updated.triggerTimeMillis != null && updated.triggerTimeMillis > System.currentTimeMillis()) {
                                AlarmScheduler.scheduleReminder(context, updated)
                            }
                            ReminderWidgetProvider.notifyAllWidgets(context)
                        }
                    },
                    onToggleStar = {
                        scope.launch(Dispatchers.IO) {
                            dao.updateReminder(
                                currentReminder.copy(
                                    isStarred = !currentReminder.isStarred,
                                    lastModifiedMillis = System.currentTimeMillis()
                                )
                            )
                        }
                    },
                    onToggleChecklistItem = { idx ->
                        scope.launch(Dispatchers.IO) {
                            val list = converters.jsonToChecklist(currentReminder.checklistJson).mapIndexed { i, item ->
                                if (i == idx) item.copy(isChecked = !item.isChecked) else item
                            }
                            dao.updateReminder(
                                currentReminder.copy(
                                    checklistJson = converters.checklistToJson(list),
                                    lastModifiedMillis = System.currentTimeMillis()
                                )
                            )
                        }
                    },
                    onRescheduleMillis = { newMillis ->
                        scope.launch(Dispatchers.IO) {
                            val updated = currentReminder.copy(
                                triggerTimeMillis = newMillis,
                                isAllDay = false,
                                isCompleted = false,
                                completedAtMillis = null,
                                lastModifiedMillis = System.currentTimeMillis()
                            )
                            dao.updateReminder(updated)
                            AlarmScheduler.scheduleReminder(context, updated)
                            ReminderWidgetProvider.notifyAllWidgets(context)
                        }
                    },
                    onEdit = { openEditorForExisting(currentReminder) },
                    onDelete = {
                        scope.launch(Dispatchers.IO) {
                            AlarmScheduler.cancelReminder(context, currentReminder.id)
                            dao.updateReminder(
                                currentReminder.copy(
                                    isDeleted = true,
                                    deletedAtMillis = System.currentTimeMillis(),
                                    lastModifiedMillis = System.currentTimeMillis()
                                )
                            )
                            ReminderWidgetProvider.notifyAllWidgets(context)
                            withContext(Dispatchers.Main) {
                                currentScreen = AppScreen.HOME
                            }
                        }
                    },
                    onShare = {
                        val nl = Character.toString(10.toChar())
                        val parts = mutableListOf<String>()
                        if (currentReminder.title.isNotBlank()) parts.add(currentReminder.title)
                        currentReminder.triggerTimeMillis?.let { ms ->
                            val fmt = SimpleDateFormat("EEE, MMM d, yyyy h:mm a", Locale.getDefault())
                            parts.add("When: ${fmt.format(Date(ms))}")
                        }
                        if (!currentReminder.placeName.isNullOrBlank()) {
                            parts.add("Place: ${currentReminder.placeName}")
                        }
                        val shareIntent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, parts.joinToString(nl))
                        }
                        context.startActivity(Intent.createChooser(shareIntent, "Share reminder"))
                    }
                )
            }
        }
    }

    // Screenshot OCR Review Dialog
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
                            Column(modifier = Modifier.weight(1f)) {
                                Text(candidate.title, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                                candidate.triggerAtMillis?.let { ms ->
                                    Text(fmt.format(Date(ms)), fontSize = 12.sp, color = AccentBlue)
                                }
                                if (candidate.repeatSummary.isNotBlank()) {
                                    Text(candidate.repeatSummary, fontSize = 12.sp, color = TextSecondary)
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
                        val targetCatId = selectedCategoryId ?: (categories.firstOrNull()?.id ?: 1L)
                        showImportDialog = false
                        scope.launch(Dispatchers.IO) {
                            toImport.forEach { item ->
                                val entity = ReminderEntity(
                                    title = item.title,
                                    triggerTimeMillis = item.triggerAtMillis,
                                    categoryId = targetCatId,
                                    repeatRuleJson = item.repeatRule?.let { converters.repeatRuleToJson(it) } ?: ""
                                )
                                val newId = dao.insertReminder(entity)
                                val saved = entity.copy(id = newId)
                                if (saved.triggerTimeMillis != null && saved.triggerTimeMillis > System.currentTimeMillis()) {
                                    AlarmScheduler.scheduleReminder(context, saved)
                                }
                            }
                            ReminderWidgetProvider.notifyAllWidgets(context)
                            withContext(Dispatchers.Main) {
                                Toast.makeText(context, "Imported ${toImport.size} reminders", Toast.LENGTH_SHORT).show()
                            }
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

    // Empty Recycle Confirmation Dialog
    if (showEmptyRecycleConfirm) {
        AlertDialog(
            onDismissRequest = { showEmptyRecycleConfirm = false },
            title = { Text("Empty Recycle?") },
            text = { Text("Permanently delete all ${deletedReminders.size} items in Recycle? This cannot be undone.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showEmptyRecycleConfirm = false
                        scope.launch(Dispatchers.IO) {
                            dao.emptyRecycleBin()
                        }
                    }
                ) {
                    Text("Empty", color = PastTimeOrange, fontWeight = FontWeight.Bold)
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
        SettingsAndSoundDialog(
            onDismiss = {
                AlertPreferences.stopTestAlert()
                showSettingsDialog = false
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
            "- Custom repeat rules (weekly, monthly, yearly & duration)",
            "- Voice dictation & screenshot OCR migration",
            "- Custom ringtones, vibration & Watch 9 pulse",
            "- Automatic System Dark / Light mode & Home Widget"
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

@Composable
private fun SettingsAndSoundDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    var ringtoneTitle by remember { mutableStateOf(AlertPreferences.getRingtoneTitle(context)) }
    var vibrationIndex by remember { mutableIntStateOf(AlertPreferences.getVibrationIndex(context)) }
    var watchPulse by remember { mutableStateOf(AlertPreferences.isWatchPulseEnabled(context)) }
    var completedDays by remember { mutableIntStateOf(AlertPreferences.getCompletedRetentionDays(context)) }
    var recycleDays by remember { mutableIntStateOf(AlertPreferences.getRecycleRetentionDays(context)) }
    var widgetThemeKey by remember { mutableStateOf(AlertPreferences.getWidgetThemeKey(context)) }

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

    val retentionOptions = listOf(7 to "7d", 14 to "14d", 30 to "30d", 60 to "60d", 90 to "90d", 0 to "Never")

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Settings & Sound") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 440.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("Alarm Ringtone", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                OutlinedButton(
                    onClick = {
                        val intent = Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
                            putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALL)
                            putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
                            putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, true)
                            putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, AlertPreferences.getRingtoneUri(context))
                        }
                        ringtonePickerLauncher.launch(intent)
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Outlined.MusicNote, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(ringtoneTitle, maxLines = 1)
                }

                Text("Vibration Pattern", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                AlertPreferences.VIBRATION_LABELS.forEachIndexed { idx, label ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                vibrationIndex = idx
                                AlertPreferences.setVibrationIndex(context, idx)
                            }
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = vibrationIndex == idx,
                            onClick = {
                                vibrationIndex = idx
                                AlertPreferences.setVibrationIndex(context, idx)
                            }
                        )
                        Text(label, fontSize = 14.sp)
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { AlertPreferences.startAlertEffects(context) },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Outlined.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Test Sound", fontSize = 13.sp)
                    }
                    OutlinedButton(
                        onClick = { AlertPreferences.stopTestAlert() },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Outlined.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Stop", fontSize = 13.sp)
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Remind every 8s on Watch", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        Text("Re-alerts Galaxy Watch 9 until dismissed", fontSize = 12.sp, color = TextSecondary)
                    }
                    Switch(
                        checked = watchPulse,
                        onCheckedChange = {
                            watchPulse = it
                            AlertPreferences.setWatchPulseEnabled(context, it)
                        }
                    )
                }

                HorizontalDivider(color = DividerGray)

                Text("Widget Accent Color", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    WidgetColorTheme.entries.forEach { theme ->
                        val isSelected = theme.key() == widgetThemeKey
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(Color(theme.headerColorInt))
                                .border(
                                    width = if (isSelected) 3.dp else 1.dp,
                                    color = if (isSelected) TextPrimary else DividerGray,
                                    shape = CircleShape
                                )
                                .clickable {
                                    widgetThemeKey = theme.key()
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

                HorizontalDivider(color = DividerGray)

                Text("Auto-delete Completed after", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    retentionOptions.forEach { (days, label) ->
                        FilterChip(
                            selected = completedDays == days,
                            onClick = {
                                completedDays = days
                                AlertPreferences.setCompletedRetentionDays(context, days)
                            },
                            label = { Text(label, fontSize = 11.sp) }
                        )
                    }
                }

                Text("Auto-delete Recycle after", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    retentionOptions.forEach { (days, label) ->
                        FilterChip(
                            selected = recycleDays == days,
                            onClick = {
                                recycleDays = days
                                AlertPreferences.setRecycleRetentionDays(context, days)
                            },
                            label = { Text(label, fontSize = 11.sp) }
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Done", color = AccentBlue, fontWeight = FontWeight.Bold)
            }
        }
    )
}
