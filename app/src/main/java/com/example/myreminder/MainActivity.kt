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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.util.Calendar
import java.util.Locale

var BgGray by mutableStateOf(Color(0xFFF4F6F9))
var CardWhite by mutableStateOf(Color(0xFFFFFFFF))
var TextPrimary by mutableStateOf(Color(0xFF1A1C1E))
var TextSecondary by mutableStateOf(Color(0xFF5F6368))
var DividerGray by mutableStateOf(Color(0xFFE0E3E7))
var PastTimeOrange by mutableStateOf(Color(0xFFE65100))
val AccentBlue = Color(0xFF1976D2)

private val LightColors = lightColorScheme(
    primary = Color(0xFF1976D2),
    onPrimary = Color.White,
    secondary = Color(0xFF00796B),
    background = Color(0xFFF4F6F9),
    surface = Color(0xFFFFFFFF),
    onBackground = Color(0xFF1A1C1E),
    onSurface = Color(0xFF1A1C1E)
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF64B5F6),
    onPrimary = Color(0xFF003258),
    secondary = Color(0xFF4DB6AC),
    background = Color(0xFF121316),
    surface = Color(0xFF1E2025),
    onBackground = Color(0xFFE3E5E8),
    onSurface = Color(0xFFE3E5E8)
)

enum class AppScreen {
    HOME,
    CREATE_EDIT,
    DETAIL,
    REPEAT
}

class MainActivity : ComponentActivity() {
    private val widgetActionState = mutableStateOf<String?>(null)
    private val widgetReminderIdState = mutableStateOf<Long?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleWidgetIntent(intent)

        setContent {
            val isDark = isSystemInDarkTheme()
            LaunchedEffect(isDark) {
                if (isDark) {
                    BgGray = Color(0xFF121316)
                    CardWhite = Color(0xFF1E2025)
                    TextPrimary = Color(0xFFE3E5E8)
                    TextSecondary = Color(0xFF9AA0A6)
                    DividerGray = Color(0xFF2E3138)
                    PastTimeOrange = Color(0xFFFFB74D)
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

            MaterialTheme(colorScheme = if (isDark) DarkColors else LightColors) {
                Surface(modifier = Modifier.fillMaxSize(), color = BgGray) {
                    MyReminderApp(
                        widgetAction = widgetActionState.value,
                        widgetReminderId = widgetReminderIdState.value,
                        onConsumeWidgetIntent = {
                            widgetActionState.value = null
                            widgetReminderIdState.value = null
                        }
                    )
                }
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
        widgetActionState.value = action
        val id = intent.getLongExtra(ReminderWidgetProvider.EXTRA_REMINDER_ID, -1L)
        widgetReminderIdState.value = if (id > 0L) id else null
    }
}

@Composable
fun MyReminderApp(
    widgetAction: String?,
    widgetReminderId: Long?,
    onConsumeWidgetIntent: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val gson = remember { Gson() }
    val db = remember { ReminderDatabase.getInstance(context) }
    val dao = remember { db.reminderDao() }

    val activeReminders by dao.getActiveReminders().collectAsState(initial = emptyList())
    val completedReminders by dao.getCompletedReminders().collectAsState(initial = emptyList())
    val deletedReminders by dao.getDeletedReminders().collectAsState(initial = emptyList())
    val customCategories by dao.getAllCategories().collectAsState(initial = emptyList())

    var currentScreen by remember { mutableStateOf(AppScreen.HOME) }
    var previousScreenBeforeEdit by remember { mutableStateOf(AppScreen.HOME) }
    var selectedCategory by remember { mutableStateOf("All") }
    var searchQuery by remember { mutableStateOf("") }
    var selectedReminder by remember { mutableStateOf<ReminderEntity?>(null) }
    var focusQuickAddTrigger by remember { mutableIntStateOf(0) }

    var draft by remember { mutableStateOf(ReminderDraft()) }

    var showSettingsDialog by remember { mutableStateOf(false) }
    var showAboutDialog by remember { mutableStateOf(false) }
    var importedCandidates by remember { mutableStateOf<List<ImportedReminderCandidate>>(emptyList()) }
    var showImportDialog by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                (context as? Activity)?.requestPermissions(
                    arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                    1001
                )
            }
        }
        val now = System.currentTimeMillis()
        val completedDays = AlertPreferences.getCompletedRetentionDays(context)
        if (completedDays > 0) {
            dao.purgeOldCompletedReminders(now - completedDays * 86_400_000L)
        }
        val recycleDays = AlertPreferences.getRecycleRetentionDays(context)
        if (recycleDays > 0) {
            dao.purgeOldDeletedReminders(now - recycleDays * 86_400_000L)
        }
    }

