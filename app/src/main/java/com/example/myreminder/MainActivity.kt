package com.example.myreminder

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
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
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.*

// Dynamic theme-aware colors updated automatically from System Dark / Light Mode
var BgGray by mutableStateOf(Color(0xFFF6F6F6))
var CardWhite by mutableStateOf(Color(0xFFFFFFFF))
var AccentBlue by mutableStateOf(Color(0xFF2962FF))
var TextPrimary by mutableStateOf(Color(0xFF1A1A1A))
var TextSecondary by mutableStateOf(Color(0xFF6E6E73))
var PastTimeOrange by mutableStateOf(Color(0xFFD84315))
var DividerGray by mutableStateOf(Color(0xFFECECEC))

enum class AppScreen {
    HOME,
    EDIT,
    DETAIL,
    REPEAT
}

class MainActivity : ComponentActivity() {

    private var externalActionState = mutableStateOf<String?>(null)
    private var externalReminderIdState = mutableStateOf<Long?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AlarmScheduler.createNotificationChannels(this)
        handleIncomingIntent(intent)

        setContent {
            val isDark = isSystemInDarkTheme()

            SideEffect {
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

                if (isDark) {
                    BgGray = Color(0xFF121316)
                    CardWhite = Color(0xFF1E2025)
                    AccentBlue = Color(0xFF82B1FF)
                    TextPrimary = Color(0xFFF2F3F5)
                    TextSecondary = Color(0xFFA0A5B1)
                    PastTimeOrange = Color(0xFFFF8A65)
                    DividerGray = Color(0xFF2D3038)
                } else {
                    BgGray = Color(0xFFF6F6F6)
                    CardWhite = Color(0xFFFFFFFF)
                    AccentBlue = Color(0xFF2962FF)
                    TextPrimary = Color(0xFF1A1A1A)
                    TextSecondary = Color(0xFF6E6E73)
                    PastTimeOrange = Color(0xFFD84315)
                    DividerGray = Color(0xFFECECEC)
                }
            }

            val colorScheme = if (isDark) {
                darkColorScheme(
                    primary = AccentBlue,
                    background = BgGray,
                    surface = CardWhite,
                    surfaceContainerHigh = CardWhite,
                    onBackground = TextPrimary,
                    onSurface = TextPrimary,
                    onSurfaceVariant = TextSecondary
                )
            } else {
                lightColorScheme(
                    primary = AccentBlue,
                    background = BgGray,
                    surface = CardWhite,
                    surfaceContainerHigh = CardWhite,
                    onBackground = TextPrimary,
                    onSurface = TextPrimary,
                    onSurfaceVariant = TextSecondary
                )
            }

            MaterialTheme(colorScheme = colorScheme) {
                MyReminderApp(
                    externalAction = externalActionState.value,
                    externalReminderId = externalReminderIdState.value,
                    onConsumeExternalAction = {
                        externalActionState.value = null
                        externalReminderIdState.value = null
                    }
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
        val action = intent.getStringExtra(ReminderWidgetProvider.EXTRA_WIDGET_ACTION)
        val remId = intent.getLongExtra(ReminderWidgetProvider.EXTRA_REMINDER_ID, -1L)
        if (!action.isNullOrBlank()) {
            externalActionState.value = action
            externalReminderIdState.value = if (remId > 0L) remId else null
        }
    }
}

@Composable
fun MyReminderApp(
    externalAction: String? = null,
    externalReminderId: Long? = null,
    onConsumeExternalAction: () -> Unit = {}
) {
    val context = LocalContext.current
    val db = remember { ReminderDatabase.getInstance(context) }
    val dao = remember { db.reminderDao() }
    val converters = remember { Converters() }
    val scope = rememberCoroutineScope()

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
        val completedDays = AlertPreferences.getCompletedRetentionDays(context)
        if (completedDays > 0) {
            val cutoff = System.currentTimeMillis() - completedDays * 86_400_000L
            dao.purgeOldCompletedReminders(cutoff)
        }
        val recycleDays = AlertPreferences.getRecycleRetentionDays(context)
        if (recycleDays > 0) {
            val cutoff = System.currentTimeMillis() - recycleDays * 86_400_000L
            dao.purgeOldDeletedReminders(cutoff)
        }
        ReminderWidgetProvider.notifyAllWidgets(context)
    }

    val activeReminders by dao.getActiveReminders().collectAsState(initial = emptyList())
    val completedReminders by dao.getCompletedReminders().collectAsState(initial = emptyList())
    val deletedReminders by dao.getDeletedReminders().collectAsState(initial = emptyList())
    val categories by dao.getAllCategories().collectAsState(initial = emptyList())

    var currentScreen by remember { mutableStateOf(AppScreen.HOME) }
    var selectedCategoryId by remember { mutableStateOf<Long?>(1L) }
    var showCompleted by remember { mutableStateOf(false) }
    var showRecycle by remember { mutableStateOf(false) }
    var focusQuickAddTrigger by remember { mutableStateOf(0) }

    // Draft / Editing state
    var editingId by remember { mutableStateOf<Long?>(null) }
    var draftTitle by remember { mutableStateOf("") }
    var draftChecklist by remember { mutableStateOf<List<ChecklistItem>>(emptyList()) }
    var draftImageUri by remember { mutableStateOf<String?>(null) }
    var draftTriggerMillis by remember { mutableStateOf<Long?>(null) }
    var draftIsAllDay by remember { mutableStateOf(false) }
    var draftPlace by remember { mutableStateOf("") }
    var draftCategoryId by remember { mutableStateOf(1L) }
    var draftAlertStrength by remember { mutableStateOf(AlertStrength.STRONG) }
    var draftRepeatRule by remember { mutableStateOf(RepeatRule()) }
    var draftIsStarred by remember { mutableStateOf(false) }
    var draftCreatedAt by remember { mutableStateOf(System.currentTimeMillis()) }
    var draftLastModified by remember { mutableStateOf(System.currentTimeMillis()) }

    fun loadReminderIntoDraft(reminder: ReminderEntity) {
        editingId = reminder.id
        draftTitle = reminder.title
        draftChecklist = converters.jsonToChecklist(reminder.checklistJson)
        draftImageUri = reminder.imageUri
        draftTriggerMillis = reminder.triggerTimeMillis
        draftIsAllDay = reminder.isAllDay
        draftPlace = reminder.placeName ?: ""
        draftCategoryId = reminder.categoryId
        draftAlertStrength = AlertStrength.fromName(reminder.alertStrength)
        draftRepeatRule = converters.jsonToRepeatRule(reminder.repeatRuleJson)
        draftIsStarred = reminder.isStarred
        draftCreatedAt = reminder.createdAtMillis
        draftLastModified = reminder.lastModifiedMillis
    }

    LaunchedEffect(externalAction, externalReminderId) {
        when (externalAction) {
            ReminderWidgetProvider.ACTION_QUICK_ADD -> {
                showCompleted = false
                showRecycle = false
                currentScreen = AppScreen.HOME
                focusQuickAddTrigger++
                onConsumeExternalAction()
            }
            ReminderWidgetProvider.ACTION_OPEN_DETAIL -> {
                if (externalReminderId != null) {
                    dao.getReminderById(externalReminderId)?.let { target ->
                        loadReminderIntoDraft(target)
                        currentScreen = AppScreen.DETAIL
                    }
                }
                onConsumeExternalAction()
            }
        }
    }

    BackHandler(enabled = currentScreen != AppScreen.HOME) {
        currentScreen = when (currentScreen) {
            AppScreen.REPEAT -> AppScreen.EDIT
            AppScreen.EDIT -> if (editingId != null) AppScreen.DETAIL else AppScreen.HOME
            AppScreen.DETAIL -> AppScreen.HOME
            AppScreen.HOME -> AppScreen.HOME
        }
    }

    // Dialog states
    var importedCandidates by remember { mutableStateOf<List<ImportedReminderCandidate>>(emptyList()) }
    var showImportDialog by remember { mutableStateOf(false) }
    var isImporting by remember { mutableStateOf(false) }
    var showEmptyRecycleDialog by remember { mutableStateOf(false) }
    var showSoundSettingsDialog by remember { mutableStateOf(false) }
    var showAboutDialog by remember { mutableStateOf(false) }

    // Settings state
    var selectedRingtoneUri by remember { mutableStateOf(AlertPreferences.getRingtoneUri(context)) }
    var selectedRingtoneTitle by remember { mutableStateOf(AlertPreferences.getRingtoneTitle(context)) }
    var selectedVibIndex by remember { mutableStateOf(AlertPreferences.getVibrationIndex(context)) }
    var watchPulseEnabled by remember { mutableStateOf(AlertPreferences.isWatchPulseEnabled(context)) }
    var completedRetentionDays by remember { mutableStateOf(AlertPreferences.getCompletedRetentionDays(context)) }
    var recycleRetentionDays by remember { mutableStateOf(AlertPreferences.getRecycleRetentionDays(context)) }
    var selectedWidgetTheme by remember { mutableStateOf(WidgetColorTheme.fromKey(AlertPreferences.getWidgetThemeKey(context))) }

    val ringtonePickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            @Suppress("DEPRECATION")
            val pickedUri: Uri? = result.data?.getParcelableExtra(android.media.RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
            val uriStr = pickedUri?.toString()
            AlertPreferences.setRingtoneUri(context, uriStr)
            selectedRingtoneUri = uriStr
            selectedRingtoneTitle = AlertPreferences.getRingtoneTitle(context)
            AlarmScheduler.createNotificationChannels(context)
        }
    }

