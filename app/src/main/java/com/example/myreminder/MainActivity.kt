package com.example.myreminder

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognizerIntent
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoDelete
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Vibration
import androidx.compose.material.icons.outlined.Watch
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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

val BgGray = Color(0xFFF6F6F6)
val CardWhite = Color(0xFFFFFFFF)
val AccentBlue = Color(0xFF2962FF)
val TextPrimary = Color(0xFF1A1A1A)
val TextSecondary = Color(0xFF6E6E73)
val PastTimeOrange = Color(0xFFD84315)
val DividerGray = Color(0xFFECECEC)

enum class AppScreen {
    HOME,
    EDIT,
    DETAIL,
    REPEAT
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AlarmScheduler.createNotificationChannels(this)

        val openQuickAdd = intent?.getBooleanExtra(ReminderWidgetProvider.EXTRA_OPEN_QUICK_ADD, false) ?: false
        val openReminderId = intent?.getLongExtra(AlarmScheduler.EXTRA_REMINDER_ID, -1L) ?: -1L

        setContent {
            MaterialTheme(
                colorScheme = lightColorScheme(
                    primary = AccentBlue,
                    background = BgGray,
                    surface = CardWhite
                )
            ) {
                MyReminderApp(
                    initialOpenQuickAdd = openQuickAdd,
                    initialReminderId = openReminderId
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MyReminderApp(
    initialOpenQuickAdd: Boolean = false,
    initialReminderId: Long = -1L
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

        val now = System.currentTimeMillis()
        val dayMs = 24L * 60L * 60L * 1000L
        val completedDays = AlertPreferences.getCompletedRetentionDays(context)
        if (completedDays > 0) {
            dao.purgeOldCompletedReminders(now - completedDays * dayMs)
        }
        val deletedDays = AlertPreferences.getDeletedRetentionDays(context)
        if (deletedDays > 0) {
            dao.purgeOldDeletedReminders(now - deletedDays * dayMs)
        }
    }

    val activeReminders by dao.getActiveReminders().collectAsState(initial = emptyList())
    val completedReminders by dao.getCompletedReminders().collectAsState(initial = emptyList())
    val deletedReminders by dao.getDeletedReminders().collectAsState(initial = emptyList())
    val categories by dao.getAllCategories().collectAsState(initial = emptyList())

    // Refresh home screen widget whenever active reminders change
    LaunchedEffect(activeReminders) {
        ReminderWidgetProvider.updateAllWidgets(context)
    }

    var currentScreen by remember { mutableStateOf(AppScreen.HOME) }
    var selectedCategoryId by remember { mutableStateOf<Long?>(1L) }
    var showCompleted by remember { mutableStateOf(false) }
    var showRecycle by remember { mutableStateOf(false) }
    var focusQuickAddTrigger by remember { mutableStateOf(if (initialOpenQuickAdd) 1 else 0) }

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

    LaunchedEffect(initialReminderId) {
        if (initialReminderId > 0L) {
            dao.getReminderById(initialReminderId)?.let { target ->
                loadReminderIntoDraft(target)
                currentScreen = AppScreen.DETAIL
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

    var importedCandidates by remember { mutableStateOf<List<ImportedReminderCandidate>>(emptyList()) }
    var showImportDialog by remember { mutableStateOf(false) }
    var isImporting by remember { mutableStateOf(false) }
    var showEmptyRecycleDialog by remember { mutableStateOf(false) }
    var showAboutDialog by remember { mutableStateOf(false) }

    // Settings & Sound state
    var showSoundSettingsDialog by remember { mutableStateOf(false) }
    var selectedRingtoneTitle by remember { mutableStateOf(AlertPreferences.getRingtoneTitle(context)) }
    var selectedVibration by remember { mutableStateOf(AlertPreferences.getVibrationPattern(context)) }
    var watchContinuousPulse by remember { mutableStateOf(AlertPreferences.isWatchContinuousPulseEnabled(context)) }
    var completedRetentionDays by remember { mutableStateOf(AlertPreferences.getCompletedRetentionDays(context)) }
    var deletedRetentionDays by remember { mutableStateOf(AlertPreferences.getDeletedRetentionDays(context)) }

    val retentionOptions = listOf(
        7 to "7 days",
        14 to "14 days",
        30 to "30 days",
        60 to "60 days",
        90 to "90 days",
        0 to "Never"
    )

    val ringtonePickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            @Suppress("DEPRECATION")
            val pickedUri: Uri? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                result.data?.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri::class.java)
            } else {
                result.data?.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
            }
            AlertPreferences.setRingtoneUri(context, pickedUri)
            selectedRingtoneTitle = AlertPreferences.getRingtoneTitle(context)
            AlarmScheduler.createNotificationChannels(context)
        }
    }

    fun openSystemRingtonePicker() {
        val currentUri = AlertPreferences.getRingtoneUri(context)
        val intent = Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
            putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALL)
            putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, "Select Reminder Ringtone")
            putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, true)
            putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
            putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, currentUri)
        }
        try {
            ringtonePickerLauncher.launch(intent)
        } catch (_: Exception) {
            Toast.makeText(context, "Unable to open ringtone picker", Toast.LENGTH_SHORT).show()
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
            if (savedEntity.triggerTimeMillis != null && savedEntity.triggerTimeMillis > now) {
                AlarmScheduler.scheduleReminder(context, savedEntity)
            } else {
                AlarmScheduler.cancelReminder(context, savedEntity.id)
            }
            ReminderWidgetProvider.updateAllWidgets(context)
            currentScreen = AppScreen.HOME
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
                AlarmScheduler.scheduleReminder(context, updated)
                ReminderWidgetProvider.updateAllWidgets(context)
                if (editingId == reminderId) {
                    draftTriggerMillis = newTimeMillis
                    draftLastModified = updated.lastModifiedMillis
                }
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
                    val now = System.currentTimeMillis()
                    for (item in restored) {
                        val copy = item.copy(id = 0L)
                        val newId = dao.insertReminder(copy)
                        if (!copy.isCompleted && !copy.isDeleted && copy.triggerTimeMillis != null && copy.triggerTimeMillis > now) {
                            AlarmScheduler.scheduleReminder(context, copy.copy(id = newId))
                        }
                        count++
                    }
                    ReminderWidgetProvider.updateAllWidgets(context)
                    Toast.makeText(context, "Restored $count reminders", Toast.LENGTH_SHORT).show()
                } catch (_: Exception) {
                    Toast.makeText(context, "Invalid backup file", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    if (showAboutDialog) {
        AlertDialog(
            onDismissRequest = { showAboutDialog = false },
            title = { Text("About MyReminder", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Version ${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = AccentBlue
                    )
                    Text(
                        text = "Package: ${BuildConfig.APPLICATION_ID}",
                        fontSize = 13.sp,
                        color = TextSecondary
                    )
                    HorizontalDivider(color = DividerGray)
                    Text(
                        text = "Features included:",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary
                    )
                    Text(
                        text = "• Custom categories, checklists & recurring rules
" +
                                "• Light, Medium & Strong full-screen alerts
" +
                                "• Custom ringtone, vibration & Galaxy Watch 8s pulse
" +
                                "• Voice dictation & screenshot OCR migration
" +
                                "• Recycle Bin with auto-delete retention & JSON backup
" +
                                "• Home Screen Widget with Quick Add",
                        fontSize = 13.sp,
                        color = TextSecondary
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showAboutDialog = false }) {
                    Text("Close", fontWeight = FontWeight.Bold, color = AccentBlue)
                }
            }
        )
    }

    if (showSoundSettingsDialog) {
        AlertDialog(
            onDismissRequest = {
                FullScreenAlertActivity.stopAlertEffects(context.applicationContext)
                showSoundSettingsDialog = false
            },
            title = { Text("Settings & Sound", fontWeight = FontWeight.Bold) },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = BgGray,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { openSystemRingtonePicker() }
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Outlined.MusicNote, contentDescription = null, tint = AccentBlue)
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Ringtone", fontSize = 13.sp, color = TextSecondary)
                                Text(
                                    text = selectedRingtoneTitle,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Text("Change", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = AccentBlue)
                        }
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.Vibration, contentDescription = null, tint = AccentBlue, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Vibration Pattern", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        VibrationPatternOption.entries.forEach { option ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        selectedVibration = option
                                        AlertPreferences.setVibrationPattern(context, option)
                                        AlarmScheduler.createNotificationChannels(context)
                                    }
                                    .padding(vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(
                                    selected = selectedVibration == option,
                                    onClick = {
                                        selectedVibration = option
                                        AlertPreferences.setVibrationPattern(context, option)
                                        AlarmScheduler.createNotificationChannels(context)
                                    }
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(option.label, fontSize = 14.sp, color = TextPrimary)
                            }
                        }
                    }

                    HorizontalDivider(color = DividerGray)

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                val next = !watchContinuousPulse
                                watchContinuousPulse = next
                                AlertPreferences.setWatchContinuousPulseEnabled(context, next)
                            },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Outlined.Watch, contentDescription = null, tint = AccentBlue, modifier = Modifier.size(20.dp))
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Remind Every 8 Seconds on Watch", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                            Text(
                                "Re-alerts Galaxy Watch every 8s until dismissed or snoozed",
                                fontSize = 12.sp,
                                color = TextSecondary
                            )
                        }
                        Switch(
                            checked = watchContinuousPulse,
                            onCheckedChange = { checked ->
                                watchContinuousPulse = checked
                                AlertPreferences.setWatchContinuousPulseEnabled(context, checked)
                            }
                        )
                    }

                    OutlinedButton(
                        onClick = {
                            FullScreenAlertActivity.stopAlertEffects(context.applicationContext)
                            FullScreenAlertActivity.startAlertEffects(context.applicationContext, -1L)
                            Handler(Looper.getMainLooper()).postDelayed({
                                FullScreenAlertActivity.stopAlertEffects(context.applicationContext)
                            }, 3_000L)
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Outlined.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Test Ringtone & Vibration (3s)", fontSize = 13.sp)
                    }

                    HorizontalDivider(color = DividerGray)

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.AutoDelete, contentDescription = null, tint = AccentBlue, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Auto-delete Completed After", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        retentionOptions.forEach { (days, label) ->
                            FilterChip(
                                selected = completedRetentionDays == days,
                                onClick = {
                                    completedRetentionDays = days
                                    AlertPreferences.setCompletedRetentionDays(context, days)
                                    if (days > 0) {
                                        scope.launch {
                                            val cutoff = System.currentTimeMillis() - days * 24L * 60L * 60L * 1000L
                                            dao.purgeOldCompletedReminders(cutoff)
                                        }
                                    }
                                },
                                label = { Text(label, fontSize = 12.sp) }
                            )
                        }
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.AutoDelete, contentDescription = null, tint = PastTimeOrange, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Auto-delete Recycle Items After", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        retentionOptions.forEach { (days, label) ->
                            FilterChip(
                                selected = deletedRetentionDays == days,
                                onClick = {
                                    deletedRetentionDays = days
                                    AlertPreferences.setDeletedRetentionDays(context, days)
                                    if (days > 0) {
                                        scope.launch {
                                            val cutoff = System.currentTimeMillis() - days * 24L * 60L * 60L * 1000L
                                            dao.purgeOldDeletedReminders(cutoff)
                                        }
                                    }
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
                        FullScreenAlertActivity.stopAlertEffects(context.applicationContext)
                        showSoundSettingsDialog = false
                    }
                ) {
                    Text("Done", fontWeight = FontWeight.Bold, color = AccentBlue)
                }
            }
        )
    }

    if (showEmptyRecycleDialog) {
        AlertDialog(
            onDismissRequest = { showEmptyRecycleDialog = false },
            title = { Text("Empty Recycle?") },
            text = { Text("This will permanently delete all ${deletedReminders.size} items in Recycle. This cannot be undone.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        scope.launch {
                            dao.emptyRecycleBin()
                            showEmptyRecycleDialog = false
                            Toast.makeText(context, "Recycle emptied", Toast.LENGTH_SHORT).show()
                        }
                    }
                ) {
                    Text("Delete Forever", color = PastTimeOrange, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showEmptyRecycleDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showImportDialog) {
        AlertDialog(
            onDismissRequest = { showImportDialog = false },
            title = { Text("Import Reminders (${importedCandidates.count { it.isSelected }})") },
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
                            val now = System.currentTimeMillis()
                            for (cand in toImport) {
                                val entity = ReminderEntity(
                                    title = cand.title,
                                    triggerTimeMillis = cand.triggerTimeMillis,
                                    repeatRuleJson = converters.repeatRuleToJson(cand.repeatRule),
                                    categoryId = selectedCategoryId ?: 1L,
                                    alertStrength = AlertStrength.STRONG.name
                                )
                                val newId = dao.insertReminder(entity)
                                if (entity.triggerTimeMillis != null && entity.triggerTimeMillis > now) {
                                    AlarmScheduler.scheduleReminder(context, entity.copy(id = newId))
                                }
                                count++
                            }
                            ReminderWidgetProvider.updateAllWidgets(context)
                            Toast.makeText(context, "Imported $count reminders", Toast.LENGTH_SHORT).show()
                        }
                    }
                ) {
                    Text("Import Selected", fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showImportDialog = false }) {
                    Text("Cancel")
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
                converters = converters,
                isImporting = isImporting,
                focusQuickAddTrigger = focusQuickAddTrigger,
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
                        val nextCompleted = !reminder.isCompleted
                        val now = System.currentTimeMillis()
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
                        ReminderWidgetProvider.updateAllWidgets(context)
                    }
                },
                onOpenDetail = { reminder ->
                    loadReminderIntoDraft(reminder)
                    currentScreen = AppScreen.DETAIL
                },
                onMoveToRecycle = { reminder ->
                    scope.launch {
                        val now = System.currentTimeMillis()
                        dao.updateReminder(
                            reminder.copy(
                                isDeleted = true,
                                deletedAtMillis = now,
                                lastModifiedMillis = now
                            )
                        )
                        AlarmScheduler.cancelReminder(context, reminder.id)
                        ReminderWidgetProvider.updateAllWidgets(context)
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
                        dao.updateReminder(restored)
                        if (!restored.isCompleted && restored.triggerTimeMillis != null && restored.triggerTimeMillis > now) {
                            AlarmScheduler.scheduleReminder(context, restored)
                        }
                        ReminderWidgetProvider.updateAllWidgets(context)
                        Toast.makeText(context, "Restored reminder", Toast.LENGTH_SHORT).show()
                    }
                },
                onDeleteForever = { reminder ->
                    scope.launch {
                        AlarmScheduler.cancelReminder(context, reminder.id)
                        dao.deleteReminder(reminder)
                        ReminderWidgetProvider.updateAllWidgets(context)
                        Toast.makeText(context, "Deleted forever", Toast.LENGTH_SHORT).show()
                    }
                },
                onEmptyRecycleBinClick = { showEmptyRecycleDialog = true },
                onQuickSave = { rawInput, catId ->
                    if (rawInput.isNotBlank()) {
                        val (parsedTitle, parsedTime) = ReminderImporter.parseVoiceInput(rawInput)
                        scope.launch {
                            val now = System.currentTimeMillis()
                            val entity = ReminderEntity(
                                title = parsedTitle.ifBlank { rawInput.trim() },
                                triggerTimeMillis = parsedTime,
                                categoryId = catId,
                                alertStrength = AlertStrength.STRONG.name
                            )
                            val newId = dao.insertReminder(entity)
                            if (parsedTime != null && parsedTime > now) {
                                AlarmScheduler.scheduleReminder(context, entity.copy(id = newId))
                                val fmt = SimpleDateFormat("EEE, MMM d, h:mm a", Locale.getDefault())
                                Toast.makeText(context, "Scheduled for ${fmt.format(Date(parsedTime))}", Toast.LENGTH_SHORT).show()
                            }
                            ReminderWidgetProvider.updateAllWidgets(context)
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
                onVoiceInputClick = { launchVoiceReminder() },
                onImportScreenshotsClick = { screenshotPickerLauncher.launch("image/*") },
                onExportBackupClick = { exportBackupLauncher.launch("myreminder_backup.json") },
                onRestoreBackupClick = { importBackupLauncher.launch(arrayOf("application/json", "*/*")) },
                onSoundVibrationSettingsClick = {
                    selectedRingtoneTitle = AlertPreferences.getRingtoneTitle(context)
                    selectedVibration = AlertPreferences.getVibrationPattern(context)
                    watchContinuousPulse = AlertPreferences.isWatchContinuousPulseEnabled(context)
                    completedRetentionDays = AlertPreferences.getCompletedRetentionDays(context)
                    deletedRetentionDays = AlertPreferences.getDeletedRetentionDays(context)
                    showSoundSettingsDialog = true
                },
                onAboutClick = { showAboutDialog = true }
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
                                ReminderWidgetProvider.updateAllWidgets(context)
                            }
                            currentScreen = AppScreen.HOME
                        }
                    }
                },
                onEdit = { currentScreen = AppScreen.EDIT },
                onShare = {
                    val shareText = buildString {
                        append(draftTitle)
                        if (draftChecklist.isNotEmpty()) {
                            append("\n")
                            draftChecklist.forEach {
                                append(if (it.isChecked) "[x] " else "[ ] ")
                                append(it.text).append("\n")
                            }
                        }
                        draftTriggerMillis?.let {
                            val fmt = SimpleDateFormat("EEE, MMM d, h:mm a", Locale.getDefault())
                            append("\nTime: ").append(fmt.format(Date(it)))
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
                            val now = System.currentTimeMillis()
                            dao.getReminderById(id)?.let {
                                dao.updateReminder(
                                    it.copy(
                                        isDeleted = true,
                                        deletedAtMillis = now,
                                        lastModifiedMillis = now
                                    )
                                )
                                AlarmScheduler.cancelReminder(context, id)
                                ReminderWidgetProvider.updateAllWidgets(context)
                            }
                            Toast.makeText(context, "Moved to Recycle", Toast.LENGTH_SHORT).show()
                            currentScreen = AppScreen.HOME
                        }
                    }
                }
            )
        }
    }
}