    LaunchedEffect(widgetAction, widgetReminderId, activeReminders) {
        when (widgetAction) {
            ReminderWidgetProvider.ACTION_QUICK_ADD -> {
                currentScreen = AppScreen.HOME
                selectedCategory = "All"
                focusQuickAddTrigger++
                onConsumeWidgetIntent()
            }
            ReminderWidgetProvider.ACTION_OPEN_DETAIL -> {
                val target = activeReminders.firstOrNull { it.id == widgetReminderId }
                if (target != null) {
                    selectedReminder = target
                    currentScreen = AppScreen.DETAIL
                    onConsumeWidgetIntent()
                }
            }
        }
    }

    fun loadReminderIntoDraft(reminder: ReminderEntity) {
        val cal = Calendar.getInstance().apply {
            timeInMillis = reminder.triggerAtMillis ?: (System.currentTimeMillis() + 3_600_000L)
        }
        val parsedRepeat = reminder.repeatRuleJson?.let {
            runCatching { gson.fromJson(it, RepeatRule::class.java) }.getOrNull()
        }
        val parsedChecklist = reminder.checklistJson?.let {
            runCatching {
                val type = object : TypeToken<List<ChecklistItem>>() {}.type
                gson.fromJson<List<ChecklistItem>>(it, type)
            }.getOrNull()
        } ?: emptyList()

        draft = ReminderDraft(
            id = reminder.id,
            title = reminder.title,
            hasDateTime = reminder.triggerAtMillis != null,
            year = cal.get(Calendar.YEAR),
            month = cal.get(Calendar.MONTH),
            dayOfMonth = cal.get(Calendar.DAY_OF_MONTH),
            hourOfDay = cal.get(Calendar.HOUR_OF_DAY),
            minute = cal.get(Calendar.MINUTE),
            repeatRule = parsedRepeat,
            category = reminder.category,
            alertStrength = AlertStrength.fromName(reminder.alertStrength),
            notes = reminder.notes,
            checklist = parsedChecklist,
            imageUri = reminder.imageUri,
            isFlagged = reminder.isFlagged
        )
    }

    fun saveDraftReminder(d: ReminderDraft) {
        scope.launch {
            val triggerMillis = if (d.hasDateTime) {
                Calendar.getInstance().apply {
                    set(Calendar.YEAR, d.year)
                    set(Calendar.MONTH, d.month)
                    set(Calendar.DAY_OF_MONTH, d.dayOfMonth)
                    set(Calendar.HOUR_OF_DAY, d.hourOfDay)
                    set(Calendar.MINUTE, d.minute)
                    set(Calendar.SECOND, 0)
                    set(Calendar.MILLISECOND, 0)
                }.timeInMillis
            } else {
                null
            }

            val repeatJson = d.repeatRule?.let { gson.toJson(it) }
            val checklistJson = if (d.checklist.isNotEmpty()) gson.toJson(d.checklist) else null

            val entity = ReminderEntity(
                id = d.id ?: 0L,
                title = d.title.trim(),
                notes = d.notes.trim(),
                category = d.category.ifBlank { "My reminders" },
                triggerAtMillis = triggerMillis,
                repeatRuleJson = repeatJson,
                alertStrength = d.alertStrength.name,
                isCompleted = false,
                completedAtMillis = null,
                isDeleted = false,
                deletedAtMillis = null,
                isFlagged = d.isFlagged,
                checklistJson = checklistJson,
                imageUri = d.imageUri,
                createdAtMillis = System.currentTimeMillis()
            )

            val savedId = dao.upsertReminder(entity)
            val finalEntity = entity.copy(id = if (entity.id == 0L) savedId else entity.id)
            AlarmScheduler.scheduleReminder(context, finalEntity)
            ReminderWidgetProvider.notifyAllWidgets(context)
            selectedReminder = finalEntity
            currentScreen = if (previousScreenBeforeEdit == AppScreen.DETAIL) AppScreen.DETAIL else AppScreen.HOME
        }
    }

