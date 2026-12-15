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
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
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

    var importCandidates by remember { mutableStateOf<List<ImportedReminderCandidate>>(emptyList()) }
    var showImportDialog by remember { mutableStateOf(false) }
    var isScanningScreenshots by remember { mutableStateOf(false) }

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

    val voiceLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val matches = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
            val spokenText = matches?.firstOrNull().orEmpty()
            if (spokenText.isNotBlank()) {
                val (parsedTitle, parsedTime) = ReminderImporter.parseVoiceInput(spokenText)
                openNewReminder(
                    initialTitle = parsedTitle,
                    initialTimeMillis = parsedTime
                )
            }
        }
    }

    fun launchVoiceInput() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Speak your reminder (e.g., Call John tomorrow at 5 PM)")
        }
        try {
            voiceLauncher.launch(intent)
        } catch (e: Exception) {
            Toast.makeText(context, "Voice recognition unavailable on this device", Toast.LENGTH_SHORT).show()
        }
    }

    val audioPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            launchVoiceInput()
        } else {
            Toast.makeText(context, "Microphone permission is needed for voice reminders", Toast.LENGTH_SHORT).show()
        }
    }

    fun startVoiceReminder() {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO)
            == PackageManager.PERMISSION_GRANTED
        ) {
            launchVoiceInput()
        } else {
            audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    val screenshotPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetMultipleContents()
    ) { uris: List<Uri> ->
        if (uris.isNotEmpty()) {
            isScanningScreenshots = true
            scope.launch {
                val extracted = ReminderImporter.extractRemindersFromScreenshots(context, uris)
                isScanningScreenshots = false
                if (extracted.isEmpty()) {
                    Toast.makeText(context, "No reminder text detected in selected images", Toast.LENGTH_SHORT).show()
                } else {
                    importCandidates = extracted
                    showImportDialog = true
                }
            }
        }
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

    when (currentScreen) {
        AppScreen.HOME -> {
            Column(modifier = Modifier.fillMaxSize().background(BgGray)) {
                Surface(
                    color = CardWhite,
                    shadowElevation = 1.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .statusBarsPadding()
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FilledTonalButton(
                            onClick = { startVoiceReminder() },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Default.Mic, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Voice Note", fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        }

                        FilledTonalButton(
                            onClick = { screenshotPickerLauncher.launch("image/*") },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp),
                            enabled = !isScanningScreenshots
                        ) {
                            Icon(Icons.Default.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                if (isScanningScreenshots) "Scanning..." else "Import Shots",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium
                            )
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
                        onQuickSave = { title, catId ->
                            if (title.isNotBlank()) {
                                scope.launch {
                                    dao.insertReminder(
                                        ReminderEntity(
                                            title = title.trim(),
                                            categoryId = catId,
                                            alertStrength = AlertStrength.STRONG.name
                                        )
                                    )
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
                onCancel = { currentScreen = AppScreen.HOME },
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
                            append("Time: ").append(fmt.format(Date(it)))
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

    if (showImportDialog) {
        AlertDialog(
            onDismissRequest = { showImportDialog = false },
            title = { Text("Import Extracted Reminders", fontWeight = FontWeight.Bold) },
            text = {
                LazyColumn(modifier = Modifier.heightIn(max = 360.dp)) {
                    items(importCandidates, key = { it.id }) { candidate ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    importCandidates = importCandidates.map {
                                        if (it.id == candidate.id) it.copy(isSelected = !it.isSelected) else it
                                    }
                                }
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = candidate.isSelected,
                                onCheckedChange = { checked ->
                                    importCandidates = importCandidates.map {
                                        if (it.id == candidate.id) it.copy(isSelected = checked) else it
                                    }
                                }
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(candidate.title, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                                candidate.triggerTimeMillis?.let { millis ->
                                    val fmt = SimpleDateFormat("EEE, MMM d, h:mm a", Locale.getDefault())
                                    Text(fmt.format(Date(millis)), fontSize = 12.sp, color = AccentBlue)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val selectedItems = importCandidates.filter { it.isSelected }
                        val targetCatId = selectedCategoryId ?: 1L
                        scope.launch {
                            selectedItems.forEach { item ->
                                val entity = ReminderEntity(
                                    title = item.title,
                                    triggerTimeMillis = item.triggerTimeMillis,
                                    categoryId = targetCatId,
                                    alertStrength = AlertStrength.STRONG.name
                                )
                                val newId = dao.insertReminder(entity)
                                if (item.triggerTimeMillis != null) {
                                    AlarmScheduler.scheduleReminder(context, entity.copy(id = newId))
                                }
                            }
                            showImportDialog = false
                            Toast.makeText(
                                context,
                                "Imported ${selectedItems.size} reminder(s)",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    }
                ) {
                    Text("Import Selected")
                }
            },
            dismissButton = {
                TextButton(onClick = { showImportDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}
