package com.example.myreminder

import android.Manifest
import android.app.Activity
import android.app.RingtoneManager
import android.content.Intent
import android.content.pm.PackageManager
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
import androidx.compose.material.icons.outlined.Vibration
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
import androidx.lifecycle.lifecycleScope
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
var TextSecondary by mutableStateOf(Color(0xFF6B7280))
var DividerGray by mutableStateOf(Color(0xFFE5E7EB))
var PastTimeOrange by mutableStateOf(Color(0xFFD93025))

private enum class AppScreen {
    HOME,
    CREATE_EDIT,
    REPEAT,
    DETAIL
}

class MainActivity : ComponentActivity() {

    private var widgetActionState by mutableStateOf<String?>(null)
    private var widgetReminderIdState by mutableStateOf<Long?>(null)
    private var widgetEventNonce by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        handleWidgetIntent(intent)

        val db = ReminderDatabase.getDatabase(applicationContext)
        val dao = db.reminderDao()
        val converters = Converters()

        lifecycleScope.launch(Dispatchers.IO) {
            if (dao.getCategoryCount() == 0) {
                dao.insertCategory(CategoryEntity(id = 1L, name = "My reminders", colorHex = 0xFFFF9800, iconType = "BELL", isShared = false))
                dao.insertCategory(CategoryEntity(id = 2L, name = "Personal", colorHex = 0xFF1A73E8, iconType = "BELL", isShared = false))
                dao.insertCategory(CategoryEntity(id = 3L, name = "Work", colorHex = 0xFF43A047, iconType = "CHECK", isShared = false))
                dao.insertCategory(CategoryEntity(id = 4L, name = "Shopping", colorHex = 0xFF8E24AA, iconType = "CHECK", isShared = false))
            }

            val now = System.currentTimeMillis()
            val completedDays = AlertPreferences.getCompletedRetentionDays(applicationContext)
            if (completedDays > 0) {
                dao.purgeOldCompletedReminders(now - completedDays * 86_400_000L)
            }
            val recycleDays = AlertPreferences.getRecycleRetentionDays(applicationContext)
            if (recycleDays > 0) {
                dao.purgeOldDeletedReminders(now - recycleDays * 86_400_000L)
            }
        }

