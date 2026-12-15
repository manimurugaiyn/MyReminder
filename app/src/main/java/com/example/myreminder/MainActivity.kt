package com.example.myreminder

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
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

        setContent {
            MaterialTheme(
                colorScheme = lightColorScheme(
                    primary = AccentBlue,
                    background = BgGray,
                    surface = CardWhite
                )
            ) {
                MyReminderApp()
            }
        }
    }
}

@Composable
fun MyReminderApp() {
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
    }

    val activeReminders by dao.getActiveReminders().collectAsState(initial = emptyList())
    val completedReminders by dao.getCompletedReminders().collectAsState(initial = emptyList())
    val categories by dao.getAllCategories().collectAsState(initial = emptyList())

    var currentScreen by remember { mutableStateOf(AppScreen.HOME) }
    var selectedCategoryId by remember { mutableStateOf<Long?>(1L) }
    var showCompleted by remember { mutableStateOf(false) }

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

    // Handle system Back swipe / Back button so it navigates between screens instead of exiting
    BackHandler(enabled = currentScreen != AppScreen.HOME) {
        currentScreen = when (currentScreen) {
            AppScreen.REPEAT -> AppScreen.EDIT
            AppScreen.EDIT -> if (editingId != null) AppScreen.DETAIL else AppScreen.HOME
            AppScreen.DETAIL -> AppScreen.HOME
            AppScreen.HOME -> AppScreen.HOME
        }
    }

    // Screenshot OCR import state
    var importedCandidates by remember { mutableStateOf<List<ImportedReminderCandidate>>(emptyList()) }
    var showImportDialog by remember { mutableStateOf(false) }
    var isImporting by remember { mutableStateOf(false) }
    var showClearAllDialog by remember { mutableStateOf(false) }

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
            createdAtMillis = draftCreatedAt,
            lastModifiedMillis = now
        )
        scope.launch {
            val savedId = dao.insertReminder(entity)
            val savedEntity = entity.copy(id = if (entity.id == 0L) savedId else entity.id)
            if (savedEntity.triggerTimeMillis != null) {
                AlarmScheduler.scheduleReminder(context, savedEntity)
            } else {
                AlarmScheduler.cancelReminder(context, savedEntity.id)
            }
            currentScreen = AppScreen.HOME
        }
    }

    fun rescheduleReminderTime(reminderId: Long, newTimeMillis: Long) {
        scope.launch {
            dao.getReminderById(reminderId)?.let { existing ->
                val updated = existing.copy(
                    triggerTimeMillis = newTimeMillis,
                    isCompleted = false,
                    lastModifiedMillis = System.currentTimeMillis()
                )
                dao.updateReminder(updated)
                AlarmScheduler.scheduleReminder(context, updated)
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

    // Export / Import JSON backup so reminders can be preserved across reinstalls
    val exportBackupLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                try {
                    val allItems = activeReminders + completedReminders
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
                        if (!copy.isCompleted && copy.triggerTimeMillis != null && copy.triggerTimeMillis > System.currentTimeMillis()) {
                            AlarmScheduler.scheduleReminder(context, copy.copy(id = newId))
                        }
                        count++
                    }
                    Toast.makeText(context, "Restored $count reminders", Toast.LENGTH_SHORT).show()
                } catch (_: Exception) {
                    Toast.makeText(context, "Invalid backup file", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    if (showClearAllDialog) {
        AlertDialog(
            onDismissRequest = { showClearAllDialog = false },
            title = { Text("Clear all active reminders?") },
            text = { Text("This deletes all ${activeReminders.size} active reminders so you can start fresh or re-import cleanly.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        scope.launch {
                            activeReminders.forEach {
                                AlarmScheduler.cancelReminder(context, it.id)
                                dao.deleteReminder(it)
                            }
                            showClearAllDialog = false
                            Toast.makeText(context, "Cleared active reminders", Toast.LENGTH_SHORT).show()
                        }
                    }
                ) {
                    Text("Clear All", color = PastTimeOrange, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearAllDialog = false }) {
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
            Column(modifier = Modifier.fillMaxSize()) {
                Surface(
                    color = CardWhite,
                    shadowElevation = 1.dp
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .statusBarsPadding()
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FilledTonalButton(
                            onClick = { launchVoiceReminder() },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Default.Mic, contentDescription = "Voice Reminder", modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Voice", fontSize = 12.sp, maxLines = 1)
                        }

                        FilledTonalButton(
                            onClick = { screenshotPickerLauncher.launch("image/*") },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp),
                            enabled = !isImporting,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Default.PhotoLibrary, contentDescription = "Import Screenshots", modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(if (isImporting) "Scanning..." else "Import", fontSize = 12.sp, maxLines = 1)
                        }

                        IconButton(
                            onClick = { exportBackupLauncher.launch("myreminder_backup.json") },
                            modifier = Modifier.size(36.dp)
                        ) {
                            Icon(Icons.Default.UploadFile, contentDescription = "Export Backup", tint = AccentBlue, modifier = Modifier.size(20.dp))
                        }

                        IconButton(
                            onClick = { importBackupLauncher.launch(arrayOf("application/json", "*/*")) },
                            modifier = Modifier.size(36.dp)
                        ) {
                            Icon(Icons.Default.DownloadForOffline, contentDescription = "Restore Backup", tint = AccentBlue, modifier = Modifier.size(20.dp))
                        }

                        if (activeReminders.isNotEmpty()) {
                            IconButton(
                                onClick = { showClearAllDialog = true },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(Icons.Default.DeleteSweep, contentDescription = "Clear All", tint = PastTimeOrange, modifier = Modifier.size(20.dp))
                            }
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f)) {
                    HomeScreen(
                        activeReminders = activeReminders,
                        completedReminders = completedReminders,
                        categories = categories,
                        selectedCategoryId = selectedCategoryId,
                        showCompleted = showCompleted,
                        converters = converters,
                        onSelectCategory = { catId, completedFlag ->
                            selectedCategoryId = catId
                            showCompleted = completedFlag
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
                            }
                        },
                        onToggleComplete = { reminder ->
                            scope.launch {
                                val nextCompleted = !reminder.isCompleted
                                val updated = reminder.copy(
                                    isCompleted = nextCompleted,
                                    lastModifiedMillis = System.currentTimeMillis()
                                )
                                dao.updateReminder(updated)
                                if (nextCompleted) {
                                    AlarmScheduler.cancelReminder(context, updated.id)
                                } else if (updated.triggerTimeMillis != null) {
                                    AlarmScheduler.scheduleReminder(context, updated)
                                }
                            }
                        },
                        onOpenDetail = { reminder ->
                            loadReminderIntoDraft(reminder)
                            currentScreen = AppScreen.DETAIL
                        },
                        onQuickSave = { rawInput, catId ->
                            if (rawInput.isNotBlank()) {
                                // Natural-language quick add: e.g. "Pay electricity tomorrow at 9 am"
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
                        }
                    )
                }
            }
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
                            dao.getReminderById(id)?.let {
                                dao.updateReminder(
                                    it.copy(
                                        isCompleted = true,
                                        lastModifiedMillis = System.currentTimeMillis()
                                    )
                                )
                                AlarmScheduler.cancelReminder(context, id)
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
                            dao.getReminderById(id)?.let {
                                dao.deleteReminder(it)
                                AlarmScheduler.cancelReminder(context, id)
                            }
                            currentScreen = AppScreen.HOME
                        }
                    }
                }
            )
        }
    }
}
