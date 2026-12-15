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
import android.provider.Settings
import android.speech.RecognizerIntent
import android.widget.Toast
import androidx.activity.ComponentActivity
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
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.NotificationsActive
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
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.*

val AccentBlue = Color(0xFF3E68E6)
var BgGray by mutableStateOf(Color(0xFFF2F3F7))
var CardWhite by mutableStateOf(Color(0xFFFFFFFF))
var TextPrimary by mutableStateOf(Color(0xFF191C24))
var TextSecondary by mutableStateOf(Color(0xFF6B7280))
var DividerGray by mutableStateOf(Color(0xFFE5E7EB))
var PastTimeOrange by mutableStateOf(Color(0xFFE65100))

private enum class AppScreen {
    HOME,
    CREATE_EDIT,
    REPEAT,
    DETAIL
}

class MainActivity : ComponentActivity() {

    private var widgetActionState by mutableStateOf<String?>(null)
    private var widgetReminderIdState by mutableStateOf(-1L)
    private var widgetTriggerCounter by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleWidgetIntent(intent)

        lifecycleScope.launch(Dispatchers.IO) {
            val db = ReminderDatabase.getInstance(applicationContext)
            db.ensureDefaultCategories()
            runRetentionCleanup(applicationContext, db.reminderDao())
        }