        setContent {
            val isDark = isSystemInDarkTheme()

            LaunchedEffect(isDark) {
                if (isDark) {
                    BgGray = Color(0xFF121316)
                    CardWhite = Color(0xFF1E2025)
                    TextPrimary = Color(0xFFF1F3F4)
                    TextSecondary = Color(0xFF9AA0A6)
                    DividerGray = Color(0xFF2E3138)
                    PastTimeOrange = Color(0xFFF28B82)
                    enableEdgeToEdge(
                        statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
                        navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                    )
                } else {
                    BgGray = Color(0xFFF5F6F8)
                    CardWhite = Color(0xFFFFFFFF)
                    TextPrimary = Color(0xFF1F1F1F)
                    TextSecondary = Color(0xFF6B7280)
                    DividerGray = Color(0xFFE5E7EB)
                    PastTimeOrange = Color(0xFFD93025)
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
                    primary = Color(0xFF8AB4F8),
                    background = Color(0xFF121316),
                    surface = Color(0xFF1E2025),
                    onPrimary = Color(0xFF062E6F),
                    onBackground = Color(0xFFF1F3F4),
                    onSurface = Color(0xFFF1F3F4)
                )
            } else {
                lightColorScheme(
                    primary = AccentBlue,
                    background = Color(0xFFF5F6F8),
                    surface = Color(0xFFFFFFFF),
                    onPrimary = Color.White,
                    onBackground = Color(0xFF1F1F1F),
                    onSurface = Color(0xFF1F1F1F)
                )
            }

            MaterialTheme(colorScheme = colorScheme) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = BgGray
                ) {
                    MyReminderRoot(
                        dao = dao,
                        converters = converters,
                        widgetAction = widgetActionState,
                        widgetReminderId = widgetReminderIdState,
                        widgetEventNonce = widgetEventNonce,
                        onConsumeWidgetEvent = {
                            widgetActionState = null
                            widgetReminderIdState = null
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
        if (intent == null) return
        val action = intent.getStringExtra(ReminderWidgetProvider.EXTRA_WIDGET_ACTION) ?: return
        val remId = intent.getLongExtra(ReminderWidgetProvider.EXTRA_REMINDER_ID, -1L).takeIf { it > 0L }
        widgetActionState = action
        widgetReminderIdState = remId
        widgetEventNonce += 1
    }
}

@Composable
private fun MyReminderRoot(
    dao: ReminderDao,
    converters: Converters,
    widgetAction: String?,
    widgetReminderId: Long?,
    widgetEventNonce: Int,
    onConsumeWidgetEvent: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val activeReminders by dao.getActiveReminders().collectAsState(initial = emptyList())
    val completedReminders by dao.getCompletedReminders().collectAsState(initial = emptyList())
    val deletedReminders by dao.getDeletedReminders().collectAsState(initial = emptyList())
    val categories by dao.getAllCategories().collectAsState(initial = emptyList())

    var currentScreen by remember { mutableStateOf(AppScreen.HOME) }
    var selectedCategoryId by remember { mutableStateOf<Long?>(null) }
    var showCompleted by remember { mutableStateOf(false) }
    var showRecycle by remember { mutableStateOf(false) }
    var focusQuickAddTrigger by remember { mutableIntStateOf(0) }

    var activeDetailId by remember { mutableStateOf<Long?>(null) }
    var editingReminderId by remember { mutableStateOf<Long?>(null) }
    var cameFromDetail by remember { mutableStateOf(false) }

    var draftTitle by remember { mutableStateOf("") }
    var draftChecklist by remember { mutableStateOf<List<ChecklistItem>>(emptyList()) }
    var draftImageUri by remember { mutableStateOf<String?>(null) }
    var draftTriggerMillis by remember { mutableStateOf<Long?>(null) }
    var draftIsAllDay by remember { mutableStateOf(false) }
    var draftPlaceName by remember { mutableStateOf("") }
    var draftCategoryId by remember { mutableLongStateOf(1L) }
    var draftAlertStrength by remember { mutableStateOf(AlertStrength.STRONG) }
    var draftRepeatRule by remember { mutableStateOf(RepeatRule()) }
    var draftIsStarred by remember { mutableStateOf(false) }

    var isImporting by remember { mutableStateOf(false) }
    var importedCandidates by remember { mutableStateOf<List<ImportedReminder>>(emptyList()) }
    var showImportDialog by remember { mutableStateOf(false) }

    var showSettingsDialog by remember { mutableStateOf(false) }
    var showAboutDialog by remember { mutableStateOf(false) }
    var showEmptyRecycleConfirm by remember { mutableStateOf(false) }

    var ringtoneTitle by remember { mutableStateOf(AlertPreferences.getRingtoneTitle(context)) }
    var vibrationIndex by remember { mutableIntStateOf(AlertPreferences.getVibrationIndex(context)) }
    var watchPulseEnabled by remember { mutableStateOf(AlertPreferences.isWatchPulseEnabled(context)) }
    var completedRetentionDays by remember { mutableIntStateOf(AlertPreferences.getCompletedRetentionDays(context)) }
    var recycleRetentionDays by remember { mutableIntStateOf(AlertPreferences.getRecycleRetentionDays(context)) }
    var widgetThemeKey by remember { mutableStateOf(AlertPreferences.getWidgetThemeKey(context)) }

    LaunchedEffect(widgetEventNonce, activeReminders) {
        if (widgetEventNonce > 0 && widgetAction != null) {
            when (widgetAction) {
                ReminderWidgetProvider.ACTION_QUICK_ADD -> {
                    currentScreen = AppScreen.HOME
                    showCompleted = false
                    showRecycle = false
                    focusQuickAddTrigger += 1
                    onConsumeWidgetEvent()
                }
                ReminderWidgetProvider.ACTION_OPEN_DETAIL -> {
                    if (widgetReminderId != null) {
                        activeDetailId = widgetReminderId
                        currentScreen = AppScreen.DETAIL
                        onConsumeWidgetEvent()
                    }
                }
            }
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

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
                val now = System.currentTimeMillis()
                val entity = ReminderEntity(
                    title = parsed.title,
                    triggerTimeMillis = parsed.triggerTimeMillis,
                    isAllDay = false,
                    categoryId = selectedCategoryId ?: 1L,
                    alertStrength = AlertStrength.STRONG,
                    repeatRuleJson = converters.repeatRuleToJson(RepeatRule()),
                    createdAtMillis = now,
                    lastModifiedMillis = now
                )
                scope.launch(Dispatchers.IO) {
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
            scope.launch(Dispatchers.IO) {
                val extracted = ReminderImporter.extractRemindersFromScreenshots(context, uris)
                withContext(Dispatchers.Main) {
                    isImporting = false
                    if (extracted.isEmpty()) {
                        Toast.makeText(context, "No reminders detected in selected images.", Toast.LENGTH_SHORT).show()
                    } else {
                        importedCandidates = extracted
                        showImportDialog = true
                    }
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
                    val all = activeReminders + completedReminders
                    val arr = JSONArray()
                    all.forEach { r ->
                        val obj = JSONObject().apply {
                            put("title", r.title)
                            put("checklistJson", r.checklistJson)
                            put("triggerTimeMillis", r.triggerTimeMillis ?: JSONObject.NULL)
                            put("isAllDay", r.isAllDay)
                            put("placeName", r.placeName ?: JSONObject.NULL)
                            put("categoryId", r.categoryId)
                            put("alertStrength", r.alertStrength.name)
                            put("repeatRuleJson", r.repeatRuleJson)
                            put("isStarred", r.isStarred)
                            put("isCompleted", r.isCompleted)
                        }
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

    val restoreBackupLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch(Dispatchers.IO) {
                try {
                    val text = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }.orEmpty()
                    val arr = JSONArray(text)
                    val now = System.currentTimeMillis()
                    var count = 0
                    for (i in 0 until arr.length()) {
                        val obj = arr.getJSONObject(i)
                        val title = obj.optString("title", "").trim()
                        if (title.isEmpty()) continue
                        val trig = if (obj.isNull("triggerTimeMillis")) null else obj.optLong("triggerTimeMillis")
                        val strengthName = obj.optString("alertStrength", AlertStrength.STRONG.name)
                        val strength = AlertStrength.entries.firstOrNull { it.name == strengthName } ?: AlertStrength.STRONG
                        val entity = ReminderEntity(
                            title = title,
                            checklistJson = obj.optString("checklistJson", "[]"),
                            triggerTimeMillis = trig,
                            isAllDay = obj.optBoolean("isAllDay", false),
                            placeName = if (obj.isNull("placeName")) null else obj.optString("placeName"),
                            categoryId = obj.optLong("categoryId", 1L),
                            alertStrength = strength,
                            repeatRuleJson = obj.optString("repeatRuleJson", "{}"),
                            isStarred = obj.optBoolean("isStarred", false),
                            isCompleted = obj.optBoolean("isCompleted", false),
                            createdAtMillis = now,
                            lastModifiedMillis = now
                        )
                        val newId = dao.insertReminder(entity)
                        val saved = entity.copy(id = newId)
                        if (!saved.isCompleted && saved.triggerTimeMillis != null && saved.triggerTimeMillis > now) {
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

    BackHandler(enabled = currentScreen != AppScreen.HOME || showCompleted || showRecycle) {
        when (currentScreen) {
            AppScreen.REPEAT -> currentScreen = AppScreen.CREATE_EDIT
            AppScreen.CREATE_EDIT -> {
                currentScreen = if (cameFromDetail && activeDetailId != null) AppScreen.DETAIL else AppScreen.HOME
            }
            AppScreen.DETAIL -> {
                activeDetailId = null
                currentScreen = AppScreen.HOME
            }
            AppScreen.HOME -> {
                showCompleted = false
                showRecycle = false
                selectedCategoryId = null
            }
        }
    }

    fun openNewEditor(
        initialTitle: String,
        openChecklist: Boolean,
        openTime: Boolean,
        openPlace: Boolean,
        imageUri: String?,
        categoryId: Long
    ) {
        editingReminderId = null
        cameFromDetail = false
        draftTitle = initialTitle
        draftChecklist = if (openChecklist) listOf(ChecklistItem(text = "")) else emptyList()
        draftImageUri = imageUri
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

    fun openEditorForExisting(reminder: ReminderEntity, fromDetail: Boolean) {
        editingReminderId = reminder.id
        cameFromDetail = fromDetail
        draftTitle = reminder.title
        draftChecklist = converters.jsonToChecklist(reminder.checklistJson)
        draftImageUri = reminder.imageUri
        draftTriggerMillis = reminder.triggerTimeMillis
        draftIsAllDay = reminder.isAllDay
        draftPlaceName = reminder.placeName.orEmpty()
        draftCategoryId = reminder.categoryId
        draftAlertStrength = reminder.alertStrength
        draftRepeatRule = converters.jsonToRepeatRule(reminder.repeatRuleJson)
        draftIsStarred = reminder.isStarred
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
                    val trimmed = name.trim()
                    if (trimmed.isNotEmpty()) {
                        scope.launch(Dispatchers.IO) {
                            dao.insertCategory(
                                CategoryEntity(
                                    name = trimmed,
                                    colorHex = 0xFF1A73E8,
                                    iconType = "BELL",
                                    isShared = false
                                )
                            )
                        }
                    }
                },
                onToggleComplete = { reminder ->
                    val now = System.currentTimeMillis()
                    val nextCompleted = !reminder.isCompleted
                    val updated = reminder.copy(
                        isCompleted = nextCompleted,
                        completedAtMillis = if (nextCompleted) now else null,
                        lastModifiedMillis = now
                    )
                    scope.launch(Dispatchers.IO) {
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
                    activeDetailId = reminder.id
                    currentScreen = AppScreen.DETAIL
                },
                onMoveToRecycle = { reminder ->
                    val now = System.currentTimeMillis()
                    val recycled = reminder.copy(
                        isDeleted = true,
                        deletedAtMillis = now,
                        lastModifiedMillis = now
                    )
                    scope.launch(Dispatchers.IO) {
                        dao.updateReminder(recycled)
                        AlarmScheduler.cancelReminder(context, recycled.id)
                        ReminderWidgetProvider.notifyAllWidgets(context)
                    }
                },
                onRestoreDeleted = { reminder ->
                    val now = System.currentTimeMillis()
                    val restored = reminder.copy(
                        isDeleted = false,
                        deletedAtMillis = null,
                        lastModifiedMillis = now
                    )
                    scope.launch(Dispatchers.IO) {
                        dao.updateReminder(restored)
                        if (!restored.isCompleted && restored.triggerTimeMillis != null && restored.triggerTimeMillis > now) {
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
                    val now = System.currentTimeMillis()
                    val entity = ReminderEntity(
                        title = parsed.title,
                        triggerTimeMillis = parsed.triggerTimeMillis,
                        isAllDay = false,
                        categoryId = catId,
                        alertStrength = AlertStrength.STRONG,
                        repeatRuleJson = converters.repeatRuleToJson(RepeatRule()),
                        createdAtMillis = now,
                        lastModifiedMillis = now
                    )
                    scope.launch(Dispatchers.IO) {
                        val newId = dao.insertReminder(entity)
                        val saved = entity.copy(id = newId)
                        if (saved.triggerTimeMillis != null) {
                            AlarmScheduler.scheduleReminder(context, saved)
                        }
                        ReminderWidgetProvider.notifyAllWidgets(context)
                    }
                },
                onExpandToFullEditor = { text, openChecklist, openTime, openPlace, imgUri, catId ->
                    openNewEditor(text, openChecklist, openTime, openPlace, imgUri, catId)
                },
                onVoiceInputClick = {
                    val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                        putExtra(RecognizerIntent.EXTRA_PROMPT, "Speak your reminder...")
                    }
                    try {
                        voiceLauncher.launch(intent)
                    } catch (_: Exception) {
                        Toast.makeText(context, "Voice recognition not available on this device.", Toast.LENGTH_SHORT).show()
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
                    ringtoneTitle = AlertPreferences.getRingtoneTitle(context)
                    vibrationIndex = AlertPreferences.getVibrationIndex(context)
                    watchPulseEnabled = AlertPreferences.isWatchPulseEnabled(context)
                    completedRetentionDays = AlertPreferences.getCompletedRetentionDays(context)
                    recycleRetentionDays = AlertPreferences.getRecycleRetentionDays(context)
                    widgetThemeKey = AlertPreferences.getWidgetThemeKey(context)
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
                    currentScreen = if (cameFromDetail && activeDetailId != null) AppScreen.DETAIL else AppScreen.HOME
                },
                onSave = {
                    val cleanChecklist = draftChecklist.filter { it.text.isNotBlank() }
                    val cleanTitle = draftTitle.trim()
                    if (cleanTitle.isEmpty() && cleanChecklist.isEmpty()) {
                        Toast.makeText(context, "Enter a title or checklist item", Toast.LENGTH_SHORT).show()
                        return@CreateEditScreen
                    }
                    val now = System.currentTimeMillis()
                    val existing = editingReminderId?.let { id ->
                        (activeReminders + completedReminders + deletedReminders).firstOrNull { it.id == id }
                    }
                    val entity = ReminderEntity(
                        id = existing?.id ?: 0L,
                        title = cleanTitle,
                        checklistJson = converters.checklistToJson(cleanChecklist),
                        imageUri = draftImageUri,
                        triggerTimeMillis = draftTriggerMillis,
                        isAllDay = draftIsAllDay,
                        placeName = draftPlaceName.trim().takeIf { it.isNotEmpty() },
                        categoryId = draftCategoryId,
                        alertStrength = draftAlertStrength,
                        repeatRuleJson = converters.repeatRuleToJson(draftRepeatRule),
                        isStarred = draftIsStarred,
                        isCompleted = existing?.isCompleted ?: false,
                        completedAtMillis = existing?.completedAtMillis,
                        isDeleted = existing?.isDeleted ?: false,
                        deletedAtMillis = existing?.deletedAtMillis,
                        createdAtMillis = existing?.createdAtMillis ?: now,
                        lastModifiedMillis = now
                    )
                    scope.launch(Dispatchers.IO) {
                        val savedId = if (entity.id == 0L) {
                            dao.insertReminder(entity)
                        } else {
                            dao.updateReminder(entity)
                            entity.id
                        }
                        val saved = entity.copy(id = savedId)
                        if (!saved.isCompleted && !saved.isDeleted && saved.triggerTimeMillis != null) {
                            AlarmScheduler.scheduleReminder(context, saved)
                        } else {
                            AlarmScheduler.cancelReminder(context, saved.id)
                        }
                        ReminderWidgetProvider.notifyAllWidgets(context)
                        withContext(Dispatchers.Main) {
                            currentScreen = if (cameFromDetail && activeDetailId != null) AppScreen.DETAIL else AppScreen.HOME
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
            val reminder = (activeReminders + completedReminders + deletedReminders).firstOrNull { it.id == activeDetailId }
            if (reminder == null) {
                LaunchedEffect(Unit) { currentScreen = AppScreen.HOME }
            } else {
                val category = categories.firstOrNull { it.id == reminder.categoryId }
                DetailScreen(
                    reminder = reminder,
                    category = category,
                    converters = converters,
                    onBack = {
                        activeDetailId = null
                        currentScreen = AppScreen.HOME
                    },
                    onEdit = {
                        openEditorForExisting(reminder, fromDetail = true)
                    },
                    onDelete = {
                        val now = System.currentTimeMillis()
                        val recycled = reminder.copy(
                            isDeleted = true,
                            deletedAtMillis = now,
                            lastModifiedMillis = now
                        )
                        scope.launch(Dispatchers.IO) {
                            dao.updateReminder(recycled)
                            AlarmScheduler.cancelReminder(context, recycled.id)
                            ReminderWidgetProvider.notifyAllWidgets(context)
                            withContext(Dispatchers.Main) {
                                activeDetailId = null
                                currentScreen = AppScreen.HOME
                            }
                        }
                    },
                    onToggleComplete = {
                        val now = System.currentTimeMillis()
                        val nextCompleted = !reminder.isCompleted
                        val updated = reminder.copy(
                            isCompleted = nextCompleted,
                            completedAtMillis = if (nextCompleted) now else null,
                            lastModifiedMillis = now
                        )
                        scope.launch(Dispatchers.IO) {
                            dao.updateReminder(updated)
                            if (nextCompleted) {
                                AlarmScheduler.cancelReminder(context, updated.id)
                            } else if (updated.triggerTimeMillis != null && updated.triggerTimeMillis > now) {
                                AlarmScheduler.scheduleReminder(context, updated)
                            }
                            ReminderWidgetProvider.notifyAllWidgets(context)
                        }
                    },
                    onToggleChecklistItem = { itemIndex ->
                        val list = converters.jsonToChecklist(reminder.checklistJson)
                        val updatedList = list.mapIndexed { idx, item ->
                            if (idx == itemIndex) item.copy(isChecked = !item.isChecked) else item
                        }
                        val updated = reminder.copy(
                            checklistJson = converters.checklistToJson(updatedList),
                            lastModifiedMillis = System.currentTimeMillis()
                        )
                        scope.launch(Dispatchers.IO) {
                            dao.updateReminder(updated)
                            ReminderWidgetProvider.notifyAllWidgets(context)
                        }
                    },
                    onRescheduleMillis = { newMillis ->
                        val updated = reminder.copy(
                            triggerTimeMillis = newMillis,
                            isAllDay = false,
                            isCompleted = false,
                            completedAtMillis = null,
                            lastModifiedMillis = System.currentTimeMillis()
                        )
                        scope.launch(Dispatchers.IO) {
                            dao.updateReminder(updated)
                            AlarmScheduler.scheduleReminder(context, updated)
                            ReminderWidgetProvider.notifyAllWidgets(context)
                        }
                    },
                    onShare = {
                        val shareText = buildString {
                            append(reminder.title)
                            reminder.triggerTimeMillis?.let {
                                val fmt = SimpleDateFormat("EEE, MMM d, h:mm a", Locale.getDefault())
                                append(" — ")
                                append(fmt.format(Date(it)))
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
        val selectedIndices = remember(importedCandidates) {
            mutableStateListOf<Int>().apply { addAll(importedCandidates.indices) }
        }
        AlertDialog(
            onDismissRequest = { showImportDialog = false },
            containerColor = CardWhite,
            title = { Text("Import ${importedCandidates.size} detected reminders?", color = TextPrimary) },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    importedCandidates.forEachIndexed { idx, item ->
                        val checked = idx in selectedIndices
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    if (checked) selectedIndices.remove(idx) else selectedIndices.add(idx)
                                }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = {
                                    if (it) {
                                        if (idx !in selectedIndices) selectedIndices.add(idx)
                                    } else {
                                        selectedIndices.remove(idx)
                                    }
                                }
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(item.title, fontWeight = FontWeight.SemiBold, color = TextPrimary)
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
                        val toSave = selectedIndices.sorted().mapNotNull { importedCandidates.getOrNull(it) }
                        showImportDialog = false
                        scope.launch(Dispatchers.IO) {
                            val now = System.currentTimeMillis()
                            toSave.forEach { item ->
                                val entity = ReminderEntity(
                                    title = item.title,
                                    triggerTimeMillis = item.triggerTimeMillis,
                                    isAllDay = false,
                                    categoryId = selectedCategoryId ?: 1L,
                                    alertStrength = AlertStrength.STRONG,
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
                                Toast.makeText(context, "Imported ${toSave.size} reminders", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                ) {
                    Text("Import (${selectedIndices.size})", color = AccentBlue, fontWeight = FontWeight.Bold)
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
        val retentionOptions = listOf(7 to "7d", 14 to "14d", 30 to "30d", 60 to "60d", 90 to "90d", 0 to "Never")
        AlertDialog(
            onDismissRequest = {
                AlertPreferences.stopTestAlert()
                showSettingsDialog = false
            },
            containerColor = CardWhite,
            title = { Text("Settings & Sound", color = TextPrimary, fontWeight = FontWeight.Bold) },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 440.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                val intent = Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
                                    putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALL)
                                    putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, "Select Reminder Sound")
                                    putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, true)
                                    putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
                                    putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, AlertPreferences.getRingtoneUri(context))
                                }
                                ringtonePickerLauncher.launch(intent)
                            }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Outlined.NotificationsActive, contentDescription = null, tint = AccentBlue)
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Alarm Ringtone", fontWeight = FontWeight.SemiBold, color = TextPrimary)
                            Text(ringtoneTitle, fontSize = 13.sp, color = TextSecondary)
                        }
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.Vibration, contentDescription = null, tint = AccentBlue)
                        Spacer(modifier = Modifier.width(12.dp))
                        Text("Vibration Pattern", fontWeight = FontWeight.SemiBold, color = TextPrimary)
                    }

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
                            Text(label, color = TextPrimary, fontSize = 14.sp)
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Remind Every 8s on Watch", fontWeight = FontWeight.SemiBold, color = TextPrimary)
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

                    OutlinedButton(
                        onClick = { AlertPreferences.playTestAlert(context) },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Text("Test Ringtone & Vibration (3s)", color = AccentBlue)
                    }

                    HorizontalDivider(color = DividerGray)

                    Text("Widget Accent Color", fontWeight = FontWeight.SemiBold, color = TextPrimary)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        WidgetColorTheme.entries.forEach { theme ->
                            val isSelected = widgetThemeKey == theme.key()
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

                    Text("Auto-delete Completed Reminders After", fontWeight = FontWeight.SemiBold, color = TextPrimary)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        retentionOptions.forEach { (days, label) ->
                            FilterChip(
                                selected = completedRetentionDays == days,
                                onClick = {
                                    completedRetentionDays = days
                                    AlertPreferences.setCompletedRetentionDays(context, days)
                                },
                                label = { Text(label, fontSize = 11.sp) }
                            )
                        }
                    }

                    Text("Auto-purge Recycle Bin After", fontWeight = FontWeight.SemiBold, color = TextPrimary)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        retentionOptions.forEach { (days, label) ->
                            FilterChip(
                                selected = recycleRetentionDays == days,
                                onClick = {
                                    recycleRetentionDays = days
                                    AlertPreferences.setRecycleRetentionDays(context, days)
                                },
                                label = { Text(label, fontSize = 11.sp) }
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

    if (showEmptyRecycleConfirm) {
        AlertDialog(
            onDismissRequest = { showEmptyRecycleConfirm = false },
            containerColor = CardWhite,
            title = { Text("Empty Recycle?", color = TextPrimary) },
            text = { Text("Permanently delete all ${deletedReminders.size} items in Recycle?", color = TextSecondary) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showEmptyRecycleConfirm = false
                        scope.launch(Dispatchers.IO) {
                            dao.emptyRecycleBin()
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

    if (showAboutDialog) {
        val newline = Character.toString(10.toChar())
        val aboutDetails = listOf(
            "Version: ${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})",
            "Package: ${BuildConfig.APPLICATION_ID}",
            "",
            "Includes:",
            "- Galaxy Watch 9 continuous pulse & DND respect",
            "- Custom ringtone & vibration pattern picker",
            "- Weekly, Monthly & Yearly advanced repeat rules",
            "- Voice dictation & Screenshot OCR import",
            "- Recycle Bin with configurable auto-purge",
            "- Home Screen Widget with + Quick Add"
        ).joinToString(newline)

        AlertDialog(
            onDismissRequest = { showAboutDialog = false },
            containerColor = CardWhite,
            title = { Text("About MyReminder", color = TextPrimary, fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    text = aboutDetails,
                    color = TextSecondary,
                    fontSize = 14.sp
                )
            },
            confirmButton = {
                TextButton(onClick = { showAboutDialog = false }) {
                    Text("Close", color = AccentBlue, fontWeight = FontWeight.Bold)
                }
            }
        )
    }
}
