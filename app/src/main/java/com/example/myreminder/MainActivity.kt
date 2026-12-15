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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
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
import java.util.*

val AccentBlue = Color(0xFF1A73E8)
var BgGray by mutableStateOf(Color(0xFFF5F6F8))
var CardWhite by mutableStateOf(Color(0xFFFFFFFF))
var TextPrimary by mutableStateOf(Color(0xFF1F1F1F))
var TextSecondary by mutableStateOf(Color(0xFF6E6E73))
var DividerGray by mutableStateOf(Color(0xFFE5E5EA))
var PastTimeOrange by mutableStateOf(Color(0xFFD93025))

enum class ScreenRoute {
    HOME,
    CREATE_EDIT,
    REPEAT,
    DETAIL
}

class MainActivity : ComponentActivity() {

    private var widgetActionState by mutableStateOf<String?>(null)
    private var widgetDetailIdState by mutableStateOf<Long?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleWidgetIntent(intent)

        setContent {
            val isDark = isSystemInDarkTheme()

            SideEffect {
                if (isDark) {
                    BgGray = Color(0xFF121212)
                    CardWhite = Color(0xFF1E1E1E)
                    TextPrimary = Color(0xFFF2F2F7)
                    TextSecondary = Color(0xFF98989D)
                    DividerGray = Color(0xFF2C2C2E)
                    PastTimeOrange = Color(0xFFFF6961)
                } else {
                    BgGray = Color(0xFFF5F6F8)
                    CardWhite = Color(0xFFFFFFFF)
                    TextPrimary = Color(0xFF1F1F1F)
                    TextSecondary = Color(0xFF6E6E73)
                    DividerGray = Color(0xFFE5E5EA)
                    PastTimeOrange = Color(0xFFD93025)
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
                    widgetAction = widgetActionState,
                    widgetDetailId = widgetDetailIdState,
                    onConsumeWidgetIntent = {
                        widgetActionState = null
                        widgetDetailIdState = null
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
        if (intent == null) return
        val action = intent.getStringExtra(ReminderWidgetProvider.EXTRA_WIDGET_ACTION)
        val detailId = intent.getLongExtra(ReminderWidgetProvider.EXTRA_REMINDER_ID, -1L)
        if (!action.isNullOrBlank()) {
            widgetActionState = action
            widgetDetailIdState = if (detailId > 0L) detailId else null
        }
    }
}

@Composable
fun MyReminderApp(
    widgetAction: String?,
    widgetDetailId: Long?,
    onConsumeWidgetIntent: () -> Unit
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

    var currentRoute by remember { mutableStateOf(ScreenRoute.HOME) }
    var previousRouteBeforeEdit by remember { mutableStateOf(ScreenRoute.HOME) }

    var selectedCategoryId by remember { mutableStateOf<Long?>(null) }
    var showCompleted by remember { mutableStateOf(false) }
    var showRecycle by remember { mutableStateOf(false) }

    var editingReminderId by remember { mutableStateOf<Long?>(null) }
    var detailReminderId by remember { mutableStateOf<Long?>(null) }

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

    var isImporting by remember { mutableStateOf(false) }
    var importedCandidates by remember { mutableStateOf<List<ImportedReminderCandidate>>(emptyList()) }
    var selectedCandidateIndices by remember { mutableStateOf<Set<Int>>(emptySet()) }
    var showImportDialog by remember { mutableStateOf(false) }

    var showSettingsDialog by remember { mutableStateOf(false) }
    var showAboutDialog by remember { mutableStateOf(false) }
    var showEmptyRecycleConfirm by remember { mutableStateOf(false) }
    var focusQuickAddTrigger by remember { mutableIntStateOf(0) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { }

    LaunchedEffect(Unit) {
        val perms = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                perms.add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            perms.add(Manifest.permission.RECORD_AUDIO)
        }
        if (perms.isNotEmpty()) {
            permissionLauncher.launch(perms.toTypedArray())
        }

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

    LaunchedEffect(widgetAction, widgetDetailId, activeReminders) {
        if (widgetAction == ReminderWidgetProvider.ACTION_QUICK_ADD) {
            currentRoute = ScreenRoute.HOME
            showCompleted = false
            showRecycle = false
            focusQuickAddTrigger += 1
            onConsumeWidgetIntent()
        } else if (widgetAction == ReminderWidgetProvider.ACTION_OPEN_DETAIL && widgetDetailId != null) {
            detailReminderId = widgetDetailId
            currentRoute = ScreenRoute.DETAIL
            onConsumeWidgetIntent()
        }
    }

    val voiceLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val spoken = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            if (!spoken.isNullOrBlank()) {
                val parsed = ReminderImporter.parseVoiceInput(spoken)
                editingReminderId = null
                previousRouteBeforeEdit = ScreenRoute.HOME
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
                currentRoute = ScreenRoute.CREATE_EDIT
            }
        }
    }

    val screenshotPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetMultipleContents()
    ) { uris: List<Uri> ->
        if (uris.isNotEmpty()) {
            isImporting = true
            scope.launch {
                val results = withContext(Dispatchers.IO) {
                    ReminderImporter.extractRemindersFromScreenshots(context, uris)
                }
                isImporting = false
                if (results.isEmpty()) {
                    Toast.makeText(context, "No reminders detected in screenshots", Toast.LENGTH_SHORT).show()
                } else {
                    importedCandidates = results
                    selectedCandidateIndices = results.indices.toSet()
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
                val ok = withContext(Dispatchers.IO) {
                    try {
                        val all = dao.getActiveRemindersSync()
                        val arr = JSONArray()
                        all.forEach { r ->
                            val o = JSONObject()
                            o.put("title", r.title)
                            o.put("triggerTimeMillis", r.triggerTimeMillis ?: JSONObject.NULL)
                            o.put("isAllDay", r.isAllDay)
                            o.put("placeName", r.placeName ?: "")
                            o.put("categoryId", r.categoryId)
                            o.put("alertStrength", r.alertStrength.name)
                            o.put("repeatRuleJson", r.repeatRuleJson)
                            o.put("checklistJson", r.checklistJson)
                            o.put("isStarred", r.isStarred)
                            arr.put(o)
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
                    if (ok) "Backup exported" else "Backup export failed",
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
                    try {
                        val raw = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                            ?: return@withContext 0
                        val arr = JSONArray(raw)
                        var added = 0
                        val defaultCatId = categories.firstOrNull()?.id ?: 1L
                        for (i in 0 until arr.length()) {
                            val o = arr.optJSONObject(i) ?: continue
                            val title = o.optString("title", "").trim()
                            if (title.isBlank()) continue
                            val trig = if (o.has("triggerTimeMillis") && !o.isNull("triggerTimeMillis")) {
                                o.optLong("triggerTimeMillis")
                            } else null
                            val entity = ReminderEntity(
                                title = title,
                                triggerTimeMillis = trig,
                                isAllDay = o.optBoolean("isAllDay", false),
                                placeName = o.optString("placeName", "").ifBlank { null },
                                categoryId = o.optLong("categoryId", defaultCatId),
                                alertStrength = AlertStrength.fromName(o.optString("alertStrength")),
                                repeatRuleJson = o.optString("repeatRuleJson", ""),
                                checklistJson = o.optString("checklistJson", ""),
                                isStarred = o.optBoolean("isStarred", false)
                            )
                            val newId = dao.insertReminder(entity)
                            val saved = entity.copy(id = newId)
                            if (saved.triggerTimeMillis != null && saved.triggerTimeMillis > System.currentTimeMillis()) {
                                AlarmScheduler.scheduleReminder(context, saved)
                            }
                            added++
                        }
                        ReminderWidgetProvider.notifyAllWidgets(context)
                        added
                    } catch (_: Exception) {
                        0
                    }
                }
                Toast.makeText(context, "Restored $count reminders", Toast.LENGTH_SHORT).show()
            }
        }
    }

    BackHandler(enabled = currentRoute != ScreenRoute.HOME) {
        currentRoute = when (currentRoute) {
            ScreenRoute.REPEAT -> ScreenRoute.CREATE_EDIT
            ScreenRoute.CREATE_EDIT -> previousRouteBeforeEdit
            ScreenRoute.DETAIL -> ScreenRoute.HOME
            ScreenRoute.HOME -> ScreenRoute.HOME
        }
    }

    when (currentRoute) {
        ScreenRoute.HOME -> {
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
                            AlarmScheduler.cancelReminder(context, reminder.id)
                        } else if (updated.triggerTimeMillis != null && updated.triggerTimeMillis > System.currentTimeMillis()) {
                            AlarmScheduler.scheduleReminder(context, updated)
                        }
                        ReminderWidgetProvider.notifyAllWidgets(context)
                    }
                },
                onOpenDetail = { reminder ->
                    detailReminderId = reminder.id
                    currentRoute = ScreenRoute.DETAIL
                },
                onMoveToRecycle = { reminder ->
                    scope.launch(Dispatchers.IO) {
                        val updated = reminder.copy(
                            isDeleted = true,
                            deletedAtMillis = System.currentTimeMillis(),
                            lastModifiedMillis = System.currentTimeMillis()
                        )
                        dao.updateReminder(updated)
                        AlarmScheduler.cancelReminder(context, reminder.id)
                        ReminderWidgetProvider.notifyAllWidgets(context)
                    }
                },
                onRestoreDeleted = { reminder ->
                    scope.launch(Dispatchers.IO) {
                        val updated = reminder.copy(
                            isDeleted = false,
                            deletedAtMillis = null,
                            lastModifiedMillis = System.currentTimeMillis()
                        )
                        dao.updateReminder(updated)
                        if (!updated.isCompleted && updated.triggerTimeMillis != null && updated.triggerTimeMillis > System.currentTimeMillis()) {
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
                    showEmptyRecycleConfirm = true
                },
                onQuickSave = { rawText, catId ->
                    val parsed = ReminderImporter.parseVoiceInput(rawText)
                    scope.launch(Dispatchers.IO) {
                        val entity = ReminderEntity(
                            title = parsed.title.ifBlank { rawText.trim() },
                            triggerTimeMillis = parsed.triggerTimeMillis,
                            categoryId = catId,
                            alertStrength = AlertStrength.MEDIUM,
                            repeatRuleJson = converters.repeatRuleToJson(parsed.repeatRule)
                        )
                        val newId = dao.insertReminder(entity)
                        val saved = entity.copy(id = newId)
                        if (saved.triggerTimeMillis != null && saved.triggerTimeMillis > System.currentTimeMillis()) {
                            AlarmScheduler.scheduleReminder(context, saved)
                        }
                        ReminderWidgetProvider.notifyAllWidgets(context)
                    }
                },
                onExpandToFullEditor = { text, startChecklist, startTime, _, imgUri, catId ->
                    editingReminderId = null
                    previousRouteBeforeEdit = ScreenRoute.HOME
                    draftTitle = text
                    draftChecklist = if (startChecklist) listOf(ChecklistItem(text = "")) else emptyList()
                    draftImageUri = imgUri
                    draftTriggerMillis = if (startTime) {
                        Calendar.getInstance().apply {
                            add(Calendar.HOUR_OF_DAY, 1)
                            set(Calendar.MINUTE, 0)
                            set(Calendar.SECOND, 0)
                        }.timeInMillis
                    } else null
                    draftIsAllDay = false
                    draftPlaceName = ""
                    draftCategoryId = catId
                    draftAlertStrength = AlertStrength.MEDIUM
                    draftRepeatRule = RepeatRule()
                    draftIsStarred = false
                    currentRoute = ScreenRoute.CREATE_EDIT
                },
                onVoiceInputClick = {
                    val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                        putExtra(RecognizerIntent.EXTRA_PROMPT, "Say your reminder and time...")
                    }
                    try {
                        voiceLauncher.launch(intent)
                    } catch (_: Exception) {
                        Toast.makeText(context, "Voice recognition unavailable on device", Toast.LENGTH_SHORT).show()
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
                    showSettingsDialog = true
                },
                onAboutClick = {
                    showAboutDialog = true
                }
            )
        }

        ScreenRoute.CREATE_EDIT -> {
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
                onOpenRepeatScreen = { currentRoute = ScreenRoute.REPEAT },
                onCancel = { currentRoute = previousRouteBeforeEdit },
                onSave = {
                    if (draftTitle.isBlank() && draftChecklist.none { it.text.isNotBlank() }) {
                        Toast.makeText(context, "Enter a reminder title", Toast.LENGTH_SHORT).show()
                    } else {
                        scope.launch(Dispatchers.IO) {
                            val cleanChecklist = draftChecklist.filter { it.text.isNotBlank() }
                            val existing = editingReminderId?.let { dao.getReminderById(it) }
                            val entity = ReminderEntity(
                                id = editingReminderId ?: 0L,
                                title = draftTitle.trim(),
                                checklistJson = converters.checklistToJson(cleanChecklist),
                                imageUri = draftImageUri,
                                triggerTimeMillis = draftTriggerMillis,
                                isAllDay = draftIsAllDay,
                                placeName = draftPlaceName.trim().ifBlank { null },
                                categoryId = draftCategoryId,
                                alertStrength = draftAlertStrength,
                                repeatRuleJson = converters.repeatRuleToJson(draftRepeatRule),
                                isStarred = draftIsStarred,
                                isCompleted = existing?.isCompleted ?: false,
                                completedAtMillis = existing?.completedAtMillis,
                                isDeleted = false,
                                deletedAtMillis = null,
                                createdAtMillis = existing?.createdAtMillis ?: System.currentTimeMillis(),
                                lastModifiedMillis = System.currentTimeMillis()
                            )
                            val savedId = dao.insertReminder(entity)
                            val saved = entity.copy(id = savedId)
                            if (!saved.isCompleted && saved.triggerTimeMillis != null && saved.triggerTimeMillis > System.currentTimeMillis()) {
                                AlarmScheduler.scheduleReminder(context, saved)
                            } else {
                                AlarmScheduler.cancelReminder(context, saved.id)
                            }
                            ReminderWidgetProvider.notifyAllWidgets(context)
                            withContext(Dispatchers.Main) {
                                currentRoute = ScreenRoute.HOME
                            }
                        }
                    }
                }
            )
        }

        ScreenRoute.REPEAT -> {
            RepeatScreen(
                initialRule = draftRepeatRule,
                baseTriggerMillis = draftTriggerMillis,
                onBack = { currentRoute = ScreenRoute.CREATE_EDIT },
                onSaveRule = { updatedRule ->
                    draftRepeatRule = updatedRule
                    currentRoute = ScreenRoute.CREATE_EDIT
                }
            )
        }

        ScreenRoute.DETAIL -> {
            val allKnown = activeReminders + completedReminders + deletedReminders
            val reminder = allKnown.firstOrNull { it.id == detailReminderId }
            if (reminder == null) {
                LaunchedEffect(Unit) { currentRoute = ScreenRoute.HOME }
            } else {
                val cat = categories.firstOrNull { it.id == reminder.categoryId }
                DetailScreen(
                    reminder = reminder,
                    category = cat,
                    converters = converters,
                    onBack = { currentRoute = ScreenRoute.HOME },
                    onEdit = {
                        editingReminderId = reminder.id
                        previousRouteBeforeEdit = ScreenRoute.DETAIL
                        draftTitle = reminder.title
                        draftChecklist = converters.jsonToChecklist(reminder.checklistJson)
                        draftImageUri = reminder.imageUri
                        draftTriggerMillis = reminder.triggerTimeMillis
                        draftIsAllDay = reminder.isAllDay
                        draftPlaceName = reminder.placeName ?: ""
                        draftCategoryId = reminder.categoryId
                        draftAlertStrength = reminder.alertStrength
                        draftRepeatRule = converters.jsonToRepeatRule(reminder.repeatRuleJson)
                        draftIsStarred = reminder.isStarred
                        currentRoute = ScreenRoute.CREATE_EDIT
                    },
                    onToggleComplete = {
                        scope.launch(Dispatchers.IO) {
                            val nowCompleted = !reminder.isCompleted
                            val updated = reminder.copy(
                                isCompleted = nowCompleted,
                                completedAtMillis = if (nowCompleted) System.currentTimeMillis() else null,
                                lastModifiedMillis = System.currentTimeMillis()
                            )
                            dao.updateReminder(updated)
                            if (nowCompleted) {
                                AlarmScheduler.cancelReminder(context, reminder.id)
                            } else if (updated.triggerTimeMillis != null && updated.triggerTimeMillis > System.currentTimeMillis()) {
                                AlarmScheduler.scheduleReminder(context, updated)
                            }
                            ReminderWidgetProvider.notifyAllWidgets(context)
                        }
                    },
                    onToggleChecklistItem = { itemId ->
                        scope.launch(Dispatchers.IO) {
                            val list = converters.jsonToChecklist(reminder.checklistJson)
                            val updatedList = list.map { item ->
                                if (item.id == itemId) item.copy(isChecked = !item.isChecked) else item
                            }
                            val updated = reminder.copy(
                                checklistJson = converters.checklistToJson(updatedList),
                                lastModifiedMillis = System.currentTimeMillis()
                            )
                            dao.updateReminder(updated)
                            ReminderWidgetProvider.notifyAllWidgets(context)
                        }
                    },
                    onRescheduleMillis = { newMillis ->
                        scope.launch(Dispatchers.IO) {
                            val updated = reminder.copy(
                                triggerTimeMillis = newMillis,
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
                            val updated = reminder.copy(
                                isDeleted = true,
                                deletedAtMillis = System.currentTimeMillis(),
                                lastModifiedMillis = System.currentTimeMillis()
                            )
                            dao.updateReminder(updated)
                            AlarmScheduler.cancelReminder(context, reminder.id)
                            ReminderWidgetProvider.notifyAllWidgets(context)
                            withContext(Dispatchers.Main) {
                                currentRoute = ScreenRoute.HOME
                            }
                        }
                    },
                    onShare = {
                        val shareText = buildString {
                            append(reminder.title)
                            reminder.triggerTimeMillis?.let { ms ->
                                val fmt = SimpleDateFormat("EEE, MMM d, yyyy h:mm a", Locale.getDefault())
                                append(" - ")
                                append(fmt.format(Date(ms)))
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
            title = { Text("Import Reminders (${selectedCandidateIndices.size} selected)") },
            text = {
                LazyColumn(modifier = Modifier.heightIn(max = 360.dp)) {
                    items(importedCandidates.size) { idx ->
                        val item = importedCandidates[idx]
                        val checked = selectedCandidateIndices.contains(idx)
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
                                .padding(vertical = 8.dp),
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
                                Text(item.title, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                                val timeText = item.triggerTimeMillis?.let { ms ->
                                    SimpleDateFormat("EEE, MMM d, yyyy h:mm a", Locale.getDefault()).format(Date(ms))
                                } ?: "No time"
                                Text(timeText, fontSize = 12.sp, color = AccentBlue)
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
                        val toSave = importedCandidates.filterIndexed { i, _ -> selectedCandidateIndices.contains(i) }
                        showImportDialog = false
                        scope.launch(Dispatchers.IO) {
                            val catId = selectedCategoryId ?: (categories.firstOrNull()?.id ?: 1L)
                            toSave.forEach { cand ->
                                val entity = ReminderEntity(
                                    title = cand.title,
                                    triggerTimeMillis = cand.triggerTimeMillis,
                                    categoryId = catId,
                                    alertStrength = AlertStrength.MEDIUM,
                                    repeatRuleJson = converters.repeatRuleToJson(cand.repeatRule)
                                )
                                val newId = dao.insertReminder(entity)
                                val saved = entity.copy(id = newId)
                                if (saved.triggerTimeMillis != null && saved.triggerTimeMillis > System.currentTimeMillis()) {
                                    AlarmScheduler.scheduleReminder(context, saved)
                                }
                            }
                            ReminderWidgetProvider.notifyAllWidgets(context)
                            withContext(Dispatchers.Main) {
                                Toast.makeText(context, "Imported ${toSave.size} reminders", Toast.LENGTH_SHORT).show()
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

    if (showSettingsDialog) {
        SettingsAndSoundDialog(
            onDismiss = { showSettingsDialog = false }
        )
    }

    if (showAboutDialog) {
        val aboutBody = listOf(
            "Version: ${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})",
            "Package: ${BuildConfig.APPLICATION_ID}",
            "",
            "Features:",
            "- Strong, Medium & Light alerts with DND respect",
            "- Samsung Galaxy Watch 9 compatible notifications",
            "- Custom ringtone & vibration selector",
            "- Voice notes & screenshot OCR migration",
            "- Recycle Bin with auto-cleanup retention",
            "- Home Screen Widget & System Dark/Light theme"
        ).joinToString(Character.toString(10.toChar()))

        AlertDialog(
            onDismissRequest = { showAboutDialog = false },
            title = { Text("About MyReminder") },
            text = { Text(aboutBody, fontSize = 14.sp) },
            confirmButton = {
                TextButton(onClick = { showAboutDialog = false }) {
                    Text("OK", color = AccentBlue, fontWeight = FontWeight.Bold)
                }
            }
        )
    }

    if (showEmptyRecycleConfirm) {
        AlertDialog(
            onDismissRequest = { showEmptyRecycleConfirm = false },
            title = { Text("Empty Recycle?") },
            text = { Text("Permanently delete all reminders in Recycle? This cannot be undone.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showEmptyRecycleConfirm = false
                        scope.launch(Dispatchers.IO) {
                            dao.emptyRecycleBin()
                            ReminderWidgetProvider.notifyAllWidgets(context)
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
}

@Composable
private fun SettingsAndSoundDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    var ringtoneTitle by remember { mutableStateOf(AlertPreferences.getRingtoneTitle(context)) }
    var vibIndex by remember { mutableIntStateOf(AlertPreferences.getVibrationIndex(context)) }
    var watchPulse by remember { mutableStateOf(AlertPreferences.isWatchPulseEnabled(context)) }
    var completedDays by remember { mutableIntStateOf(AlertPreferences.getCompletedRetentionDays(context)) }
    var recycleDays by remember { mutableIntStateOf(AlertPreferences.getRecycleRetentionDays(context)) }
    var selectedThemeKey by remember { mutableStateOf(AlertPreferences.getWidgetThemeKey(context)) }

    val ringtonePickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val uri: Uri? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                result.data?.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri::class.java)
            } else {
                @Suppress("DEPRECATION")
                result.data?.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
            }
            AlertPreferences.setRingtoneUri(context, uri)
            ringtoneTitle = AlertPreferences.getRingtoneTitle(context)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            AlertPreferences.stopTestAlert()
        }
    }

    val retentionOptions = listOf(7 to "7d", 14 to "14d", 30 to "30d", 90 to "90d", 0 to "Never")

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
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("Alarm Ringtone", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                Surface(
                    color = BgGray,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            val intent = Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
                                putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALARM)
                                putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
                                putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, true)
                                putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, AlertPreferences.getRingtoneUri(context))
                            }
                            ringtonePickerLauncher.launch(intent)
                        }
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(ringtoneTitle, fontSize = 14.sp, modifier = Modifier.weight(1f))
                        Icon(Icons.Default.ChevronRight, contentDescription = null, tint = TextSecondary)
                    }
                }

                Text("Vibration Pattern", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                AlertPreferences.VIBRATION_LABELS.forEachIndexed { idx, label ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                vibIndex = idx
                                AlertPreferences.setVibrationIndex(context, idx)
                            }
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = vibIndex == idx,
                            onClick = {
                                vibIndex = idx
                                AlertPreferences.setVibrationIndex(context, idx)
                            }
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(label, fontSize = 14.sp)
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

                OutlinedButton(
                    onClick = { AlertPreferences.playTestAlert(context) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.VolumeUp, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Test Ringtone & Vibration (3s)")
                }

                HorizontalDivider(color = DividerGray)

                Text("Widget Accent Color", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    WidgetColorTheme.entries.forEach { theme ->
                        val isSelected = theme.key() == selectedThemeKey
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(Color(theme.headerColorInt))
                                .border(
                                    width = if (isSelected) 3.dp else 0.dp,
                                    color = if (isSelected) TextPrimary else Color.Transparent,
                                    shape = CircleShape
                                )
                                .clickable {
                                    selectedThemeKey = theme.key()
                                    AlertPreferences.setWidgetThemeKey(context, theme.key())
                                    ReminderWidgetProvider.notifyAllWidgets(context)
                                }
                        )
                    }
                }

                HorizontalDivider(color = DividerGray)

                Text("Auto-Delete Completed After", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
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

                Text("Auto-Delete Recycle After", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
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
