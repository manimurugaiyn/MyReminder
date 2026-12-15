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
import androidx.compose.foundation.lazy.itemsIndexed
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
import java.util.*

val AccentBlue = Color(0xFF2962FF)
val PastTimeOrange = Color(0xFFE65100)

var BgGray by mutableStateOf(Color(0xFFF5F6F8))
var CardWhite by mutableStateOf(Color(0xFFFFFFFF))
var TextPrimary by mutableStateOf(Color(0xFF1A1C1E))
var TextSecondary by mutableStateOf(Color(0xFF6C727A))
var DividerGray by mutableStateOf(Color(0xFFE5E7EB))

enum class ScreenRoute {
    HOME,
    CREATE_EDIT,
    REPEAT,
    DETAIL
}

class MainActivity : ComponentActivity() {

    private var widgetActionState = mutableStateOf<String?>(null)
    private var widgetReminderIdState = mutableStateOf<Long?>(null)
    private var widgetTriggerCounter = mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        handleWidgetIntent(intent)

        setContent {
            val isDark = isSystemInDarkTheme()

            SideEffect {
                if (isDark) {
                    BgGray = Color(0xFF121316)
                    CardWhite = Color(0xFF1E2025)
                    TextPrimary = Color(0xFFF1F3F5)
                    TextSecondary = Color(0xFF9AA0A6)
                    DividerGray = Color(0xFF2C2F36)
                    enableEdgeToEdge(
                        statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
                        navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                    )
                } else {
                    BgGray = Color(0xFFF5F6F8)
                    CardWhite = Color(0xFFFFFFFF)
                    TextPrimary = Color(0xFF1A1C1E)
                    TextSecondary = Color(0xFF6C727A)
                    DividerGray = Color(0xFFE5E7EB)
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
                    widgetAction = widgetActionState.value,
                    widgetReminderId = widgetReminderIdState.value,
                    widgetTriggerCounter = widgetTriggerCounter.intValue,
                    onWidgetEventConsumed = {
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
        if (!action.isNullOrBlank()) {
            widgetActionState.value = action
            val remId = intent.getLongExtra(ReminderWidgetProvider.EXTRA_REMINDER_ID, -1L)
            widgetReminderIdState.value = if (remId > 0L) remId else null
            widgetTriggerCounter.intValue += 1
        }
    }
}

@Composable
fun MyReminderApp(
    widgetAction: String?,
    widgetReminderId: Long?,
    widgetTriggerCounter: Int,
    onWidgetEventConsumed: () -> Unit
) {
    val context = LocalContext.current
    val db = remember { ReminderDatabase.getInstance(context) }
    val dao = remember { db.reminderDao() }
    val converters = remember { Converters() }
    val scope = rememberCoroutineScope()

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { }

    LaunchedEffect(Unit) {
        val needed = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                needed.add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            needed.add(Manifest.permission.RECORD_AUDIO)
        }
        if (needed.isNotEmpty()) {
            permissionLauncher.launch(needed.toTypedArray())
        }

        withContext(Dispatchers.IO) {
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
        ReminderWidgetProvider.notifyAllWidgets(context)
    }

    val activeReminders by dao.getActiveReminders().collectAsState(initial = emptyList())
    val completedReminders by dao.getCompletedReminders().collectAsState(initial = emptyList())
    val deletedReminders by dao.getDeletedReminders().collectAsState(initial = emptyList())
    val categories by dao.getAllCategories().collectAsState(initial = emptyList())

    var currentRoute by remember { mutableStateOf(ScreenRoute.HOME) }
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
    var draftAlertStrength by remember { mutableStateOf(AlertStrength.MEDIUM) }
    var draftRepeatRule by remember { mutableStateOf(RepeatRule()) }
    var draftIsStarred by remember { mutableStateOf(false) }

    var activeDetailReminderId by remember { mutableStateOf<Long?>(null) }

    var showSettingsDialog by remember { mutableStateOf(false) }
    var showAboutDialog by remember { mutableStateOf(false) }
    var showEmptyRecycleConfirm by remember { mutableStateOf(false) }
    var isImporting by remember { mutableStateOf(false) }
    var importedCandidates by remember { mutableStateOf<List<ImportedReminderCandidate>>(emptyList()) }
    var selectedImportIndices by remember { mutableStateOf<Set<Int>>(emptySet()) }

    LaunchedEffect(widgetTriggerCounter) {
        if (widgetTriggerCounter > 0 && widgetAction != null) {
            when (widgetAction) {
                ReminderWidgetProvider.ACTION_QUICK_ADD -> {
                    selectedCategoryId = null
                    showCompleted = false
                    showRecycle = false
                    currentRoute = ScreenRoute.HOME
                    focusQuickAddTrigger += 1
                }
                ReminderWidgetProvider.ACTION_OPEN_DETAIL -> {
                    if (widgetReminderId != null) {
                        activeDetailReminderId = widgetReminderId
                        currentRoute = ScreenRoute.DETAIL
                    }
                }
            }
            onWidgetEventConsumed()
        }
    }

    BackHandler(enabled = currentRoute != ScreenRoute.HOME) {
        currentRoute = when (currentRoute) {
            ScreenRoute.REPEAT -> ScreenRoute.CREATE_EDIT
            ScreenRoute.CREATE_EDIT -> if (editingReminderId != null && activeDetailReminderId != null) {
                ScreenRoute.DETAIL
            } else {
                ScreenRoute.HOME
            }
            ScreenRoute.DETAIL -> ScreenRoute.HOME
            ScreenRoute.HOME -> ScreenRoute.HOME
        }
    }

    fun openNewEditor(
        initialTitle: String = "",
        addChecklist: Boolean = false,
        addTime: Boolean = false,
        addPlace: Boolean = false,
        initialImageUri: String? = null,
        categoryId: Long = 1L
    ) {
        editingReminderId = null
        draftTitle = initialTitle
        draftChecklist = if (addChecklist) listOf(ChecklistItem(text = "")) else emptyList()
        draftImageUri = initialImageUri
        draftTriggerMillis = if (addTime) {
            Calendar.getInstance().apply {
                add(Calendar.HOUR_OF_DAY, 1)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
            }.timeInMillis
        } else null
        draftIsAllDay = false
        draftPlaceName = if (addPlace) " " else ""
        draftCategoryId = categoryId
        draftAlertStrength = AlertStrength.MEDIUM
        draftRepeatRule = RepeatRule()
        draftIsStarred = false
        currentRoute = ScreenRoute.CREATE_EDIT
    }

    fun openEditForReminder(reminder: ReminderEntity) {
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
        currentRoute = ScreenRoute.CREATE_EDIT
    }

    val voiceLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val spoken = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            if (!spoken.isNullOrBlank()) {
                val parsed = ReminderImporter.parseVoiceInput(spoken)
                val targetCat = selectedCategoryId ?: 1L
                scope.launch(Dispatchers.IO) {
                    val entity = ReminderEntity(
                        title = parsed.title,
                        triggerTimeMillis = parsed.triggerTimeMillis,
                        categoryId = targetCat,
                        alertStrength = AlertStrength.MEDIUM.name
                    )
                    val id = dao.insertReminder(entity)
                    if (entity.triggerTimeMillis != null) {
                        AlarmScheduler.scheduleReminder(context, entity.copy(id = id))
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
                val found = withContext(Dispatchers.IO) {
                    ReminderImporter.extractRemindersFromScreenshots(context, uris)
                }
                isImporting = false
                if (found.isEmpty()) {
                    Toast.makeText(context, "No reminders detected in selected images", Toast.LENGTH_SHORT).show()
                } else {
                    importedCandidates = found
                    selectedImportIndices = found.indices.toSet()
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
                    val allReminders = dao.getAllRemindersSync()
                    val arr = JSONArray()
                    allReminders.forEach { r ->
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
                        obj.put("completedAtMillis", r.completedAtMillis ?: JSONObject.NULL)
                        obj.put("isDeleted", r.isDeleted)
                        obj.put("deletedAtMillis", r.deletedAtMillis ?: JSONObject.NULL)
                        arr.put(obj)
                    }
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(arr.toString(2).toByteArray())
                    }
                    withContext(Dispatchers.Main) {
                        Toast.makeText(context, "Exported ${allReminders.size} reminders", Toast.LENGTH_SHORT).show()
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
                    val raw = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: "[]"
                    val arr = JSONArray(raw)
                    var count = 0
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val entity = ReminderEntity(
                            title = obj.optString("title", "Restored reminder"),
                            triggerTimeMillis = if (obj.isNull("triggerTimeMillis")) null else obj.optLong("triggerTimeMillis"),
                            isAllDay = obj.optBoolean("isAllDay", false),
                            placeName = if (obj.isNull("placeName")) null else obj.optString("placeName"),
                            categoryId = obj.optLong("categoryId", 1L),
                            alertStrength = obj.optString("alertStrength", AlertStrength.MEDIUM.name),
                            repeatRuleJson = obj.optString("repeatRuleJson", ""),
                            checklistJson = obj.optString("checklistJson", ""),
                            isStarred = obj.optBoolean("isStarred", false),
                            isCompleted = obj.optBoolean("isCompleted", false),
                            completedAtMillis = if (obj.isNull("completedAtMillis")) null else obj.optLong("completedAtMillis"),
                            isDeleted = obj.optBoolean("isDeleted", false),
                            deletedAtMillis = if (obj.isNull("deletedAtMillis")) null else obj.optLong("deletedAtMillis")
                        )
                        val newId = dao.insertReminder(entity)
                        if (!entity.isCompleted && !entity.isDeleted && entity.triggerTimeMillis != null) {
                            AlarmScheduler.scheduleReminder(context, entity.copy(id = newId))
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
                        dao.insertCategory(
                            CategoryEntity(
                                name = name.trim(),
                                colorHex = 0xFF2962FF
                            )
                        )
                    }
                },
                onToggleComplete = { reminder ->
                    scope.launch(Dispatchers.IO) {
                        val nowComplete = !reminder.isCompleted
                        val updated = reminder.copy(
                            isCompleted = nowComplete,
                            completedAtMillis = if (nowComplete) System.currentTimeMillis() else null,
                            lastModifiedMillis = System.currentTimeMillis()
                        )
                        dao.updateReminder(updated)
                        if (nowComplete) {
                            AlarmScheduler.cancelReminder(context, updated.id)
                        } else if (updated.triggerTimeMillis != null) {
                            AlarmScheduler.scheduleReminder(context, updated)
                        }
                        ReminderWidgetProvider.notifyAllWidgets(context)
                    }
                },
                onOpenDetail = { reminder ->
                    activeDetailReminderId = reminder.id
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
                        AlarmScheduler.cancelReminder(context, updated.id)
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
                        if (!updated.isCompleted && updated.triggerTimeMillis != null) {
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
                            title = parsed.title,
                            triggerTimeMillis = parsed.triggerTimeMillis,
                            categoryId = catId,
                            alertStrength = AlertStrength.MEDIUM.name
                        )
                        val newId = dao.insertReminder(entity)
                        if (entity.triggerTimeMillis != null) {
                            AlarmScheduler.scheduleReminder(context, entity.copy(id = newId))
                        }
                        ReminderWidgetProvider.notifyAllWidgets(context)
                    }
                },
                onExpandToFullEditor = { title, addCheck, addTime, addPlace, imgUri, catId ->
                    openNewEditor(title, addCheck, addTime, addPlace, imgUri, catId)
                },
                onVoiceInputClick = {
                    try {
                        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                            putExtra(
                                RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                            )
                            putExtra(RecognizerIntent.EXTRA_PROMPT, "Speak your reminder...")
                        }
                        voiceLauncher.launch(intent)
                    } catch (_: Exception) {
                        Toast.makeText(context, "Speech recognition not available on this device", Toast.LENGTH_SHORT).show()
                    }
                },
                onImportScreenshotsClick = {
                    screenshotPickerLauncher.launch("image/*")
                },
                onExportBackupClick = {
                    val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.getDefault()).format(Date())
                    exportBackupLauncher.launch("MyReminder_Backup_$stamp.json")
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
                onCancel = {
                    currentRoute = if (editingReminderId != null && activeDetailReminderId != null) {
                        ScreenRoute.DETAIL
                    } else {
                        ScreenRoute.HOME
                    }
                },
                onSave = {
                    val cleanTitle = draftTitle.trim()
                    val cleanChecklist = draftChecklist.filter { it.text.isNotBlank() }
                    if (cleanTitle.isEmpty() && cleanChecklist.isEmpty()) {
                        Toast.makeText(context, "Please enter a title or checklist item", Toast.LENGTH_SHORT).show()
                        return@CreateEditScreen
                    }
                    scope.launch(Dispatchers.IO) {
                        val existing = editingReminderId?.let { dao.getReminderById(it) }
                        val entity = ReminderEntity(
                            id = editingReminderId ?: 0L,
                            title = cleanTitle,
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
                            createdAtMillis = existing?.createdAtMillis ?: System.currentTimeMillis(),
                            lastModifiedMillis = System.currentTimeMillis()
                        )
                        val savedId = if (editingReminderId != null) {
                            dao.updateReminder(entity)
                            entity.id
                        } else {
                            dao.insertReminder(entity)
                        }
                        val finalEntity = entity.copy(id = savedId)
                        if (finalEntity.triggerTimeMillis != null && !finalEntity.isCompleted) {
                            AlarmScheduler.scheduleReminder(context, finalEntity)
                        } else {
                            AlarmScheduler.cancelReminder(context, finalEntity.id)
                        }
                        ReminderWidgetProvider.notifyAllWidgets(context)
                        withContext(Dispatchers.Main) {
                            activeDetailReminderId = savedId
                            currentRoute = ScreenRoute.HOME
                        }
                    }
                }
            )
        }

        ScreenRoute.REPEAT -> {
            RepeatScreen(
                baseTriggerMillis = draftTriggerMillis ?: System.currentTimeMillis(),
                currentRule = draftRepeatRule,
                onSaveRule = { updatedRule ->
                    draftRepeatRule = updatedRule
                    currentRoute = ScreenRoute.CREATE_EDIT
                },
                onBack = { currentRoute = ScreenRoute.CREATE_EDIT }
            )
        }

        ScreenRoute.DETAIL -> {
            val allLoaded = activeReminders + completedReminders + deletedReminders
            val reminder = allLoaded.firstOrNull { it.id == activeDetailReminderId }
            if (reminder == null) {
                LaunchedEffect(Unit) {
                    currentRoute = ScreenRoute.HOME
                }
            } else {
                val matchedCategory = categories.firstOrNull { it.id == reminder.categoryId }
                DetailScreen(
                    reminder = reminder,
                    category = matchedCategory,
                    converters = converters,
                    onBack = { currentRoute = ScreenRoute.HOME },
                    onEdit = { openEditForReminder(reminder) },
                    onToggleComplete = {
                        scope.launch(Dispatchers.IO) {
                            val nowComplete = !reminder.isCompleted
                            val updated = reminder.copy(
                                isCompleted = nowComplete,
                                completedAtMillis = if (nowComplete) System.currentTimeMillis() else null,
                                lastModifiedMillis = System.currentTimeMillis()
                            )
                            dao.updateReminder(updated)
                            if (nowComplete) {
                                AlarmScheduler.cancelReminder(context, updated.id)
                            } else if (updated.triggerTimeMillis != null) {
                                AlarmScheduler.scheduleReminder(context, updated)
                            }
                            ReminderWidgetProvider.notifyAllWidgets(context)
                        }
                    },
                    onToggleChecklistItem = { itemId ->
                        scope.launch(Dispatchers.IO) {
                            val items = converters.jsonToChecklist(reminder.checklistJson)
                            val updatedItems = items.map { item ->
                                if (item.id == itemId) item.copy(isChecked = !item.isChecked) else item
                            }
                            val updated = reminder.copy(
                                checklistJson = converters.checklistToJson(updatedItems),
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
                            AlarmScheduler.scheduleReminder(context, updated)
                            ReminderWidgetProvider.notifyAllWidgets(context)
                        }
                    },
                    onShare = {
                        val shareText = buildString {
                            append(reminder.title)
                            reminder.triggerTimeMillis?.let { millis ->
                                val fmt = SimpleDateFormat("EEE, MMM d, h:mm a", Locale.getDefault())
                                append(" - ")
                                append(fmt.format(Date(millis)))
                            }
                            if (!reminder.placeName.isNullOrBlank()) {
                                append(" @ ")
                                append(reminder.placeName)
                            }
                        }
                        val sendIntent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, shareText)
                        }
                        context.startActivity(Intent.createChooser(sendIntent, "Share reminder"))
                    },
                    onDelete = {
                        scope.launch(Dispatchers.IO) {
                            val updated = reminder.copy(
                                isDeleted = true,
                                deletedAtMillis = System.currentTimeMillis(),
                                lastModifiedMillis = System.currentTimeMillis()
                            )
                            dao.updateReminder(updated)
                            AlarmScheduler.cancelReminder(context, updated.id)
                            ReminderWidgetProvider.notifyAllWidgets(context)
                            withContext(Dispatchers.Main) {
                                currentRoute = ScreenRoute.HOME
                            }
                        }
                    }
                )
            }
        }
    }