    fun openNewReminder(
        initialTitle: String = "",
        initialChecklist: List<ChecklistItem> = emptyList(),
        initialTimeMillis: Long? = null,
        initialPlace: String = "",
        initialImageUri: String? = null,
        initialCategoryId: Long = selectedCategoryId ?: 1L
    ) {
        editingId = null
        draftTitle = initialTitle
        draftChecklist = initialChecklist
        draftImageUri = initialImageUri
        draftTriggerMillis = initialTimeMillis
        draftIsAllDay = false
        draftPlace = initialPlace
        draftCategoryId = initialCategoryId
        draftAlertStrength = AlertStrength.STRONG
        draftRepeatRule = RepeatRule()
        draftIsStarred = false
        draftCreatedAt = System.currentTimeMillis()
        draftLastModified = System.currentTimeMillis()
        currentScreen = AppScreen.EDIT
    }

    fun saveDraftReminder() {
        val cleanChecklist = draftChecklist.filter { it.text.isNotBlank() }
        if (draftTitle.isBlank() && cleanChecklist.isEmpty()) {
            currentScreen = AppScreen.HOME
            return
        }
        val now = System.currentTimeMillis()
        val entity = ReminderEntity(
            id = editingId ?: 0L,
            title = draftTitle.trim(),
            checklistJson = converters.checklistToJson(cleanChecklist),
            imageUri = draftImageUri,
            triggerTimeMillis = draftTriggerMillis,
            isAllDay = draftIsAllDay,
            placeName = draftPlace.trim().ifBlank { null },
            categoryId = draftCategoryId,
            alertStrength = draftAlertStrength.name,
            repeatRuleJson = converters.repeatRuleToJson(draftRepeatRule),
            isStarred = draftIsStarred,
            isCompleted = false,
            completedAtMillis = null,
            isDeleted = false,
            deletedAtMillis = null,
            createdAtMillis = draftCreatedAt,
            lastModifiedMillis = now
        )
        scope.launch {
            val savedId = dao.insertReminder(entity)
            val savedEntity = entity.copy(id = if (entity.id == 0L) savedId else entity.id)
            if (savedEntity.triggerTimeMillis != null && savedEntity.triggerTimeMillis > System.currentTimeMillis()) {
                AlarmScheduler.scheduleReminder(context, savedEntity)
            } else {
                AlarmScheduler.cancelReminder(context, savedEntity.id)
            }
            ReminderWidgetProvider.notifyAllWidgets(context)
            currentScreen = AppScreen.HOME
        }
    }

