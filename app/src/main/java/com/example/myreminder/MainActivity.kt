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
import java.util.Calendar
import java.util.Date
import java.util.Locale

var BgGray by mutableStateOf(Color(0xFFF4F5F7))
var CardWhite by mutableStateOf(Color(0xFFFFFFFF))
var TextPrimary by mutableStateOf(Color(0xFF1A1C1E))
var TextSecondary by mutableStateOf(Color(0xFF6B7280))
var DividerGray by mutableStateOf(Color(0xFFE5E7EB))
var AccentBlue by mutableStateOf(Color(0xFF2563EB))
var PastTimeOrange by mutableStateOf(Color(0xFFE11D48))

private enum class AppScreen {
    HOME,
    CREATE_EDIT,
    REPEAT,
    DETAIL
}

class MainActivity : ComponentActivity() {
    private val widgetActionState = mutableStateOf<String?>(null)
    private val widgetReminderIdState = mutableStateOf<Long?>(null)
    private val widgetTriggerCounter = mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleIncomingIntent(intent)

        setContent {
            val isDark = isSystemInDarkTheme()
            SideEffect {
                if (isDark) {
                    BgGray = Color(0xFF111318)
                    CardWhite = Color(0xFF1C1F26)
                    TextPrimary = Color(0xFFF1F3F6)
                    TextSecondary = Color(0xFF9CA3AF)
                    DividerGray = Color(0xFF2E323D)
                    AccentBlue = Color(0xFF60A5FA)
                    PastTimeOrange = Color(0xFFFB7185)
                } else {
                    BgGray = Color(0xFFF4F5F7)
                    CardWhite = Color(0xFFFFFFFF)
                    TextPrimary = Color(0xFF1A1C1E)
                    TextSecondary = Color(0xFF6B7280)
                    DividerGray = Color(0xFFE5E7EB)
                    AccentBlue = Color(0xFF2563EB)
                    PastTimeOrange = Color(0xFFE11D48)
                }

                enableEdgeToEdge(
                    statusBarStyle = if (isDark) {
                        SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
                    },
                    navigationBarStyle = if (isDark) {
                        SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
                    }
                )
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
                    widgetAction = widgetActionState.value,
                    widgetReminderId = widgetReminderIdState.value,
                    widgetTriggerCounter = widgetTriggerCounter.intValue
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        val action = intent.getStringExtra(ReminderWidgetProvider.EXTRA_WIDGET_ACTION) ?: intent.action
        val reminderId = intent.getLongExtra(ReminderWidgetProvider.EXTRA_REMINDER_ID, -1L)
        if (action == ReminderWidgetProvider.ACTION_QUICK_ADD) {
            widgetActionState.value = ReminderWidgetProvider.ACTION_QUICK_ADD
            widgetReminderIdState.value = null
            widgetTriggerCounter.intValue += 1
        } else if (action == ReminderWidgetProvider.ACTION_OPEN_DETAIL && reminderId > 0L) {
            widgetActionState.value = ReminderWidgetProvider.ACTION_OPEN_DETAIL
            widgetReminderIdState.value = reminderId
            widgetTriggerCounter.intValue += 1
        }
    }
}

@Composable
private fun MyReminderApp(
    widgetAction: String?,
    widgetReminderId: Long?,
    widgetTriggerCounter: Int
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

    var editingReminderId by remember { mutableStateOf<Long?>(null) }
    var detailReminderId by remember { mutableStateOf<Long?>(null) }
    var draftTitle by remember { mutableStateOf("") }
    var draftChecklist by remember { mutableStateOf<List<ChecklistItem>>(emptyList()) }
    var draftImageUri by remember { mutableStateOf<String?>(null) }
    var draftTriggerMillis by remember { mutableStateOf<Long?>(null) }
    var draftIsAllDay by remember { mutableStateOf(false) }
    var draftPlaceName by remember { mutableStateOf("") }
    var draftCategoryId by remember { mutableLongStateOf(1L) }
    var draftAlertStrength by remember { mutableStateOf(AlertStrength.MEDIUM) }
    var draftRepeatRule by remember { mutableStateOf(RepeatRule()) }
    var draftIsStarred by remember { mutableStateOf(false) }

    var showSettingsDialog by remember { mutableStateOf(false) }
    var showAboutDialog by remember { mutableStateOf(false) }
    var isImporting by remember { mutableStateOf(false) }
    var importedCandidates by remember { mutableStateOf<List<ImportedReminderCandidate>>(emptyList()) }
    var selectedImportIndices by remember { mutableStateOf<Set<Int>>(emptySet()) }
    var showImportDialog by remember { mutableStateOf(false) }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        withContext(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            val compDays = AlertPreferences.getCompletedRetentionDays(context)
            if (compDays > 0) {
                dao.purgeOldCompletedReminders(now - compDays * 86_400_000L)
            }
            val recDays = AlertPreferences.getRecycleRetentionDays(context)
            if (recDays > 0) {
                dao.purgeOldDeletedReminders(now - recDays * 86_400_000L)
            }
        }
    }