        setContent {
            val darkTheme = isSystemInDarkTheme()
            SideEffect {
                enableEdgeToEdge()
                if (darkTheme) {
                    BgGray = Color(0xFF10131A)
                    CardWhite = Color(0xFF1B202C)
                    TextPrimary = Color(0xFFF3F4F6)
                    TextSecondary = Color(0xFF9CA3AF)
                    DividerGray = Color(0xFF2B3242)
                    PastTimeOrange = Color(0xFFFF8A65)
                } else {
                    BgGray = Color(0xFFF2F3F7)
                    CardWhite = Color(0xFFFFFFFF)
                    TextPrimary = Color(0xFF191C24)
                    TextSecondary = Color(0xFF6B7280)
                    DividerGray = Color(0xFFE5E7EB)
                    PastTimeOrange = Color(0xFFE65100)
                }
            }

            val colorScheme = if (darkTheme) {
                darkColorScheme(
                    primary = AccentBlue,
                    background = Color(0xFF10131A),
                    surface = Color(0xFF1B202C),
                    onPrimary = Color.White,
                    onBackground = Color(0xFFF3F4F6),
                    onSurface = Color(0xFFF3F4F6)
                )
            } else {
                lightColorScheme(
                    primary = AccentBlue,
                    background = Color(0xFFF2F3F7),
                    surface = Color(0xFFFFFFFF),
                    onPrimary = Color.White,
                    onBackground = Color(0xFF191C24),
                    onSurface = Color(0xFF191C24)
                )
            }

            MaterialTheme(colorScheme = colorScheme) {
                MyReminderApp(
                    widgetAction = widgetActionState,
                    widgetReminderId = widgetReminderIdState,
                    widgetTriggerCounter = widgetTriggerCounter,
                    onConsumeWidgetAction = {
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
        if (intent == null) return
        val action = intent.getStringExtra(ReminderWidgetProvider.EXTRA_WIDGET_ACTION)
        val reminderId = intent.getLongExtra(ReminderWidgetProvider.EXTRA_REMINDER_ID, -1L)
        if (action != null || reminderId > 0L) {
            widgetActionState = action
            widgetReminderIdState = reminderId
            widgetTriggerCounter++
        }
    }
}

private suspend fun runRetentionCleanup(context: Context, dao: ReminderDao) {
    val now = System.currentTimeMillis()
    val completedDays = AlertPreferences.getCompletedRetentionDays(context)
    if (completedDays > 0) {
        val cutoff = now - completedDays * 86_400_000L
        dao.purgeOldCompletedReminders(cutoff)
    }
    val recycleDays = AlertPreferences.getRecycleRetentionDays(context)
    if (recycleDays > 0) {
        val cutoff = now - recycleDays * 86_400_000L
        dao.purgeOldDeletedReminders(cutoff)
    }
}

@Composable
private fun MyReminderApp(
    widgetAction: String?,
    widgetReminderId: Long,
    widgetTriggerCounter: Int,
    onConsumeWidgetAction: () -> Unit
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
    var previousScreenBeforeEdit by remember { mutableStateOf(AppScreen.HOME) }
    var selectedCategoryId by remember { mutableStateOf<Long?>(null) }
    var showCompleted by remember { mutableStateOf(false) }
    var showRecycle by remember { mutableStateOf(false) }
    var focusQuickAddTrigger by remember { mutableIntStateOf(0) }

    var editingReminderId by remember { mutableStateOf<Long?>(null) }
    var draftTitle by remember { mutableStateOf("") }
    var draftChecklist by remember { mutableStateOf<List<ChecklistItem>>(emptyList()) }
    var draftImageUri by remember { mutableStateOf<String?>(null) }
    var draftTriggerMillis by remember { mutableStateOf<Long?>(null) }
    var draftIsAllDay by remember { mutableStateOf(false) }
    var draftPlaceName by remember { mutableStateOf("") }
    var draftCategoryId by remember { mutableStateOf(1L) }
    var draftAlertStrength by remember { mutableStateOf(AlertStrength.STRONG) }
    var draftRepeatRule by remember { mutableStateOf(RepeatRule()) }
    var draftIsStarred by remember { mutableStateOf(false) }

    var detailReminderId by remember { mutableStateOf<Long?>(null) }

    var showSettingsDialog by remember { mutableStateOf(false) }
    var showAboutDialog by remember { mutableStateOf(false) }
    var showEmptyRecycleDialog by remember { mutableStateOf(false) }
    var isImporting by remember { mutableStateOf(false) }
    var importedCandidates by remember { mutableStateOf<List<ImportedReminderCandidate>>(emptyList()) }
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
    }

    LaunchedEffect(widgetTriggerCounter) {
        if (widgetTriggerCounter > 0) {
            when (widgetAction) {
                ReminderWidgetProvider.ACTION_QUICK_ADD -> {
                    selectedCategoryId = null
                    showCompleted = false
                    showRecycle = false
                    currentScreen = AppScreen.HOME
                    focusQuickAddTrigger++
                    onConsumeWidgetAction()
                }
                ReminderWidgetProvider.ACTION_OPEN_DETAIL -> {
                    if (widgetReminderId > 0L) {
                        detailReminderId = widgetReminderId
                        currentScreen = AppScreen.DETAIL
                    }
                    onConsumeWidgetAction()
                }
            }
        }
    }

    fun openEditorForNew(
        initialTitle: String = "",
        openChecklist: Boolean = false,
        openTime: Boolean = false,
        openPlace: Boolean = false,
        initialImageUri: String? = null,
        categoryId: Long = 1L
    ) {
        previousScreenBeforeEdit = AppScreen.HOME
        editingReminderId = null
        draftTitle = initialTitle
        draftChecklist = if (openChecklist) listOf(ChecklistItem(text = "")) else emptyList()
        draftImageUri = initialImageUri
        draftTriggerMillis = if (openTime) {
            Calendar.getInstance().apply {
                add(Calendar.HOUR_OF_DAY, 1)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
            }.timeInMillis
        } else null
        draftIsAllDay = false
        draftPlaceName = if (openPlace) " " else ""
        draftCategoryId = categoryId
        draftAlertStrength = AlertStrength.STRONG
        draftRepeatRule = RepeatRule()
        draftIsStarred = false
        currentScreen = AppScreen.CREATE_EDIT
    }

    fun openEditorForExisting(reminder: ReminderEntity, fromScreen: AppScreen) {
        previousScreenBeforeEdit = fromScreen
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

    val voiceLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val matches = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
            val spoken = matches?.firstOrNull()?.trim().orEmpty()
            if (spoken.isNotEmpty()) {
                val parsed = ReminderImporter.parseVoiceInput(spoken)
                val defaultCat = selectedCategoryId ?: (categories.firstOrNull()?.id ?: 1L)
                scope.launch(Dispatchers.IO) {
                    val now = System.currentTimeMillis()
                    val entity = ReminderEntity(
                        title = parsed.title,
                        triggerTimeMillis = parsed.triggerTimeMillis,
                        categoryId = defaultCat,
                        alertStrength = AlertStrength.STRONG.name,
                        repeatRuleJson = converters.repeatRuleToJson(parsed.repeatRule),
                        createdAtMillis = now,
                        lastModifiedMillis = now
                    )
                    val newId = dao.insertReminder(entity)
                    val saved = entity.copy(id = newId)
                    if (saved.triggerTimeMillis != null) {
                        AlarmScheduler.scheduleReminder(context, saved)
                    }
                    ReminderWidgetProvider.notifyAllWidgets(context)
                    withContext(Dispatchers.Main) {
                        Toast.makeText(context, "Added: ${parsed.title}", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }

    val screenshotPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetMultipleContents()
    ) { uris: List<Uri> ->
        if (uris.isNotEmpty()) {
            isImporting = true
            scope.launch {
                val extracted = ReminderImporter.extractRemindersFromScreenshots(context, uris)
                isImporting = false
                if (extracted.isEmpty()) {
                    Toast.makeText(context, "No reminders detected in selected images", Toast.LENGTH_SHORT).show()
                } else {
                    importedCandidates = extracted
                    showImportDialog = true
                }
            }
        }
    }

    val exportBackupLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch(Dispatchers.IO) {
                try {
                    val all = activeReminders + completedReminders + deletedReminders
                    val array = JSONArray()
                    all.forEach { r ->
                        val obj = JSONObject().apply {
                            put("title", r.title)
                            put("checklistJson", r.checklistJson)
                            put("imageUri", r.imageUri ?: "")
                            put("triggerTimeMillis", r.triggerTimeMillis ?: -1L)
                            put("isAllDay", r.isAllDay)
                            put("placeName", r.placeName ?: "")
                            put("categoryId", r.categoryId)
                            put("alertStrength", r.alertStrength)
                            put("repeatRuleJson", r.repeatRuleJson)
                            put("isStarred", r.isStarred)
                            put("isCompleted", r.isCompleted)
                            put("completedAtMillis", r.completedAtMillis ?: -1L)
                            put("isDeleted", r.isDeleted)
                            put("deletedAtMillis", r.deletedAtMillis ?: -1L)
                            put("createdAtMillis", r.createdAtMillis)
                        }
                        array.put(obj)
                    }
                    val root = JSONObject().apply {
                        put("app", "MyReminder")
                        put("version", BuildConfig.VERSION_NAME)
                        put("exportedAtMillis", System.currentTimeMillis())
                        put("reminders", array)
                    }
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(root.toString(2).toByteArray(Charsets.UTF_8))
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

    val restoreBackupLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch(Dispatchers.IO) {
                try {
                    val text = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }.orEmpty()
                    val root = JSONObject(text)
                    val array = root.optJSONArray("reminders") ?: JSONArray()
                    val now = System.currentTimeMillis()
                    var count = 0
                    for (i in 0 until array.length()) {
                        val obj = array.getJSONObject(i)
                        val trig = obj.optLong("triggerTimeMillis", -1L).takeIf { it > 0L }
                        val compAt = obj.optLong("completedAtMillis", -1L).takeIf { it > 0L }
                        val delAt = obj.optLong("deletedAtMillis", -1L).takeIf { it > 0L }
                        val entity = ReminderEntity(
                            title = obj.optString("title", ""),
                            checklistJson = obj.optString("checklistJson", "[]"),
                            imageUri = obj.optString("imageUri", "").takeIf { it.isNotBlank() },
                            triggerTimeMillis = trig,
                            isAllDay = obj.optBoolean("isAllDay", false),
                            placeName = obj.optString("placeName", "").takeIf { it.isNotBlank() },
                            categoryId = obj.optLong("categoryId", 1L),
                            alertStrength = obj.optString("alertStrength", AlertStrength.STRONG.name),
                            repeatRuleJson = obj.optString("repeatRuleJson", "{}"),
                            isStarred = obj.optBoolean("isStarred", false),
                            isCompleted = obj.optBoolean("isCompleted", false),
                            completedAtMillis = compAt,
                            isDeleted = obj.optBoolean("isDeleted", false),
                            deletedAtMillis = delAt,
                            createdAtMillis = obj.optLong("createdAtMillis", now),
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

    BackHandler(enabled = currentScreen != AppScreen.HOME) {
        currentScreen = when (currentScreen) {
            AppScreen.REPEAT -> AppScreen.CREATE_EDIT
            AppScreen.CREATE_EDIT -> previousScreenBeforeEdit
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
                        val palette = listOf(0xFF3E68E6, 0xFF2E7D32, 0xFFE65100, 0xFF6A1B9A, 0xFF00838F)
                        val color = palette[categories.size % palette.size]
                        dao.insertCategory(CategoryEntity(name = name.trim(), colorHex = color))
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
                        dao.deleteById(reminder.id)
                        ReminderWidgetProvider.notifyAllWidgets(context)
                    }
                },
                onEmptyRecycleBinClick = {
                    showEmptyRecycleDialog = true
                },
                onQuickSave = { rawText, catId ->
                    val parsed = ReminderImporter.parseVoiceInput(rawText)
                    scope.launch(Dispatchers.IO) {
                        val now = System.currentTimeMillis()
                        val entity = ReminderEntity(
                            title = parsed.title,
                            triggerTimeMillis = parsed.triggerTimeMillis,
                            categoryId = catId,
                            alertStrength = AlertStrength.STRONG.name,
                            repeatRuleJson = converters.repeatRuleToJson(parsed.repeatRule),
                            createdAtMillis = now,
                            lastModifiedMillis = now
                        )
                        val newId = dao.insertReminder(entity)
                        val saved = entity.copy(id = newId)
                        if (saved.triggerTimeMillis != null) {
                            AlarmScheduler.scheduleReminder(context, saved)
                        }
                        ReminderWidgetProvider.notifyAllWidgets(context)
                    }
                },
                onExpandToFullEditor = { text, openChecklist, openTime, openPlace, imgUri, catId ->
                    openEditorForNew(text, openChecklist, openTime, openPlace, imgUri, catId)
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
                    screenshotPickerLauncher.launch("image/*")
                },
                onExportBackupClick = {
                    val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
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
                onCancel = { currentScreen = previousScreenBeforeEdit },
                onSave = {
                    val cleanedChecklist = draftChecklist.filter { it.text.isNotBlank() }
                    val finalTitle = draftTitle.trim().ifEmpty {
                        if (cleanedChecklist.isNotEmpty()) "Checklist" else "Reminder"
                    }
                    scope.launch(Dispatchers.IO) {
                        val now = System.currentTimeMillis()
                        val existing = editingReminderId?.let { dao.getReminderById(it) }
                        val entity = ReminderEntity(
                            id = existing?.id ?: 0L,
                            title = finalTitle,
                            checklistJson = converters.checklistToJson(cleanedChecklist),
                            imageUri = draftImageUri,
                            triggerTimeMillis = draftTriggerMillis,
                            isAllDay = draftIsAllDay,
                            placeName = draftPlaceName.trim().takeIf { it.isNotEmpty() },
                            categoryId = draftCategoryId,
                            alertStrength = draftAlertStrength.name,
                            repeatRuleJson = converters.repeatRuleToJson(draftRepeatRule),
                            isStarred = draftIsStarred,
                            isCompleted = existing?.isCompleted ?: false,
                            completedAtMillis = existing?.completedAtMillis,
                            isDeleted = false,
                            deletedAtMillis = null,
                            createdAtMillis = existing?.createdAtMillis ?: now,
                            lastModifiedMillis = now
                        )
                        val savedId = if (existing == null) {
                            dao.insertReminder(entity)
                        } else {
                            dao.updateReminder(entity)
                            existing.id
                        }
                        val saved = entity.copy(id = savedId)
                        if (!saved.isCompleted && saved.triggerTimeMillis != null) {
                            AlarmScheduler.scheduleReminder(context, saved)
                        } else {
                            AlarmScheduler.cancelReminder(context, saved.id)
                        }
                        ReminderWidgetProvider.notifyAllWidgets(context)
                        withContext(Dispatchers.Main) {
                            currentScreen = previousScreenBeforeEdit
                        }
                    }
                }
            )
        }

        AppScreen.REPEAT -> {
            RepeatScreen(
                baseTriggerMillis = draftTriggerMillis ?: System.currentTimeMillis(),
                initialRule = draftRepeatRule,
                onBack = { currentScreen = AppScreen.CREATE_EDIT },
                onDone = { updatedRule ->
                    draftRepeatRule = updatedRule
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
                    onEdit = { openEditorForExisting(reminder, AppScreen.DETAIL) },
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
                            val list = converters.jsonToChecklist(reminder.checklistJson)
                            val updatedList = list.mapIndexed { idx, item ->
                                if (idx == index) item.copy(isChecked = !item.isChecked) else item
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
                            val now = System.currentTimeMillis()
                            val updated = reminder.copy(
                                triggerTimeMillis = newMillis,
                                isAllDay = false,
                                isCompleted = false,
                                completedAtMillis = null,
                                lastModifiedMillis = now
                            )
                            dao.updateReminder(updated)
                            AlarmScheduler.scheduleReminder(context, updated)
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
                            withContext(Dispatchers.Main) {
                                currentScreen = AppScreen.HOME
                            }
                        }
                    },
                    onShare = {
                        val shareIntent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_SUBJECT, reminder.title)
                            putExtra(Intent.EXTRA_TEXT, reminder.title)
                        }
                        context.startActivity(Intent.createChooser(shareIntent, "Share reminder"))
                    }
                )
            }
        }
    }

    if (showSettingsDialog) {
        SettingsAndSoundDialog(
            onDismiss = {
                AlertPreferences.stopTestAlert()
                showSettingsDialog = false
            },
            onRetentionChanged = {
                scope.launch(Dispatchers.IO) {
                    runRetentionCleanup(context, dao)
                }
            }
        )
    }

    if (showAboutDialog) {
        val features = listOf(
            "Version: ${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})",
            "Package: ${BuildConfig.APPLICATION_ID}",
            "• Automatic System Dark & Light mode",
            "• Galaxy Watch 9 alerts & Do Not Disturb respect",
            "• Custom ringtone, vibration & 8s watch pulse toggle",
            "• Custom repeat rules (weekly, monthly, yearly & duration)",
            "• Swipe-left & press-and-hold Recycle bin with auto-delete",
            "• Voice dictation, Screenshot OCR import & JSON backup",
            "• Home screen widget with custom accent colors & Quick Add"
        ).joinToString(Character.toString(10.toChar()))

        AlertDialog(
            onDismissRequest = { showAboutDialog = false },
            title = { Text("About MyReminder") },
            text = { Text(features, fontSize = 14.sp, lineHeight = 20.sp) },
            confirmButton = {
                TextButton(onClick = { showAboutDialog = false }) {
                    Text("Close", color = AccentBlue, fontWeight = FontWeight.Bold)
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
                        scope.launch(Dispatchers.IO) {
                            dao.emptyRecycleBin()
                        }
                        showEmptyRecycleDialog = false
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

    if (showImportDialog) {
        val selectedIndices = remember(importedCandidates) {
            mutableStateListOf<Int>().apply { addAll(importedCandidates.indices) }
        }
        AlertDialog(
            onDismissRequest = { showImportDialog = false },
            title = { Text("Import ${selectedIndices.size} Reminders") },
            text = {
                LazyColumn(modifier = Modifier.heightIn(max = 360.dp)) {
                    items(importedCandidates.indices.toList()) { idx ->
                        val item = importedCandidates[idx]
                        val checked = idx in selectedIndices
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    if (checked) selectedIndices.remove(idx) else selectedIndices.add(idx)
                                }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = {
                                    if (checked) selectedIndices.remove(idx) else selectedIndices.add(idx)
                                }
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(item.title, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                                item.triggerTimeMillis?.let { millis ->
                                    val fmt = SimpleDateFormat("EEE, MMM d, yyyy h:mm a", Locale.getDefault())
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
                        val toImport = selectedIndices.sorted().map { importedCandidates[it] }
                        val defaultCat = selectedCategoryId ?: (categories.firstOrNull()?.id ?: 1L)
                        scope.launch(Dispatchers.IO) {
                            val now = System.currentTimeMillis()
                            toImport.forEach { item ->
                                val entity = ReminderEntity(
                                    title = item.title,
                                    triggerTimeMillis = item.triggerTimeMillis,
                                    categoryId = defaultCat,
                                    alertStrength = AlertStrength.STRONG.name,
                                    repeatRuleJson = converters.repeatRuleToJson(item.repeatRule),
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
                            withContext(Dispatchers.Main) {
                                showImportDialog = false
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
}

@Composable
private fun SettingsAndSoundDialog(
    onDismiss: () -> Unit,
    onRetentionChanged: () -> Unit
) {
    val context = LocalContext.current
    var ringtoneTitle by remember { mutableStateOf(AlertPreferences.getRingtoneTitle(context)) }
    var selectedVibIdx by remember { mutableIntStateOf(AlertPreferences.getVibrationIndex(context)) }
    var watchPulse by remember { mutableStateOf(AlertPreferences.isWatchPulseEnabled(context)) }
    var completedDays by remember { mutableIntStateOf(AlertPreferences.getCompletedRetentionDays(context)) }
    var recycleDays by remember { mutableIntStateOf(AlertPreferences.getRecycleRetentionDays(context)) }
    var widgetThemeKey by remember { mutableStateOf(AlertPreferences.getWidgetThemeKey(context)) }
    var isTesting by remember { mutableStateOf(false) }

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

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Settings & sound") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Column {
                    Text("Alarm ringtone", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    Spacer(modifier = Modifier.height(6.dp))
                    OutlinedButton(
                        onClick = {
                            val currentUri = AlertPreferences.getRingtoneUri(context)
                            val intent = Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
                                putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALARM)
                                putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, "Select Reminder Ringtone")
                                putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, currentUri)
                                putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, true)
                                putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
                            }
                            ringtonePickerLauncher.launch(intent)
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Outlined.NotificationsActive, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(ringtoneTitle, maxLines = 1)
                    }
                }

                Column {
                    Text("Vibration pattern", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    Spacer(modifier = Modifier.height(4.dp))
                    AlertPreferences.VIBRATION_LABELS.forEachIndexed { idx, label ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    selectedVibIdx = idx
                                    AlertPreferences.setVibrationIndex(context, idx)
                                }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = selectedVibIdx == idx,
                                onClick = {
                                    selectedVibIdx = idx
                                    AlertPreferences.setVibrationIndex(context, idx)
                                }
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(label, fontSize = 14.sp)
                        }
                    }
                }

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
                        checked = watchPulse,
                        onCheckedChange = {
                            watchPulse = it
                            AlertPreferences.setWatchPulseEnabled(context, it)
                        }
                    )
                }

                Button(
                    onClick = {
                        if (isTesting) {
                            AlertPreferences.stopTestAlert()
                            isTesting = false
                        } else {
                            AlertPreferences.playTestAlert(context)
                            isTesting = true
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (isTesting) "Stop sound & vibration test" else "Test ringtone & vibration")
                }

                HorizontalDivider(color = DividerGray)

                Column {
                    Text("Widget accent color", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    Spacer(modifier = Modifier.height(8.dp))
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
                }

                HorizontalDivider(color = DividerGray)

                val dayOptions = listOf(7, 14, 30, 60, 90, 0)
                Column {
                    Text("Auto-delete Completed reminders", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        dayOptions.forEach { days ->
                            val label = if (days == 0) "Never" else "${days}d"
                            FilterChip(
                                selected = completedDays == days,
                                onClick = {
                                    completedDays = days
                                    AlertPreferences.setCompletedRetentionDays(context, days)
                                    onRetentionChanged()
                                },
                                label = { Text(label, fontSize = 12.sp) }
                            )
                        }
                    }
                }

                Column {
                    Text("Auto-delete Recycle items", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        dayOptions.forEach { days ->
                            val label = if (days == 0) "Never" else "${days}d"
                            FilterChip(
                                selected = recycleDays == days,
                                onClick = {
                                    recycleDays = days
                                    AlertPreferences.setRecycleRetentionDays(context, days)
                                    onRetentionChanged()
                                },
                                label = { Text(label, fontSize = 12.sp) }
                            )
                        }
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

class FullScreenAlertActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }
        val reminderId = intent.getLongExtra(AlarmScheduler.EXTRA_REMINDER_ID, -1L)
        val title = intent.getStringExtra(AlarmScheduler.EXTRA_TITLE) ?: "Reminder"
        val place = intent.getStringExtra(AlarmScheduler.EXTRA_PLACE).orEmpty()

        AlertPreferences.playTestAlert(this)

        setContent {
            MaterialTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = Color(0xFF10131A)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Text("MyReminder", color = AccentBlue, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(modifier = Modifier.height(16.dp))
                        Text(title, color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Bold)
                        if (place.isNotBlank()) {
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(place, color = Color(0xFF9CA3AF), fontSize = 16.sp)
                        }
                        Spacer(modifier = Modifier.height(48.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            OutlinedButton(
                                onClick = {
                                    AlertPreferences.stopTestAlert()
                                    val snoozeIntent = Intent(this@FullScreenAlertActivity, AlarmReceiver::class.java).apply {
                                        action = AlarmScheduler.ACTION_SNOOZE
                                        putExtra(AlarmScheduler.EXTRA_REMINDER_ID, reminderId)
                                        putExtra(AlarmScheduler.EXTRA_TITLE, title)
                                    }
                                    sendBroadcast(snoozeIntent)
                                    finish()
                                },
                                modifier = Modifier.weight(1f).height(54.dp)
                            ) {
                                Text("Snooze 10m", color = Color.White, fontSize = 16.sp)
                            }
                            Button(
                                onClick = {
                                    AlertPreferences.stopTestAlert()
                                    val dismissIntent = Intent(this@FullScreenAlertActivity, AlarmReceiver::class.java).apply {
                                        action = AlarmScheduler.ACTION_DISMISS
                                        putExtra(AlarmScheduler.EXTRA_REMINDER_ID, reminderId)
                                    }
                                    sendBroadcast(dismissIntent)
                                    finish()
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = AccentBlue),
                                modifier = Modifier.weight(1f).height(54.dp)
                            ) {
                                Text("Dismiss", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onDestroy() {
        AlertPreferences.stopTestAlert()
        super.onDestroy()
    }
}