    fun moveReminderToRecycle(reminder: ReminderEntity) {
        scope.launch {
            val now = System.currentTimeMillis()
            val updated = reminder.copy(
                isDeleted = true,
                deletedAtMillis = now,
                lastModifiedMillis = now
            )
            dao.updateReminder(updated)
            AlarmScheduler.cancelReminder(context, reminder.id)
            ReminderWidgetProvider.notifyAllWidgets(context)
            Toast.makeText(context, "Moved to Recycle", Toast.LENGTH_SHORT).show()
        }
    }

    fun restoreReminderFromRecycle(reminder: ReminderEntity) {
        scope.launch {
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
            Toast.makeText(context, "Reminder restored", Toast.LENGTH_SHORT).show()
        }
    }

    fun permanentlyDeleteReminder(reminder: ReminderEntity) {
        scope.launch {
            dao.deleteReminder(reminder)
            AlarmScheduler.cancelReminder(context, reminder.id)
            ReminderWidgetProvider.notifyAllWidgets(context)
            Toast.makeText(context, "Deleted forever", Toast.LENGTH_SHORT).show()
        }
    }

    fun rescheduleReminderTime(reminderId: Long, newTimeMillis: Long) {
        scope.launch {
            dao.getReminderById(reminderId)?.let { existing ->
                val updated = existing.copy(
                    triggerTimeMillis = newTimeMillis,
                    isCompleted = false,
                    completedAtMillis = null,
                    isDeleted = false,
                    deletedAtMillis = null,
                    lastModifiedMillis = System.currentTimeMillis()
                )
                dao.updateReminder(updated)
                if (newTimeMillis > System.currentTimeMillis()) {
                    AlarmScheduler.scheduleReminder(context, updated)
                }
                if (editingId == reminderId) {
                    draftTriggerMillis = newTimeMillis
                    draftLastModified = updated.lastModifiedMillis
                }
                ReminderWidgetProvider.notifyAllWidgets(context)
                Toast.makeText(context, "Rescheduled", Toast.LENGTH_SHORT).show()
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
                .orEmpty()
            if (spoken.isNotBlank()) {
                val (parsedTitle, parsedTime) = ReminderImporter.parseVoiceInput(spoken)
                openNewReminder(
                    initialTitle = parsedTitle,
                    initialTimeMillis = parsedTime
                )
            }
        }
    }

    val audioPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
                putExtra(RecognizerIntent.EXTRA_PROMPT, "Speak your reminder (e.g. Call doctor tomorrow at 10 AM)")
            }
            try {
                voiceLauncher.launch(intent)
            } catch (_: Exception) {
                Toast.makeText(context, "Speech recognition not available on device", Toast.LENGTH_SHORT).show()
            }
        } else {
            Toast.makeText(context, "Microphone permission is needed for voice reminders", Toast.LENGTH_SHORT).show()
        }
    }

    fun launchVoiceReminder() {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO)
            == PackageManager.PERMISSION_GRANTED
        ) {
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
                putExtra(RecognizerIntent.EXTRA_PROMPT, "Speak your reminder (e.g. Call doctor tomorrow at 10 AM)")
            }
            try {
                voiceLauncher.launch(intent)
            } catch (_: Exception) {
                Toast.makeText(context, "Speech recognition not available on device", Toast.LENGTH_SHORT).show()
            }
        } else {
            audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    val screenshotPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetMultipleContents()
    ) { uris: List<Uri> ->
        if (uris.isNotEmpty()) {
            isImporting = true
            Toast.makeText(context, "Scanning screenshots...", Toast.LENGTH_SHORT).show()
            scope.launch {
                val extracted = ReminderImporter.extractRemindersFromScreenshots(context, uris)
                isImporting = false
                if (extracted.isEmpty()) {
                    Toast.makeText(context, "No reminders detected in selected screenshots", Toast.LENGTH_SHORT).show()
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
            scope.launch {
                try {
                    val allItems = activeReminders + completedReminders + deletedReminders
                    val json = Gson().toJson(allItems)
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(json.toByteArray(Charsets.UTF_8))
                    }
                    Toast.makeText(context, "Exported ${allItems.size} reminders", Toast.LENGTH_SHORT).show()
                } catch (_: Exception) {
                    Toast.makeText(context, "Backup export failed", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    val importBackupLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                try {
                    val json = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: ""
                    val listType = object : TypeToken<List<ReminderEntity>>() {}.type
                    val restored: List<ReminderEntity> = Gson().fromJson(json, listType) ?: emptyList()
                    var count = 0
                    for (item in restored) {
                        val copy = item.copy(id = 0L)
                        val newId = dao.insertReminder(copy)
                        if (!copy.isDeleted && !copy.isCompleted && copy.triggerTimeMillis != null && copy.triggerTimeMillis > System.currentTimeMillis()) {
                            AlarmScheduler.scheduleReminder(context, copy.copy(id = newId))
                        }
                        count++
                    }
                    ReminderWidgetProvider.notifyAllWidgets(context)
                    Toast.makeText(context, "Restored $count reminders", Toast.LENGTH_SHORT).show()
                } catch (_: Exception) {
                    Toast.makeText(context, "Invalid backup file", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    // About Dialog
    if (showAboutDialog) {
        val newline = Character.toString(10.toChar())
        val aboutLines = listOf(
            "Version: ${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})",
            "Package: ${BuildConfig.APPLICATION_ID}",
            "",
            "Features:",
            "- System Dark & Light theme + custom widget colors",
            "- Home Screen widget with + Quick Add",
            "- Voice reminders & screenshot OCR import",
            "- Custom ringtone, vibration & Galaxy Watch pulse",
            "- Recycle Bin & auto-delete retention rules"
        ).joinToString(newline)

        AlertDialog(
            onDismissRequest = { showAboutDialog = false },
            containerColor = CardWhite,
            title = {
                Text(
                    "About MyReminder",
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary
                )
            },
            text = {
                Text(
                    text = aboutLines,
                    fontSize = 14.sp,
                    color = TextPrimary
                )
            },
            confirmButton = {
                TextButton(onClick = { showAboutDialog = false }) {
                    Text("Close", color = AccentBlue, fontWeight = FontWeight.SemiBold)
                }
            }
        )
    }

    // Settings, Sound, Widget Color & Retention Dialog
    if (showSoundSettingsDialog) {
        val retentionOptions = listOf(7, 14, 30, 60, 90, 0)
        AlertDialog(
            onDismissRequest = {
                FullScreenAlertActivity.stopAlertEffects()
                showSoundSettingsDialog = false
            },
            containerColor = CardWhite,
            title = { Text("Settings & Sound", fontWeight = FontWeight.Bold, color = TextPrimary) },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 440.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    Text("Widget Accent Color", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = TextSecondary)
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        WidgetColorTheme.entries.forEach { theme ->
                            val isSelected = selectedWidgetTheme == theme
                            val swatchColor = Color(theme.headerColorInt)
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(swatchColor)
                                    .border(
                                        width = if (isSelected) 3.dp else 1.dp,
                                        color = if (isSelected) TextPrimary else DividerGray,
                                        shape = CircleShape
                                    )
                                    .clickable {
                                        selectedWidgetTheme = theme
                                        AlertPreferences.setWidgetThemeKey(context, theme.key)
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
                        fontSize = 12.sp,
                        color = TextSecondary,
                        modifier = Modifier.padding(top = 4.dp)
                    )

                    HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp), color = DividerGray)

                    Text("Alert Ringtone", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = TextSecondary)
                    Spacer(modifier = Modifier.height(4.dp))
                    Surface(
                        color = BgGray,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                val intent = Intent(android.media.RingtoneManager.ACTION_RINGTONE_PICKER).apply {
                                    putExtra(android.media.RingtoneManager.EXTRA_RINGTONE_TYPE, android.media.RingtoneManager.TYPE_ALL)
                                    putExtra(android.media.RingtoneManager.EXTRA_RINGTONE_TITLE, "Select Reminder Ringtone")
                                    putExtra(android.media.RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
                                    putExtra(android.media.RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, true)
                                    val existing = selectedRingtoneUri?.let { Uri.parse(it) }
                                        ?: android.media.RingtoneManager.getDefaultUri(android.media.RingtoneManager.TYPE_ALARM)
                                    putExtra(android.media.RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, existing)
                                }
                                ringtonePickerLauncher.launch(intent)
                            }
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.MusicNote, contentDescription = null, tint = AccentBlue)
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(selectedRingtoneTitle, fontWeight = FontWeight.Medium, fontSize = 14.sp, color = TextPrimary)
                                Text("Tap to change ringtone", fontSize = 12.sp, color = TextSecondary)
                            }
                            Icon(Icons.Default.ChevronRight, contentDescription = null, tint = TextSecondary)
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))
                    Text("Vibration Pattern", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = TextSecondary)
                    Spacer(modifier = Modifier.height(4.dp))
                    AlertPreferences.VIBRATION_LABELS.forEachIndexed { idx, label ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    selectedVibIndex = idx
                                    AlertPreferences.setVibrationIndex(context, idx)
                                }
                                .padding(vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = selectedVibIndex == idx,
                                onClick = {
                                    selectedVibIndex = idx
                                    AlertPreferences.setVibrationIndex(context, idx)
                                }
                            )
                            Text(label, fontSize = 14.sp, color = TextPrimary)
                        }
                    }

                    HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp), color = DividerGray)

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                val next = !watchPulseEnabled
                                watchPulseEnabled = next
                                AlertPreferences.setWatchPulseEnabled(context, next)
                            }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Remind Every 8 Seconds on Watch", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = TextPrimary)
                            Text("Re-alerts Galaxy Watch until dismissed", fontSize = 12.sp, color = TextSecondary)
                        }
                        Switch(
                            checked = watchPulseEnabled,
                            onCheckedChange = { next ->
                                watchPulseEnabled = next
                                AlertPreferences.setWatchPulseEnabled(context, next)
                            }
                        )
                    }

                    HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp), color = DividerGray)

                    Text("Auto-Delete Completed Reminders After", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = TextSecondary)
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        retentionOptions.take(3).forEach { days ->
                            FilterChip(
                                selected = completedRetentionDays == days,
                                onClick = {
                                    completedRetentionDays = days
                                    AlertPreferences.setCompletedRetentionDays(context, days)
                                },
                                label = { Text("${days}d", fontSize = 12.sp) }
                            )
                        }
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        retentionOptions.drop(3).forEach { days ->
                            FilterChip(
                                selected = completedRetentionDays == days,
                                onClick = {
                                    completedRetentionDays = days
                                    AlertPreferences.setCompletedRetentionDays(context, days)
                                },
                                label = { Text(if (days == 0) "Never" else "${days}d", fontSize = 12.sp) }
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))
                    Text("Auto-Delete Recycle Bin Items After", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = TextSecondary)
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        retentionOptions.take(3).forEach { days ->
                            FilterChip(
                                selected = recycleRetentionDays == days,
                                onClick = {
                                    recycleRetentionDays = days
                                    AlertPreferences.setRecycleRetentionDays(context, days)
                                },
                                label = { Text("${days}d", fontSize = 12.sp) }
                            )
                        }
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        retentionOptions.drop(3).forEach { days ->
                            FilterChip(
                                selected = recycleRetentionDays == days,
                                onClick = {
                                    recycleRetentionDays = days
                                    AlertPreferences.setRecycleRetentionDays(context, days)
                                },
                                label = { Text(if (days == 0) "Never" else "${days}d", fontSize = 12.sp) }
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = {
                            FullScreenAlertActivity.startAlertEffects(context, selectedRingtoneUri, selectedVibIndex)
                            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                                FullScreenAlertActivity.stopAlertEffects()
                            }, 3000L)
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Default.VolumeUp, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Test Selected Ringtone & Vibration (3s)")
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    FullScreenAlertActivity.stopAlertEffects()
                    showSoundSettingsDialog = false
                }) {
                    Text("Done", color = AccentBlue, fontWeight = FontWeight.SemiBold)
                }
            }
        )
    }

    if (showEmptyRecycleDialog) {
        AlertDialog(
            onDismissRequest = { showEmptyRecycleDialog = false },
            containerColor = CardWhite,
            title = { Text("Empty Recycle Bin?", color = TextPrimary) },
            text = { Text("Permanently delete all ${deletedReminders.size} reminders in Recycle? This cannot be undone.", color = TextPrimary) },
            confirmButton = {
                TextButton(
                    onClick = {
                        scope.launch {
                            dao.emptyRecycleBin()
                            showEmptyRecycleDialog = false
                            ReminderWidgetProvider.notifyAllWidgets(context)
                            Toast.makeText(context, "Recycle Bin emptied", Toast.LENGTH_SHORT).show()
                        }
                    }
                ) {
                    Text("Empty Recycle", color = PastTimeOrange, fontWeight = FontWeight.SemiBold)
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
        AlertDialog(
            onDismissRequest = { showImportDialog = false },
            containerColor = CardWhite,
            title = { Text("Import Reminders (${importedCandidates.count { it.isSelected }})", color = TextPrimary) },
            text = {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        "Review extracted reminders from your screenshots:",
                        fontSize = 13.sp,
                        color = TextSecondary
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    LazyColumn(modifier = Modifier.heightIn(max = 340.dp)) {
                        items(importedCandidates, key = { it.id }) { item ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        importedCandidates = importedCandidates.map {
                                            if (it.id == item.id) it.copy(isSelected = !it.isSelected) else it
                                        }
                                    }
                                    .padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = item.isSelected,
                                    onCheckedChange = { checked ->
                                        importedCandidates = importedCandidates.map {
                                            if (it.id == item.id) it.copy(isSelected = checked) else it
                                        }
                                    }
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.title,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = TextPrimary,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val subParts = buildList {
                                        item.triggerTimeMillis?.let {
                                            val fmt = SimpleDateFormat("EEE, MMM d, yyyy h:mm a", Locale.getDefault())
                                            add(fmt.format(Date(it)))
                                        }
                                        if (item.repeatRule.unit != RepeatUnit.NONE) {
                                            add("Repeats every ${item.repeatRule.unit.label}")
                                        }
                                    }
                                    if (subParts.isNotEmpty()) {
                                        Text(
                                            text = subParts.joinToString(" • "),
                                            fontSize = 12.sp,
                                            color = AccentBlue
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val toImport = importedCandidates.filter { it.isSelected }
                        showImportDialog = false
                        scope.launch {
                            var count = 0
                            for (cand in toImport) {
                                val entity = ReminderEntity(
                                    title = cand.title,
                                    triggerTimeMillis = cand.triggerTimeMillis,
                                    repeatRuleJson = converters.repeatRuleToJson(cand.repeatRule),
                                    categoryId = selectedCategoryId ?: 1L,
                                    alertStrength = AlertStrength.STRONG.name
                                )
                                val newId = dao.insertReminder(entity)
                                if (entity.triggerTimeMillis != null && entity.triggerTimeMillis > System.currentTimeMillis()) {
                                    AlarmScheduler.scheduleReminder(context, entity.copy(id = newId))
                                }
                                count++
                            }
                            ReminderWidgetProvider.notifyAllWidgets(context)
                            Toast.makeText(context, "Imported $count reminders", Toast.LENGTH_SHORT).show()
                        }
                    }
                ) {
                    Text("Import Selected", color = AccentBlue, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showImportDialog = false }) {
                    Text("Cancel", color = TextSecondary)
                }
            }
        )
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
                isImporting = isImporting,
                focusQuickAddTrigger = focusQuickAddTrigger,
                converters = converters,
                onSelectCategory = { catId, completedFlag, recycleFlag ->
                    selectedCategoryId = catId
                    showCompleted = completedFlag
                    showRecycle = recycleFlag
                },
                onAddCategory = { name ->
                    scope.launch {
                        val newId = dao.insertCategory(
                            CategoryEntity(
                                name = name.trim(),
                                colorHex = 0xFF7E57C2,
                                iconType = "BELL"
                            )
                        )
                        selectedCategoryId = newId
                        showCompleted = false
                        showRecycle = false
                    }
                },
                onToggleComplete = { reminder ->
                    scope.launch {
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
                    if (!reminder.isDeleted) {
                        loadReminderIntoDraft(reminder)
                        currentScreen = AppScreen.DETAIL
                    }
                },
                onMoveToRecycle = { reminder ->
                    moveReminderToRecycle(reminder)
                },
                onRestoreFromRecycle = { reminder ->
                    restoreReminderFromRecycle(reminder)
                },
                onPermanentlyDelete = { reminder ->
                    permanentlyDeleteReminder(reminder)
                },
                onEmptyRecycle = {
                    if (deletedReminders.isNotEmpty()) {
                        showEmptyRecycleDialog = true
                    }
                },
                onQuickSave = { rawInput, catId ->
                    if (rawInput.isNotBlank()) {
                        val (parsedTitle, parsedTime) = ReminderImporter.parseVoiceInput(rawInput)
                        scope.launch {
                            val entity = ReminderEntity(
                                title = parsedTitle.ifBlank { rawInput.trim() },
                                triggerTimeMillis = parsedTime,
                                categoryId = catId,
                                alertStrength = AlertStrength.STRONG.name
                            )
                            val newId = dao.insertReminder(entity)
                            if (parsedTime != null && parsedTime > System.currentTimeMillis()) {
                                AlarmScheduler.scheduleReminder(context, entity.copy(id = newId))
                                val fmt = SimpleDateFormat("EEE, MMM d, h:mm a", Locale.getDefault())
                                Toast.makeText(context, "Scheduled for ${fmt.format(Date(parsedTime))}", Toast.LENGTH_SHORT).show()
                            }
                            ReminderWidgetProvider.notifyAllWidgets(context)
                        }
                    }
                },
                onExpandToFullEditor = { title, addChecklist, addTime, addPlace, imgUri, catId ->
                    val defaultTime = if (addTime) {
                        Calendar.getInstance().apply {
                            add(Calendar.HOUR_OF_DAY, 1)
                            set(Calendar.MINUTE, 0)
                            set(Calendar.SECOND, 0)
                        }.timeInMillis
                    } else null
                    val initialItems = if (addChecklist) listOf(ChecklistItem(text = "")) else emptyList()
                    openNewReminder(
                        initialTitle = title,
                        initialChecklist = initialItems,
                        initialTimeMillis = defaultTime,
                        initialPlace = if (addPlace) " " else "",
                        initialImageUri = imgUri,
                        initialCategoryId = catId
                    )
                },
                onVoiceCreate = { launchVoiceReminder() },
                onImportScreenshots = { screenshotPickerLauncher.launch("image/*") },
                onExportBackup = { exportBackupLauncher.launch("myreminder_backup.json") },
                onImportBackup = { importBackupLauncher.launch(arrayOf("application/json", "*/*")) },
                onOpenSoundSettings = { showSoundSettingsDialog = true },
                onOpenAbout = { showAboutDialog = true }
            )
        }

        AppScreen.EDIT -> {
            CreateEditScreen(
                isEditing = editingId != null,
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
                placeName = draftPlace,
                onPlaceNameChange = { draftPlace = it },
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
                    currentScreen = if (editingId != null) AppScreen.DETAIL else AppScreen.HOME
                },
                onSave = { saveDraftReminder() }
            )
        }

        AppScreen.REPEAT -> {
            RepeatScreen(
                baseTimeMillis = draftTriggerMillis ?: System.currentTimeMillis(),
                currentRule = draftRepeatRule,
                onSaveRule = { newRule ->
                    draftRepeatRule = newRule
                    currentScreen = AppScreen.EDIT
                },
                onBack = { currentScreen = AppScreen.EDIT }
            )
        }

        AppScreen.DETAIL -> {
            DetailScreen(
                title = draftTitle,
                checklist = draftChecklist,
                imageUri = draftImageUri,
                triggerMillis = draftTriggerMillis,
                isAllDay = draftIsAllDay,
                placeName = draftPlace,
                categoryName = categories.firstOrNull { it.id == draftCategoryId }?.name ?: "My reminders",
                categoryColor = categories.firstOrNull { it.id == draftCategoryId }?.colorHex ?: 0xFFFF9800,
                alertStrength = draftAlertStrength,
                repeatRule = draftRepeatRule,
                isStarred = draftIsStarred,
                lastModifiedMillis = draftLastModified,
                onToggleStar = {
                    draftIsStarred = !draftIsStarred
                    editingId?.let { id ->
                        scope.launch {
                            dao.getReminderById(id)?.let {
                                dao.updateReminder(it.copy(isStarred = draftIsStarred))
                                ReminderWidgetProvider.notifyAllWidgets(context)
                            }
                        }
                    }
                },
                onToggleChecklistItem = { itemId ->
                    draftChecklist = draftChecklist.map {
                        if (it.id == itemId) it.copy(isChecked = !it.isChecked) else it
                    }
                    editingId?.let { id ->
                        scope.launch {
                            dao.getReminderById(id)?.let {
                                dao.updateReminder(
                                    it.copy(
                                        checklistJson = converters.checklistToJson(draftChecklist),
                                        lastModifiedMillis = System.currentTimeMillis()
                                    )
                                )
                                ReminderWidgetProvider.notifyAllWidgets(context)
                            }
                        }
                    }
                },
                onQuickReschedule = { newMillis ->
                    editingId?.let { id -> rescheduleReminderTime(id, newMillis) }
                },
                onBack = { currentScreen = AppScreen.HOME },
                onComplete = {
                    editingId?.let { id ->
                        scope.launch {
                            val now = System.currentTimeMillis()
                            dao.getReminderById(id)?.let {
                                dao.updateReminder(
                                    it.copy(
                                        isCompleted = true,
                                        completedAtMillis = now,
                                        lastModifiedMillis = now
                                    )
                                )
                                AlarmScheduler.cancelReminder(context, id)
                                ReminderWidgetProvider.notifyAllWidgets(context)
                            }
                            currentScreen = AppScreen.HOME
                        }
                    }
                },
                onEdit = { currentScreen = AppScreen.EDIT },
                onShare = {
                    val newline = Character.toString(10.toChar())
                    val shareText = buildString {
                        append(draftTitle)
                        if (draftChecklist.isNotEmpty()) {
                            append(newline)
                            draftChecklist.forEach {
                                append(if (it.isChecked) "[x] " else "[ ] ")
                                append(it.text).append(newline)
                            }
                        }
                        draftTriggerMillis?.let {
                            val fmt = SimpleDateFormat("EEE, MMM d, h:mm a", Locale.getDefault())
                            append(newline).append("Time: ").append(fmt.format(Date(it)))
                        }
                    }
                    val sendIntent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, shareText)
                    }
                    context.startActivity(Intent.createChooser(sendIntent, "Share reminder"))
                },
                onDelete = {
                    editingId?.let { id ->
                        scope.launch {
                            dao.getReminderById(id)?.let {
                                moveReminderToRecycle(it)
                            }
                            currentScreen = AppScreen.HOME
                        }
                    }
                }
            )
        }
    }
}