    if (importedCandidates.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { importedCandidates = emptyList() },
            title = { Text("Import ${importedCandidates.size} detected reminders") },
            text = {
                LazyColumn(modifier = Modifier.heightIn(max = 360.dp)) {
                    itemsIndexed(importedCandidates) { idx, item ->
                        val checked = selectedImportIndices.contains(idx)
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
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = null
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(item.title, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                                item.triggerTimeMillis?.let { millis ->
                                    val fmt = SimpleDateFormat("EEE, MMM d, h:mm a", Locale.getDefault())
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
                        val toImport = importedCandidates.filterIndexed { i, _ -> selectedImportIndices.contains(i) }
                        val targetCat = selectedCategoryId ?: 1L
                        importedCandidates = emptyList()
                        scope.launch(Dispatchers.IO) {
                            toImport.forEach { candidate ->
                                val entity = ReminderEntity(
                                    title = candidate.title,
                                    triggerTimeMillis = candidate.triggerTimeMillis,
                                    categoryId = targetCat,
                                    alertStrength = AlertStrength.MEDIUM.name,
                                    repeatRuleJson = converters.repeatRuleToJson(candidate.repeatRule)
                                )
                                val id = dao.insertReminder(entity)
                                if (entity.triggerTimeMillis != null) {
                                    AlarmScheduler.scheduleReminder(context, entity.copy(id = id))
                                }
                            }
                            ReminderWidgetProvider.notifyAllWidgets(context)
                            withContext(Dispatchers.Main) {
                                Toast.makeText(context, "Imported ${toImport.size} reminders", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                ) {
                    Text("Import Selected", color = AccentBlue, fontWeight = FontWeight.Bold)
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
        val aboutSummary = listOf(
            "Version: ${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})",
            "Package: ${BuildConfig.APPLICATION_ID}",
            "Features: Custom Ringtone & Vibration, Galaxy Watch 9 Alerts, Recycle Bin & Auto-Purge, Voice & Screenshot OCR Import, JSON Backup/Restore, and Home Screen Widget."
        ).joinToString(Character.toString(10.toChar()))

        AlertDialog(
            onDismissRequest = { showAboutDialog = false },
            title = { Text("About MyReminder") },
            text = {
                Text(
                    text = aboutSummary,
                    fontSize = 14.sp,
                    color = TextPrimary
                )
            },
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
private fun SettingsAndSoundDialog(
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var ringtoneTitle by remember { mutableStateOf(AlertPreferences.getRingtoneTitle(context)) }
    var selectedVibration by remember { mutableIntStateOf(AlertPreferences.getVibrationIndex(context)) }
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

    val retentionOptions = listOf(0 to "Never", 7 to "7d", 30 to "30d", 90 to "90d")

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Settings & sound") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 440.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text("Alarm Ringtone", fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = TextPrimary)
                Surface(
                    color = BgGray,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            val currentUriStr = AlertPreferences.getRingtoneUriString(context)
                            val existingUri = currentUriStr?.let { Uri.parse(it) }
                                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                            val intent = Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
                                putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALL)
                                putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, "Select Reminder Ringtone")
                                putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, existingUri)
                                putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, true)
                                putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
                            }
                            ringtonePickerLauncher.launch(intent)
                        }
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Outlined.VolumeUp, contentDescription = null, tint = AccentBlue)
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(ringtoneTitle, fontSize = 14.sp, color = TextPrimary, modifier = Modifier.weight(1f))
                        Text("Change", fontSize = 13.sp, color = AccentBlue, fontWeight = FontWeight.SemiBold)
                    }
                }

                Text("Vibration Pattern", fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = TextPrimary)
                AlertPreferences.VIBRATION_LABELS.forEachIndexed { idx, label ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                selectedVibration = idx
                                AlertPreferences.setVibrationIndex(context, idx)
                            }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = selectedVibration == idx,
                            onClick = null
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(label, fontSize = 14.sp, color = TextPrimary)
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
                        checked = watchPulseEnabled,
                        onCheckedChange = {
                            watchPulseEnabled = it
                            AlertPreferences.setWatchPulseEnabled(context, it)
                        }
                    )
                }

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
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Outlined.NotificationsActive, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(if (isTestingSound) "Stop Test Alert" else "Test Ringtone & Vibration")
                }

                HorizontalDivider(color = DividerGray)

                Text("Widget Accent Color", fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = TextPrimary)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    WidgetColorTheme.entries.forEach { theme ->
                        val isSelected = theme == selectedWidgetTheme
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

                HorizontalDivider(color = DividerGray)

                Text("Auto-Delete Completed After", fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = TextPrimary)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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

                Text("Auto-Delete Recycle After", fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = TextPrimary)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
            TextButton(onClick = onDismiss) {
                Text("Done", color = AccentBlue, fontWeight = FontWeight.Bold)
            }
        }
    )
}\n