    LaunchedEffect(widgetTriggerCounter) {
        if (widgetTriggerCounter > 0) {
            if (widgetAction == ReminderWidgetProvider.ACTION_QUICK_ADD) {
                showRecycle = false
                showCompleted = false
                currentScreen = AppScreen.HOME
                focusQuickAddTrigger += 1
            } else if (widgetAction == ReminderWidgetProvider.ACTION_OPEN_DETAIL && widgetReminderId != null) {
                detailReminderId = widgetReminderId
                currentScreen = AppScreen.DETAIL
            }
        }
    }

    val voiceLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val matches = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
            val spoken = matches?.firstOrNull()?.trim().orEmpty()
            if (spoken.isNotEmpty()) {
                val parsed = ReminderImporter.parseVoiceInput(spoken)
                editingReminderId = null
                draftTitle = parsed.title
                draftChecklist = emptyList()
                draftImageUri = null
                draftTriggerMillis = parsed.triggerTimeMillis
                draftIsAllDay = false
                draftPlaceName = ""
                draftCategoryId = selectedCategoryId ?: (categories.firstOrNull()?.id ?: 1L)
                draftAlertStrength = AlertStrength.MEDIUM
                draftRepeatRule = RepeatRule()
                draftIsStarred = false
                currentScreen = AppScreen.CREATE_EDIT
            }
        }
    }

    val screenshotLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetMultipleContents()
    ) { uris: List<Uri> ->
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
                    selectedImportIndices = extracted.indices.toSet()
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
                    try {
                        val all = activeReminders + completedReminders + deletedReminders
                        val arr = JSONArray()
                        all.forEach { r ->
                            val obj = JSONObject()
                            obj.put("title", r.title)
                            obj.put("triggerTimeMillis", r.triggerTimeMillis ?: JSONObject.NULL)
                            obj.put("isAllDay", r.isAllDay)
                            obj.put("placeName", r.placeName ?: JSONObject.NULL)
                            obj.put("categoryId", r.categoryId)
                            obj.put("alertStrength", r.alertStrength)
                            obj.put("repeatRuleJson", r.repeatRuleJson)
                            obj.put("checklistJson", r.checklistJson)
                            obj.put("isStarred", r.isStarred)
                            obj.put("isCompleted", r.isCompleted)
                            obj.put("isDeleted", r.isDeleted)
                            arr.put(obj)
                        }
                        context.contentResolver.openOutputStream(uri)?.use { out ->
                            out.write(arr.toString(2).toByteArray(Charsets.UTF_8))
                        }
                        true
                    } catch (_: Exception) {
                        false
                    }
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
                val restoredCount = withContext(Dispatchers.IO) {
                    try {
                        val raw = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                            ?: return@withContext 0
                        val arr = JSONArray(raw)
                        var count = 0
                        val now = System.currentTimeMillis()
                        for (i in 0 until arr.length()) {
                            val obj = arr.optJSONObject(i) ?: continue
                            val title = obj.optString("title", "").trim()
                            if (title.isEmpty()) continue
                            val trigger = if (obj.isNull("triggerTimeMillis")) null else obj.optLong("triggerTimeMillis")
                            val entity = ReminderEntity(
                                title = title,
                                triggerTimeMillis = trigger,
                                isAllDay = obj.optBoolean("isAllDay", false),
                                placeName = if (obj.isNull("placeName")) null else obj.optString("placeName"),
                                categoryId = obj.optLong("categoryId", 1L),
                                alertStrength = obj.optString("alertStrength", AlertStrength.MEDIUM.name),
                                repeatRuleJson = obj.optString("repeatRuleJson", ""),
                                checklistJson = obj.optString("checklistJson", ""),
                                isStarred = obj.optBoolean("isStarred", false),
                                isCompleted = obj.optBoolean("isCompleted", false),
                                isDeleted = obj.optBoolean("isDeleted", false),
                                createdAtMillis = now,
                                lastModifiedMillis = now
                            )
                            val newId = dao.insertReminder(entity)
                            val saved = entity.copy(id = newId)
                            if (!saved.isCompleted && !saved.isDeleted && saved.triggerTimeMillis != null && saved.triggerTimeMillis > now) {
                                AlarmScheduler.scheduleReminder(context, saved)
                            }
                            count++
                        }
                        ReminderWidgetProvider.notifyAllWidgets(context)
                        count
                    } catch (_: Exception) {
                        0
                    }
                }
                Toast.makeText(context, "Restored $restoredCount reminders", Toast.LENGTH_SHORT).show()
            }
        }
    }

    BackHandler(enabled = currentScreen != AppScreen.HOME) {
        currentScreen = when (currentScreen) {
            AppScreen.REPEAT -> AppScreen.CREATE_EDIT
            AppScreen.CREATE_EDIT -> if (detailReminderId != null && editingReminderId == detailReminderId) AppScreen.DETAIL else AppScreen.HOME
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
                isImporting = isImporting,
                focusQuickAddTrigger = focusQuickAddTrigger,
                onSelectCategory = { catId, completed, recycle ->
                    selectedCategoryId = catId
                    showCompleted = completed
                    showRecycle = recycle
                },
                onAddCategory = { name ->
                    scope.launch(Dispatchers.IO) {
                        dao.insertCategory(CategoryEntity(name = name.trim()))
                    }
                },
                onToggleComplete = { reminder ->
                    scope.launch(Dispatchers.IO) {
                        val now = System.currentTimeMillis()
                        val nextCompleted = !reminder.isCompleted
                        val updated = reminder.copy(
                            isCompleted = nextCompleted,
                            completedAtMillis = if (nextCompleted) now else null,
                            lastModifiedMillis = now
                        )
                        dao.updateReminder(updated)
                        if (nextCompleted) {
                            AlarmScheduler.cancelReminder(context, updated.id)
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
                    scope.launch(Dispatchers.IO) {
                        val now = System.currentTimeMillis()
                        val updated = reminder.copy(
                            isDeleted = true,
                            deletedAtMillis = now,
                            lastModifiedMillis = now
                        )
                        dao.updateReminder(updated)
                        AlarmScheduler.cancelReminder(context, updated.id)
                        ReminderWidgetProvider.notifyAllWidgets(context)
                    }
                },
                onRestoreDeleted = { reminder ->
                    scope.launch(Dispatchers.IO) {
                        val now = System.currentTimeMillis()
                        val updated = reminder.copy(
                            isDeleted = false,
                            deletedAtMillis = null,
                            lastModifiedMillis = now
                        )
                        dao.updateReminder(updated)
                        if (!updated.isCompleted && updated.triggerTimeMillis != null && updated.triggerTimeMillis > now) {
                            AlarmScheduler.scheduleReminder(context, updated)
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
                    scope.launch(Dispatchers.IO) {
                        deletedReminders.forEach { AlarmScheduler.cancelReminder(context, it.id) }
                        dao.emptyRecycleBin()
                        ReminderWidgetProvider.notifyAllWidgets(context)
                    }
                },
                onQuickSave = { rawText, catId ->
                    scope.launch(Dispatchers.IO) {
                        val parsed = ReminderImporter.parseVoiceInput(rawText)
                        val now = System.currentTimeMillis()
                        val entity = ReminderEntity(
                            title = parsed.title.ifBlank { rawText.trim() },
                            triggerTimeMillis = parsed.triggerTimeMillis,
                            categoryId = catId,
                            alertStrength = AlertStrength.MEDIUM.name,
                            createdAtMillis = now,
                            lastModifiedMillis = now
                        )
                        val id = dao.insertReminder(entity)
                        val saved = entity.copy(id = id)
                        if (saved.triggerTimeMillis != null && saved.triggerTimeMillis > now) {
                            AlarmScheduler.scheduleReminder(context, saved)
                        }
                        ReminderWidgetProvider.notifyAllWidgets(context)
                    }
                },
                onExpandToFullEditor = { initialTitle, addChecklist, addTime, addPlace, imgUri, catId ->
                    editingReminderId = null
                    detailReminderId = null
                    draftTitle = initialTitle
                    draftChecklist = if (addChecklist) listOf(ChecklistItem(text = "")) else emptyList()
                    draftImageUri = imgUri
                    draftTriggerMillis = if (addTime) {
                        Calendar.getInstance().apply {
                            add(Calendar.HOUR_OF_DAY, 1)
                            set(Calendar.MINUTE, 0)
                            set(Calendar.SECOND, 0)
                        }.timeInMillis
                    } else null
                    draftIsAllDay = false
                    draftPlaceName = if (addPlace) " " else ""
                    draftCategoryId = catId
                    draftAlertStrength = AlertStrength.MEDIUM
                    draftRepeatRule = RepeatRule()
                    draftIsStarred = false
                    currentScreen = AppScreen.CREATE_EDIT
                },
                onVoiceInputClick = {
                    try {
                        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                            putExtra(RecognizerIntent.EXTRA_PROMPT, "Speak your reminder...")
                        }
                        voiceLauncher.launch(intent)
                    } catch (_: Exception) {
                        Toast.makeText(context, "Voice recognition unavailable on this device", Toast.LENGTH_SHORT).show()
                    }
                },
                onImportScreenshotsClick = {
                    screenshotLauncher.launch("image/*")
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
                    currentScreen = if (detailReminderId != null && editingReminderId == detailReminderId) {
                        AppScreen.DETAIL
                    } else {
                        AppScreen.HOME
                    }
                },
                onSave = {
                    val cleanedChecklist = draftChecklist.filter { it.text.isNotBlank() }
                    val finalTitle = draftTitle.trim()
                    if (finalTitle.isEmpty() && cleanedChecklist.isEmpty()) {
                        Toast.makeText(context, "Enter a title or checklist item", Toast.LENGTH_SHORT).show()
                    } else {
                        scope.launch(Dispatchers.IO) {
                            val now = System.currentTimeMillis()
                            val existing = editingReminderId?.let { dao.getReminderById(it) }
                            val entity = ReminderEntity(
                                id = existing?.id ?: 0L,
                                title = finalTitle,
                                triggerTimeMillis = draftTriggerMillis,
                                isAllDay = draftIsAllDay,
                                placeName = draftPlaceName.trim().ifBlank { null },
                                categoryId = draftCategoryId,
                                alertStrength = draftAlertStrength.name,
                                repeatRuleJson = converters.repeatRuleToJson(draftRepeatRule),
                                checklistJson = converters.checklistToJson(cleanedChecklist),
                                imageUri = draftImageUri,
                                isStarred = draftIsStarred,
                                isCompleted = existing?.isCompleted ?: false,
                                completedAtMillis = existing?.completedAtMillis,
                                isDeleted = false,
                                deletedAtMillis = null,
                                createdAtMillis = existing?.createdAtMillis ?: now,
                                lastModifiedMillis = now
                            )
                            val savedId = dao.insertReminder(entity)
                            val saved = entity.copy(id = savedId)
                            if (!saved.isCompleted && saved.triggerTimeMillis != null && saved.triggerTimeMillis > now) {
                                AlarmScheduler.scheduleReminder(context, saved)
                            } else {
                                AlarmScheduler.cancelReminder(context, saved.id)
                            }
                            ReminderWidgetProvider.notifyAllWidgets(context)
                        }
                        currentScreen = AppScreen.HOME
                    }
                }
            )
        }

        AppScreen.REPEAT -> {
            RepeatScreen(
                baseTriggerMillis = draftTriggerMillis,
                initialRule = draftRepeatRule,
                onBack = { currentScreen = AppScreen.CREATE_EDIT },
                onDone = { updatedRule ->
                    draftRepeatRule = updatedRule
                    if (draftTriggerMillis == null && updatedRule.unit != RepeatUnit.NONE) {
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
            val reminder = allKnown.firstOrNull { it.id == detailReminderId }
            if (reminder == null) {
                LaunchedEffect(Unit) { currentScreen = AppScreen.HOME }
            } else {
                val category = categories.firstOrNull { it.id == reminder.categoryId }
                DetailScreen(
                    reminder = reminder,
                    category = category,
                    converters = converters,
                    onBack = { currentScreen = AppScreen.HOME },
                    onEdit = {
                        editingReminderId = reminder.id
                        draftTitle = reminder.title
                        draftChecklist = converters.jsonToChecklist(reminder.checklistJson)
                        draftImageUri = reminder.imageUri
                        draftTriggerMillis = reminder.triggerTimeMillis
                        draftIsAllDay = reminder.isAllDay
                        draftPlaceName = reminder.placeName.orEmpty()
                        draftCategoryId = reminder.categoryId
                        draftAlertStrength = AlertStrength.fromName(reminder.alertStrength)
                        draftRepeatRule = converters.jsonToRepeatRule(reminder.repeatRuleJson)
                        draftIsStarred = reminder.isStarred
                        currentScreen = AppScreen.CREATE_EDIT
                    },
                    onToggleComplete = {
                        scope.launch(Dispatchers.IO) {
                            val now = System.currentTimeMillis()
                            val nextCompleted = !reminder.isCompleted
                            val updated = reminder.copy(
                                isCompleted = nextCompleted,
                                completedAtMillis = if (nextCompleted) now else null,
                                lastModifiedMillis = now
                            )
                            dao.updateReminder(updated)
                            if (nextCompleted) {
                                AlarmScheduler.cancelReminder(context, updated.id)
                            } else if (updated.triggerTimeMillis != null && updated.triggerTimeMillis > now) {
                                AlarmScheduler.scheduleReminder(context, updated)
                            }
                            ReminderWidgetProvider.notifyAllWidgets(context)
                        }
                    },
                    onToggleChecklistItem = { index ->
                        scope.launch(Dispatchers.IO) {
                            val list = converters.jsonToChecklist(reminder.checklistJson).toMutableList()
                            if (index in list.indices) {
                                list[index] = list[index].copy(isChecked = !list[index].isChecked)
                                val updated = reminder.copy(
                                    checklistJson = converters.checklistToJson(list),
                                    lastModifiedMillis = System.currentTimeMillis()
                                )
                                dao.updateReminder(updated)
                                ReminderWidgetProvider.notifyAllWidgets(context)
                            }
                        }
                    },
                    onRescheduleMillis = { newMillis ->
                        scope.launch(Dispatchers.IO) {
                            val updated = reminder.copy(
                                triggerTimeMillis = newMillis,
                                isAllDay = false,
                                isCompleted = false,
                                completedAtMillis = null,
                                lastModifiedMillis = System.currentTimeMillis()
                            )
                            dao.updateReminder(updated)
                            if (newMillis > System.currentTimeMillis()) {
                                AlarmScheduler.scheduleReminder(context, updated)
                            }
                            ReminderWidgetProvider.notifyAllWidgets(context)
                        }
                    },
                    onDelete = {
                        scope.launch(Dispatchers.IO) {
                            val now = System.currentTimeMillis()
                            val updated = reminder.copy(
                                isDeleted = true,
                                deletedAtMillis = now,
                                lastModifiedMillis = now
                            )
                            dao.updateReminder(updated)
                            AlarmScheduler.cancelReminder(context, updated.id)
                            ReminderWidgetProvider.notifyAllWidgets(context)
                        }
                        currentScreen = AppScreen.HOME
                    },
                    onShare = {
                        val shareText = buildString {
                            append(reminder.title.ifBlank { "Reminder" })
                            reminder.triggerTimeMillis?.let { millis ->
                                val fmt = SimpleDateFormat("EEE, MMM d, yyyy h:mm a", Locale.getDefault())
                                append(" - ").append(fmt.format(Date(millis)))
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

    if (showImportDialog) {
        AlertDialog(
            onDismissRequest = { showImportDialog = false },
            title = { Text("Import ${importedCandidates.size} Reminders") },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val fmt = SimpleDateFormat("EEE, MMM d, yyyy h:mm a", Locale.getDefault())
                    importedCandidates.forEachIndexed { idx, item ->
                        val checked = idx in selectedImportIndices
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    selectedImportIndices = if (checked) {
                                        selectedImportIndices - idx
                                    } else {
                                        selectedImportIndices + idx
                                    }
                                }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = {
                                    selectedImportIndices = if (it) {
                                        selectedImportIndices + idx
                                    } else {
                                        selectedImportIndices - idx
                                    }
                                }
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(item.title, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                                item.triggerTimeMillis?.let { millis ->
                                    Text(fmt.format(Date(millis)), fontSize = 12.sp, color = AccentBlue)
                                }
                                if (item.repeatRule.unit != RepeatUnit.NONE) {
                                    Text(
                                        item.repeatRule.getSummaryText(item.triggerTimeMillis),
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
                        val chosen = importedCandidates.filterIndexed { idx, _ -> idx in selectedImportIndices }
                        scope.launch(Dispatchers.IO) {
                            val now = System.currentTimeMillis()
                            val targetCat = selectedCategoryId ?: (categories.firstOrNull()?.id ?: 1L)
                            chosen.forEach { item ->
                                val entity = ReminderEntity(
                                    title = item.title,
                                    triggerTimeMillis = item.triggerTimeMillis,
                                    categoryId = targetCat,
                                    alertStrength = AlertStrength.MEDIUM.name,
                                    repeatRuleJson = converters.repeatRuleToJson(item.repeatRule),
                                    createdAtMillis = now,
                                    lastModifiedMillis = now
                                )
                                val id = dao.insertReminder(entity)
                                val saved = entity.copy(id = id)
                                if (saved.triggerTimeMillis != null && saved.triggerTimeMillis > now) {
                                    AlarmScheduler.scheduleReminder(context, saved)
                                }
                            }
                            ReminderWidgetProvider.notifyAllWidgets(context)
                        }
                        showImportDialog = false
                        Toast.makeText(context, "Imported ${chosen.size} reminders", Toast.LENGTH_SHORT).show()
                    }
                ) {
                    Text("Import (${selectedImportIndices.size})", fontWeight = FontWeight.Bold, color = AccentBlue)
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
            onDismiss = {
                AlertPreferences.stopTestAlert()
                showSettingsDialog = false
            }
        )
    }

    if (showAboutDialog) {
        val aboutLines = listOf(
            "MyReminder v${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})",
            "Package: ${BuildConfig.APPLICATION_ID}",
            "",
            "Features:",
            "- Voice dictation & natural-language quick add",
            "- Multi-card screenshot OCR migration",
            "- Custom weekly, monthly & yearly repeat rules",
            "- Samsung Galaxy Watch 9 alert & DND support",
            "- Recycle Bin with configurable auto-cleanup",
            "- Home Screen widget with custom accent themes"
        ).joinToString(Character.toString(10.toChar()))

        AlertDialog(
            onDismissRequest = { showAboutDialog = false },
            title = { Text("About MyReminder") },
            text = { Text(aboutLines, fontSize = 14.sp) },
            confirmButton = {
                TextButton(onClick = { showAboutDialog = false }) {
                    Text("Close", fontWeight = FontWeight.Bold, color = AccentBlue)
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
    var vibIndex by remember { mutableIntStateOf(AlertPreferences.getVibrationIndex(context)) }
    var watchPulse by remember { mutableStateOf(AlertPreferences.isWatchPulseEnabled(context)) }
    var completedDays by remember { mutableIntStateOf(AlertPreferences.getCompletedRetentionDays(context)) }
    var recycleDays by remember { mutableIntStateOf(AlertPreferences.getRecycleRetentionDays(context)) }
    var widgetTheme by remember { mutableStateOf(WidgetColorTheme.fromKey(AlertPreferences.getWidgetThemeKey(context))) }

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

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            color = CardWhite,
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 560.dp)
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
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Ringtone", fontSize = 13.sp, color = TextSecondary)
                            Text(ringtoneTitle, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                        }
                        Icon(Icons.Outlined.MusicNote, contentDescription = null, tint = AccentBlue)
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Vibration Pattern", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                    AlertPreferences.VIBRATION_LABELS.forEachIndexed { index, label ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    vibIndex = index
                                    AlertPreferences.setVibrationIndex(context, index)
                                }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = vibIndex == index,
                                onClick = {
                                    vibIndex = index
                                    AlertPreferences.setVibrationIndex(context, index)
                                }
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(label, fontSize = 15.sp, color = TextPrimary)
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Remind Every 8 Seconds on Watch", fontSize = 15.sp, fontWeight = FontWeight.Medium, color = TextPrimary)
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

                OutlinedButton(
                    onClick = { AlertPreferences.playTestAlert(context) },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(Icons.Outlined.VolumeUp, contentDescription = null, tint = AccentBlue)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Test Ringtone & Vibration (3s)", color = AccentBlue)
                }

                HorizontalDivider(color = DividerGray)

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Widget Accent Color", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        WidgetColorTheme.entries.forEach { theme ->
                            val selected = theme == widgetTheme
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(Color(theme.headerColorInt))
                                    .border(
                                        width = if (selected) 3.dp else 0.dp,
                                        color = if (selected) TextPrimary else Color.Transparent,
                                        shape = CircleShape
                                    )
                                    .clickable {
                                        widgetTheme = theme
                                        AlertPreferences.setWidgetThemeKey(context, theme.key())
                                        ReminderWidgetProvider.notifyAllWidgets(context)
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                if (selected) {
                                    Icon(Icons.Default.Check, contentDescription = theme.label, tint = Color.White, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }

                HorizontalDivider(color = DividerGray)

                val retentionOptions = listOf(7 to "7d", 14 to "14d", 30 to "30d", 60 to "60d", 0 to "Never")

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Auto-Delete Completed After", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        retentionOptions.forEach { (days, label) ->
                            FilterChip(
                                selected = completedDays == days,
                                onClick = {
                                    completedDays = days
                                    AlertPreferences.setCompletedRetentionDays(context, days)
                                },
                                label = { Text(label, fontSize = 12.sp) }
                            )
                        }
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Auto-Delete Recycle Bin After", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        retentionOptions.forEach { (days, label) ->
                            FilterChip(
                                selected = recycleDays == days,
                                onClick = {
                                    recycleDays = days
                                    AlertPreferences.setRecycleRetentionDays(context, days)
                                },
                                label = { Text(label, fontSize = 12.sp) }
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(onClick = onDismiss) {
                        Text("Done", fontWeight = FontWeight.Bold, color = AccentBlue)
                    }
                }
            }
        }
    }
}