    val voiceLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val spoken = result.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()
                ?.trim()
                .orEmpty()
            if (spoken.isNotBlank()) {
                val parsed = ReminderImporter.parseVoiceInput(spoken)
                val cal = Calendar.getInstance().apply {
                    timeInMillis = parsed.triggerAtMillis ?: (System.currentTimeMillis() + 3_600_000L)
                }
                previousScreenBeforeEdit = AppScreen.HOME
                draft = ReminderDraft(
                    title = parsed.title,
                    hasDateTime = parsed.triggerAtMillis != null,
                    year = cal.get(Calendar.YEAR),
                    month = cal.get(Calendar.MONTH),
                    dayOfMonth = cal.get(Calendar.DAY_OF_MONTH),
                    hourOfDay = cal.get(Calendar.HOUR_OF_DAY),
                    minute = cal.get(Calendar.MINUTE),
                    category = if (selectedCategory in listOf("All", "Today", "Scheduled", "Flagged", "Completed", "Recycle")) {
                        "My reminders"
                    } else {
                        selectedCategory
                    },
                    alertStrength = AlertStrength.STRONG
                )
                currentScreen = AppScreen.CREATE_EDIT
            }
        }
    }

    val screenshotPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetMultipleContents()
    ) { uris: List<Uri> ->
        if (uris.isNotEmpty()) {
            scope.launch {
                Toast.makeText(context, "Scanning ${uris.size} screenshot(s)...", Toast.LENGTH_SHORT).show()
                val results = ReminderImporter.extractRemindersFromScreenshots(context, uris)
                if (results.isEmpty()) {
                    Toast.makeText(context, "No reminders detected in selected images.", Toast.LENGTH_LONG).show()
                } else {
                    importedCandidates = results
                    showImportDialog = true
                }
            }
        }
    }

    val exportBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val allItems = activeReminders + completedReminders + deletedReminders
                val json = gson.toJson(allItems)
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        OutputStreamWriter(out).use { it.write(json) }
                    }
                }
                Toast.makeText(context, "Exported ${allItems.size} reminders.", Toast.LENGTH_SHORT).show()
            }
        }
    }

    val restoreBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val restoredCount = withContext(Dispatchers.IO) {
                    val text = context.contentResolver.openInputStream(uri)?.use { input ->
                        InputStreamReader(input).readText()
                    }.orEmpty()
                    val type = object : TypeToken<List<ReminderEntity>>() {}.type
                    val items: List<ReminderEntity> = runCatching {
                        gson.fromJson<List<ReminderEntity>>(text, type)
                    }.getOrNull() ?: emptyList()

                    items.forEach { item ->
                        val clean = item.copy(id = 0L)
                        val newId = dao.upsertReminder(clean)
                        if (!clean.isCompleted && !clean.isDeleted) {
                            AlarmScheduler.scheduleReminder(context, clean.copy(id = newId))
                        }
                    }
                    items.size
                }
                ReminderWidgetProvider.notifyAllWidgets(context)
                Toast.makeText(context, "Restored $restoredCount reminders.", Toast.LENGTH_SHORT).show()
            }
        }
    }

    BackHandler(enabled = currentScreen != AppScreen.HOME) {
        when (currentScreen) {
            AppScreen.REPEAT -> currentScreen = AppScreen.CREATE_EDIT
            AppScreen.CREATE_EDIT -> currentScreen = previousScreenBeforeEdit
            AppScreen.DETAIL -> currentScreen = AppScreen.HOME
            AppScreen.HOME -> Unit
        }
    }

    when (currentScreen) {
        AppScreen.HOME -> {
            HomeScreen(
                activeReminders = activeReminders,
                completedReminders = completedReminders,
                deletedReminders = deletedReminders,
                customCategories = customCategories,
                selectedCategory = selectedCategory,
                onSelectCategory = { selectedCategory = it },
                searchQuery = searchQuery,
                onSearchQueryChange = { searchQuery = it },
                focusQuickAddTrigger = focusQuickAddTrigger,
                onToggleComplete = { reminder ->
                    scope.launch {
                        val nowCompleted = !reminder.isCompleted
                        val updated = reminder.copy(
                            isCompleted = nowCompleted,
                            completedAtMillis = if (nowCompleted) System.currentTimeMillis() else null
                        )
                        dao.upsertReminder(updated)
                        if (nowCompleted) {
                            AlarmScheduler.cancelReminder(context, reminder.id)
                        } else {
                            AlarmScheduler.scheduleReminder(context, updated)
                        }
                        ReminderWidgetProvider.notifyAllWidgets(context)
                    }
                },
                onToggleFlag = { reminder ->
                    scope.launch {
                        dao.upsertReminder(reminder.copy(isFlagged = !reminder.isFlagged))
                    }
                },
                onOpenDetail = { reminder ->
                    selectedReminder = reminder
                    currentScreen = AppScreen.DETAIL
                },
                onQuickAdd = { rawText, category ->
                    scope.launch {
                        val parsed = ReminderImporter.parseVoiceInput(rawText)
                        val entity = ReminderEntity(
                            title = parsed.title.ifBlank { rawText.trim() },
                            category = category,
                            triggerAtMillis = parsed.triggerAtMillis,
                            alertStrength = AlertStrength.STRONG.name
                        )
                        val id = dao.upsertReminder(entity)
                        AlarmScheduler.scheduleReminder(context, entity.copy(id = id))
                        ReminderWidgetProvider.notifyAllWidgets(context)
                    }
                },
                onOpenFullCreate = { initialTitle, category ->
                    previousScreenBeforeEdit = AppScreen.HOME
                    val cal = Calendar.getInstance().apply { add(Calendar.HOUR_OF_DAY, 1) }
                    draft = ReminderDraft(
                        title = initialTitle,
                        hasDateTime = false,
                        year = cal.get(Calendar.YEAR),
                        month = cal.get(Calendar.MONTH),
                        dayOfMonth = cal.get(Calendar.DAY_OF_MONTH),
                        hourOfDay = cal.get(Calendar.HOUR_OF_DAY),
                        minute = 0,
                        category = category,
                        alertStrength = AlertStrength.STRONG
                    )
                    currentScreen = AppScreen.CREATE_EDIT
                },
                onAddCategory = { name ->
                    scope.launch {
                        dao.insertCategory(CategoryEntity(name = name))
                    }
                },
                onStartVoiceNote = {
                    val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                        putExtra(
                            RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                            RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                        )
                        putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
                        putExtra(RecognizerIntent.EXTRA_PROMPT, "Speak your reminder...")
                    }
                    runCatching { voiceLauncher.launch(intent) }.onFailure {
                        Toast.makeText(context, "Speech recognition not available on this device.", Toast.LENGTH_SHORT).show()
                    }
                },
                onOpenScreenshotImport = {
                    screenshotPickerLauncher.launch("image/*")
                },
                onExportBackup = {
                    exportBackupLauncher.launch("myreminder_backup.json")
                },
                onRestoreBackup = {
                    restoreBackupLauncher.launch(arrayOf("application/json", "*/*"))
                },
                onOpenSettings = { showSettingsDialog = true },
                onOpenAbout = { showAboutDialog = true },
                onMoveToRecycle = { reminder ->
                    scope.launch {
                        AlarmScheduler.cancelReminder(context, reminder.id)
                        dao.upsertReminder(
                            reminder.copy(
                                isDeleted = true,
                                deletedAtMillis = System.currentTimeMillis()
                            )
                        )
                        ReminderWidgetProvider.notifyAllWidgets(context)
                        Toast.makeText(context, "Moved to Recycle", Toast.LENGTH_SHORT).show()
                    }
                },
                onRestoreDeleted = { reminder ->
                    scope.launch {
                        val restored = reminder.copy(
                            isDeleted = false,
                            deletedAtMillis = null
                        )
                        dao.upsertReminder(restored)
                        if (!restored.isCompleted) {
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
                        Toast.makeText(context, "Permanently deleted", Toast.LENGTH_SHORT).show()
                    }
                },
                onEmptyRecycleBinClick = {
                    scope.launch {
                        deletedReminders.forEach { AlarmScheduler.cancelReminder(context, it.id) }
                        dao.emptyRecycleBin()
                        ReminderWidgetProvider.notifyAllWidgets(context)
                        Toast.makeText(context, "Recycle bin emptied", Toast.LENGTH_SHORT).show()
                    }
                }
            )
        }

        AppScreen.CREATE_EDIT -> {
            CreateEditScreen(
                draft = draft,
                onDraftChange = { draft = it },
                customCategories = customCategories,
                onAddCategory = { name ->
                    scope.launch { dao.insertCategory(CategoryEntity(name = name)) }
                },
                onOpenRepeat = {
                    currentScreen = AppScreen.REPEAT
                },
                onSave = {
                    saveDraftReminder(draft)
                },
                onCancel = {
                    currentScreen = previousScreenBeforeEdit
                }
            )
        }

        AppScreen.REPEAT -> {
            RepeatScreen(
                currentRule = draft.repeatRule,
                year = draft.year,
                month = draft.month,
                dayOfMonth = draft.dayOfMonth,
                onDone = { newRule ->
                    draft = draft.copy(repeatRule = newRule)
                    currentScreen = AppScreen.CREATE_EDIT
                },
                onBack = {
                    currentScreen = AppScreen.CREATE_EDIT
                }
            )
        }

        AppScreen.DETAIL -> {
            val current = selectedReminder
            if (current == null) {
                currentScreen = AppScreen.HOME
            } else {
                val liveReminder = (activeReminders + completedReminders + deletedReminders)
                    .firstOrNull { it.id == current.id } ?: current

                DetailScreen(
                    reminder = liveReminder,
                    onBack = { currentScreen = AppScreen.HOME },
                    onEdit = {
                        previousScreenBeforeEdit = AppScreen.DETAIL
                        loadReminderIntoDraft(liveReminder)
                        currentScreen = AppScreen.CREATE_EDIT
                    },
                    onToggleComplete = {
                        scope.launch {
                            val nowCompleted = !liveReminder.isCompleted
                            val updated = liveReminder.copy(
                                isCompleted = nowCompleted,
                                completedAtMillis = if (nowCompleted) System.currentTimeMillis() else null
                            )
                            dao.upsertReminder(updated)
                            selectedReminder = updated
                            if (nowCompleted) {
                                AlarmScheduler.cancelReminder(context, updated.id)
                            } else {
                                AlarmScheduler.scheduleReminder(context, updated)
                            }
                            ReminderWidgetProvider.notifyAllWidgets(context)
                        }
                    },
                    onToggleFlag = {
                        scope.launch {
                            val updated = liveReminder.copy(isFlagged = !liveReminder.isFlagged)
                            dao.upsertReminder(updated)
                            selectedReminder = updated
                        }
                    },
                    onDelete = {
                        scope.launch {
                            AlarmScheduler.cancelReminder(context, liveReminder.id)
                            dao.upsertReminder(
                                liveReminder.copy(
                                    isDeleted = true,
                                    deletedAtMillis = System.currentTimeMillis()
                                )
                            )
                            ReminderWidgetProvider.notifyAllWidgets(context)
                            selectedReminder = null
                            currentScreen = AppScreen.HOME
                            Toast.makeText(context, "Moved to Recycle", Toast.LENGTH_SHORT).show()
                        }
                    },
                    onReschedule = { newTriggerMillis ->
                        scope.launch {
                            val updated = liveReminder.copy(
                                triggerAtMillis = newTriggerMillis,
                                isCompleted = false,
                                completedAtMillis = null
                            )
                            dao.upsertReminder(updated)
                            selectedReminder = updated
                            AlarmScheduler.scheduleReminder(context, updated)
                            ReminderWidgetProvider.notifyAllWidgets(context)
                            Toast.makeText(context, "Reminder rescheduled", Toast.LENGTH_SHORT).show()
                        }
                    }
                )
            }
        }
    }

    if (showImportDialog) {
        ScreenshotImportDialog(
            candidates = importedCandidates,
            onDismiss = { showImportDialog = false },
            onImportSelected = { selected ->
                scope.launch {
                    selected.forEach { item ->
                        val repeatJson = item.repeatRule?.let { gson.toJson(it) }
                        val entity = ReminderEntity(
                            title = item.title,
                            category = "My reminders",
                            triggerAtMillis = item.triggerAtMillis,
                            repeatRuleJson = repeatJson,
                            alertStrength = AlertStrength.STRONG.name
                        )
                        val newId = dao.upsertReminder(entity)
                        AlarmScheduler.scheduleReminder(context, entity.copy(id = newId))
                    }
                    ReminderWidgetProvider.notifyAllWidgets(context)
                    showImportDialog = false
                    Toast.makeText(context, "Imported ${selected.size} reminder(s).", Toast.LENGTH_SHORT).show()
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
        val aboutText = listOf(
            "Version: ${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})",
            "Package: ${context.packageName}",
            "",
            "Features:",
            "• Custom daily, weekly, monthly & yearly repeat rules",
            "• Ringtone, vibration & Galaxy Watch 9 continuous alerts",
            "• Do Not Disturb & system Dark/Light mode support",
            "• Voice dictation & screenshot OCR import",
            "• Recycle bin with configurable auto-cleanup & JSON backup",
            "• Home Screen widget with + Quick Add & custom colors"
        ).joinToString(Character.toString(10.toChar()))

        AlertDialog(
            onDismissRequest = { showAboutDialog = false },
            title = { Text("About MyReminder", fontWeight = FontWeight.Bold) },
            text = { Text(aboutText, style = MaterialTheme.typography.bodyMedium) },
            confirmButton = {
                TextButton(onClick = { showAboutDialog = false }) {
                    Text("Close")
                }
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SettingsAndSoundDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    var ringtoneTitle by remember { mutableStateOf(AlertPreferences.getRingtoneTitle(context)) }
    var selectedVibration by remember { mutableIntStateOf(AlertPreferences.getVibrationIndex(context)) }
    var watchPulseEnabled by remember { mutableStateOf(AlertPreferences.isWatchPulseEnabled(context)) }
    var completedDays by remember { mutableIntStateOf(AlertPreferences.getCompletedRetentionDays(context)) }
    var recycleDays by remember { mutableIntStateOf(AlertPreferences.getRecycleRetentionDays(context)) }
    var selectedThemeKey by remember { mutableStateOf(AlertPreferences.getWidgetThemeKey(context)) }
    var isTesting by remember { mutableStateOf(false) }

    val ringtonePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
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

    LaunchedEffect(isTesting) {
        if (isTesting) {
            AlertPreferences.startAlertEffects(context)
            delay(3500L)
            AlertPreferences.stopAlertEffects()
            isTesting = false
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            AlertPreferences.stopAlertEffects()
        }
    }

    val retentionOptions = listOf(7, 14, 30, 60, 90, 0)

    AlertDialog(
        onDismissRequest = {
            AlertPreferences.stopAlertEffects()
            onDismiss()
        },
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.NotificationsActive, contentDescription = null, tint = AccentBlue)
                Spacer(Modifier.width(8.dp))
                Text("Settings & Sound", fontWeight = FontWeight.Bold)
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("Alert Ringtone", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleSmall)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = ringtoneTitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedButton(onClick = {
                        val currentUri = AlertPreferences.getRingtoneUri(context)
                        val intent = Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
                            putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALL)
                            putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, "Select Reminder Ringtone")
                            putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
                            putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, true)
                            putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, currentUri)
                        }
                        ringtonePickerLauncher.launch(intent)
                    }) {
                        Text("Change")
                    }
                }

                HorizontalDivider()

                Text("Vibration Pattern", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleSmall)
                AlertPreferences.VIBRATION_LABELS.forEachIndexed { index, label ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                selectedVibration = index
                                AlertPreferences.setVibrationIndex(context, index)
                            }
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = selectedVibration == index,
                            onClick = {
                                selectedVibration = index
                                AlertPreferences.setVibrationIndex(context, index)
                            }
                        )
                        Text(label, style = MaterialTheme.typography.bodyMedium)
                    }
                }

                Button(
                    onClick = {
                        if (isTesting) {
                            AlertPreferences.stopAlertEffects()
                            isTesting = false
                        } else {
                            isTesting = true
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        imageVector = if (isTesting) Icons.Default.Stop else Icons.Default.PlayArrow,
                        contentDescription = null
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(if (isTesting) "Stop Preview" else "Test Sound & Vibration")
                }

                HorizontalDivider()

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Remind Every 8s on Watch", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleSmall)
                        Text(
                            "Re-alerts Galaxy Watch every 8 seconds until dismissed",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }
                    Switch(
                        checked = watchPulseEnabled,
                        onCheckedChange = {
                            watchPulseEnabled = it
                            AlertPreferences.setWatchPulseEnabled(context, it)
                        }
                    )
                }

                HorizontalDivider()

                Text("Widget Accent Color", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleSmall)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    WidgetColorTheme.entries.forEach { theme ->
                        val isSelected = selectedThemeKey == theme.key()
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(Color(theme.headerColorInt))
                                .border(
                                    width = if (isSelected) 3.dp else 1.dp,
                                    color = if (isSelected) TextPrimary else DividerGray,
                                    shape = CircleShape
                                )
                                .clickable {
                                    selectedThemeKey = theme.key()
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

                HorizontalDivider()

                Text("Auto-Delete Completed Reminders", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    retentionOptions.forEach { days ->
                        FilterChip(
                            selected = completedDays == days,
                            onClick = {
                                completedDays = days
                                AlertPreferences.setCompletedRetentionDays(context, days)
                            },
                            label = { Text(if (days == 0) "Never" else "${days}d") }
                        )
                    }
                }

                Text("Auto-Delete Recycle Bin Items", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    retentionOptions.forEach { days ->
                        FilterChip(
                            selected = recycleDays == days,
                            onClick = {
                                recycleDays = days
                                AlertPreferences.setRecycleRetentionDays(context, days)
                            },
                            label = { Text(if (days == 0) "Never" else "${days}d") }
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                AlertPreferences.stopAlertEffects()
                onDismiss()
            }) {
                Text("Done")
            }
        }
    )
}

@Composable
private fun ScreenshotImportDialog(
    candidates: List<ImportedReminderCandidate>,
    onDismiss: () -> Unit,
    onImportSelected: (List<ImportedReminderCandidate>) -> Unit
) {
    var selectedIndices by remember(candidates) {
        mutableStateOf(candidates.indices.toSet())
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text("Import Reminders (${selectedIndices.size}/${candidates.size})", fontWeight = FontWeight.Bold)
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                candidates.forEachIndexed { index, candidate ->
                    val checked = index in selectedIndices
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable {
                                selectedIndices = if (checked) {
                                    selectedIndices - index
                                } else {
                                    selectedIndices + index
                                }
                            }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        androidx.compose.material3.Checkbox(
                            checked = checked,
                            onCheckedChange = { isChecked ->
                                selectedIndices = if (isChecked) {
                                    selectedIndices + index
                                } else {
                                    selectedIndices - index
                                }
                            }
                        )
                        Spacer(Modifier.width(6.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(candidate.title, fontWeight = FontWeight.Medium)
                            val sub = buildString {
                                if (candidate.triggerAtMillis != null) {
                                    append(formatDateTimeDisplay(candidate.triggerAtMillis))
                                } else {
                                    append("No date/time")
                                }
                                candidate.repeatRule?.let {
                                    append(" • ")
                                    append(it.getSummaryText())
                                }
                            }
                            Text(sub, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val chosen = candidates.filterIndexed { idx, _ -> idx in selectedIndices }
                    onImportSelected(chosen)
                },
                enabled = selectedIndices.isNotEmpty()
            ) {
                Text("Import (${selectedIndices.size})")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}
