package com.example.myreminder

import android.Manifest
import android.app.TimePickerDialog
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.*

var BgGray by mutableStateOf(Color(0xFFF6F7F9))
var CardWhite by mutableStateOf(Color(0xFFFFFFFF))
var TextPrimary by mutableStateOf(Color(0xFF1C1C1E))
var TextSecondary by mutableStateOf(Color(0xFF6E6E73))
var DividerGray by mutableStateOf(Color(0xFFE5E5EA))
var PastTimeOrange by mutableStateOf(Color(0xFFE65100))
val AccentBlue = Color(0xFF2979FF)

fun applyPalette(isDark: Boolean) {
    if (isDark) {
        BgGray = Color(0xFF121214)
        CardWhite = Color(0xFF1E1E22)
        TextPrimary = Color(0xFFF2F2F7)
        TextSecondary = Color(0xFFAEAEB2)
        DividerGray = Color(0xFF2C2C30)
        PastTimeOrange = Color(0xFFFF8A50)
    } else {
        BgGray = Color(0xFFF6F7F9)
        CardWhite = Color(0xFFFFFFFF)
        TextPrimary = Color(0xFF1C1C1E)
        TextSecondary = Color(0xFF6E6E73)
        DividerGray = Color(0xFFE5E5EA)
        PastTimeOrange = Color(0xFFE65100)
    }
}

data class ImportCandidate(
    val title: String,
    val triggerTimeMillis: Long?,
    val repeatRule: RepeatRule
)

fun alertStrengthFromString(value: String?): AlertStrength =
    runCatching { AlertStrength.valueOf(value ?: "") }.getOrDefault(AlertStrength.STRONG)

private fun stringListToJsonArray(items: List<String>): JSONArray = JSONArray().apply {
    items.forEach { put(it) }
}

private fun jsonArrayToStringList(arr: JSONArray?): List<String> {
    if (arr == null) return emptyList()
    return (0 until arr.length()).mapNotNull { idx ->
        if (arr.isNull(idx)) null else arr.optString(idx)
    }
}

private fun notificationRuleToJson(rule: NotificationRule): JSONObject = JSONObject().apply {
    put("id", rule.id)
    put("name", rule.name)
    put("enabled", rule.enabled)
    put("packageName", rule.packageName)
    put("appLabel", rule.appLabel)
    put("keywords", stringListToJsonArray(rule.keywords))
    put("matchAll", rule.matchAll)
    put("excludeKeywords", stringListToJsonArray(rule.excludeKeywords))
    put("titleTemplate", rule.titleTemplate)
    put("delayMinutes", rule.delayMinutes)
    put("repeatInterval", rule.repeatInterval)
    put("repeatUnit", rule.repeatUnit)
    put("alertStrength", rule.alertStrength)
    put("dedupeMinutes", rule.dedupeMinutes)
    put("lastTriggeredMillis", rule.lastTriggeredMillis)
    put("triggerCount", rule.triggerCount)
}

private fun notificationRuleFromJson(obj: JSONObject): NotificationRule = NotificationRule(
    id = obj.optString("id", UUID.randomUUID().toString()).ifBlank { UUID.randomUUID().toString() },
    name = obj.optString("name", ""),
    enabled = obj.optBoolean("enabled", true),
    packageName = obj.optString("packageName", ""),
    appLabel = obj.optString("appLabel", ""),
    keywords = jsonArrayToStringList(obj.optJSONArray("keywords")),
    matchAll = obj.optBoolean("matchAll", false),
    excludeKeywords = jsonArrayToStringList(obj.optJSONArray("excludeKeywords")),
    titleTemplate = obj.optString("titleTemplate", "{title}").ifBlank { "{title}" },
    delayMinutes = obj.optInt("delayMinutes", 5).coerceAtLeast(0),
    repeatInterval = obj.optInt("repeatInterval", 0).coerceAtLeast(0),
    repeatUnit = obj.optString("repeatUnit", "MINUTE").ifBlank { "MINUTE" },
    alertStrength = obj.optString("alertStrength", AlertStrength.STRONG.name).ifBlank { AlertStrength.STRONG.name },
    dedupeMinutes = obj.optInt("dedupeMinutes", 10).coerceAtLeast(1),
    lastTriggeredMillis = obj.optLong("lastTriggeredMillis", 0L),
    triggerCount = obj.optInt("triggerCount", 0)
)

enum class AppScreen {
    HOME,
    EDIT,
    REPEAT,
    DETAIL
}

class MainActivity : ComponentActivity() {

    private var widgetActionState by mutableStateOf<String?>(null)
    private var widgetReminderIdState by mutableStateOf<Long?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        handleWidgetIntent(intent)

        val db = ReminderDatabase.getInstance(this)
        val dao = db.reminderDao()
        val converters = Converters()

        val permissionLauncher = registerForActivityResult(
            ActivityResultContracts.RequestMultiplePermissions()
        ) { _ -> }

        val permsToRequest = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                permsToRequest.add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            permsToRequest.add(Manifest.permission.RECORD_AUDIO)
        }
        if (permsToRequest.isNotEmpty()) {
            permissionLauncher.launch(permsToRequest.toTypedArray())
        }

        val nightMask = resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK
        applyPalette(nightMask == android.content.res.Configuration.UI_MODE_NIGHT_YES)

        setContent {
            val isDark = isSystemInDarkTheme()

            SideEffect {
                applyPalette(isDark)
                if (isDark) {
                    enableEdgeToEdge(
                        statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
                        navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                    )
                } else {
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
                MyReminderRoot(
                    dao = dao,
                    converters = converters,
                    widgetAction = widgetActionState,
                    widgetReminderId = widgetReminderIdState,
                    onConsumeWidgetAction = {
                        widgetActionState = null
                        widgetReminderIdState = null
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
        if (!action.isNullOrBlank()) {
            widgetActionState = action
            val id = intent.getLongExtra(ReminderWidgetProvider.EXTRA_REMINDER_ID, -1L)
            widgetReminderIdState = if (id > 0L) id else null
        }
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun MyReminderRoot(
    dao: ReminderDao,
    converters: Converters,
    widgetAction: String?,
    widgetReminderId: Long?,
    onConsumeWidgetAction: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val activeReminders by remember(dao) { dao.getActiveReminders() }.collectAsState(initial = emptyList())
    val completedReminders by remember(dao) { dao.getCompletedReminders() }.collectAsState(initial = emptyList())
    val deletedReminders by remember(dao) { dao.getDeletedReminders() }.collectAsState(initial = emptyList())
    val categories by remember(dao) { dao.getAllCategories() }.collectAsState(initial = emptyList())

    var currentScreen by remember { mutableStateOf(AppScreen.HOME) }
    var selectedCategoryId by remember { mutableStateOf<Long?>(null) }
    var showCompleted by remember { mutableStateOf(false) }
    var showRecycle by remember { mutableStateOf(false) }
    var focusQuickAddTrigger by remember { mutableIntStateOf(0) }
    var homeRefreshKey by remember { mutableIntStateOf(0) }
    var showLogDialog by remember { mutableStateOf(false) }

    var editingReminderId by remember { mutableStateOf<Long?>(null) }
    var draftTitle by remember { mutableStateOf("") }
    var draftChecklist by remember { mutableStateOf<List<ChecklistItem>>(emptyList()) }
    var draftTriggerMillis by remember { mutableStateOf<Long?>(null) }
    var draftIsAllDay by remember { mutableStateOf(false) }
    var draftRepeatRule by remember { mutableStateOf(RepeatRule()) }
    var draftPlaceName by remember { mutableStateOf<String?>(null) }
    var draftImageUri by remember { mutableStateOf<String?>(null) }
    var draftCategoryId by remember { mutableStateOf(1L) }
    var draftAlertStrength by remember { mutableStateOf(AlertPreferences.getDefaultAlertStrength(context)) }
    var draftIsStarred by remember { mutableStateOf(false) }

    var viewingReminderId by remember { mutableStateOf<Long?>(null) }
    var isImporting by remember { mutableStateOf(false) }
    var importedCandidates by remember { mutableStateOf<List<ImportCandidate>>(emptyList()) }
    var selectedImportIndices by remember { mutableStateOf<Set<Int>>(emptySet()) }
    var showImportDialog by remember { mutableStateOf(false) }
    var showEmptyRecycleConfirm by remember { mutableStateOf(false) }
    var showSettingsDialog by remember { mutableStateOf(false) }
    var showAboutDialog by remember { mutableStateOf(false) }

    var showPresetTimes by remember {
        mutableStateOf(AlertPreferences.isShowPresetTimes(context))
    }
    var showPresetPlaces by remember {
        mutableStateOf(AlertPreferences.isShowPresetPlaces(context))
    }
    var defaultAlertStrength by remember {
        mutableStateOf(AlertPreferences.getDefaultAlertStrength(context))
    }
    var selectedAlertBgPreset by remember {
        mutableStateOf(AlertPreferences.getAlertBackgroundPreset(context))
    }
    var alertBgImageUri by remember {
        mutableStateOf(AlertPreferences.getAlertBackgroundImageUri(context))
    }
    var allDayAlertTimeLabel by remember {
        mutableStateOf(AlertPreferences.formatAllDayAlertTime(context))
    }
    var ringtoneTitle by remember {
        mutableStateOf(AlertPreferences.getRingtoneTitle(context))
    }
    var selectedVibrationIndex by remember {
        mutableIntStateOf(AlertPreferences.getVibrationIndex(context))
    }
    var watchPulseEnabled by remember {
        mutableStateOf(AlertPreferences.isWatchPulseEnabled(context))
    }
    var completedRetentionDays by remember {
        mutableIntStateOf(AlertPreferences.getCompletedRetentionDays(context))
    }
    var recycleRetentionDays by remember {
        mutableIntStateOf(AlertPreferences.getRecycleRetentionDays(context))
    }
    var logRetentionDays by remember {
        mutableIntStateOf(AlertPreferences.getLogRetentionDays(context))
    }
    var watchPulseIntervalSec by remember {
        mutableIntStateOf(AlertPreferences.getWatchPulseIntervalSec(context))
    }
    var watchIntervalText by remember {
        mutableStateOf(AlertPreferences.getWatchPulseIntervalSec(context).toString())
    }
    var watchPulseDurationSec by remember {
        mutableIntStateOf(AlertPreferences.getWatchPulseDurationSec(context))
    }
    var swipeDeletePercent by remember {
        mutableIntStateOf(AlertPreferences.getSwipeDeletePercent(context))
    }
    var selectedWidgetTheme by remember {
        mutableStateOf(WidgetColorTheme.fromKey(AlertPreferences.getWidgetThemeKey(context)))
    }

    fun syncSettingsUiFromPrefs() {
        showPresetTimes = AlertPreferences.isShowPresetTimes(context)
        showPresetPlaces = AlertPreferences.isShowPresetPlaces(context)
        defaultAlertStrength = AlertPreferences.getDefaultAlertStrength(context)
        selectedAlertBgPreset = AlertPreferences.getAlertBackgroundPreset(context)
        alertBgImageUri = AlertPreferences.getAlertBackgroundImageUri(context)
        allDayAlertTimeLabel = AlertPreferences.formatAllDayAlertTime(context)
        ringtoneTitle = AlertPreferences.getRingtoneTitle(context)
        selectedVibrationIndex = AlertPreferences.getVibrationIndex(context)
        watchPulseEnabled = AlertPreferences.isWatchPulseEnabled(context)
        completedRetentionDays = AlertPreferences.getCompletedRetentionDays(context)
        recycleRetentionDays = AlertPreferences.getRecycleRetentionDays(context)
        logRetentionDays = AlertPreferences.getLogRetentionDays(context)
        watchPulseIntervalSec = AlertPreferences.getWatchPulseIntervalSec(context)
        watchIntervalText = watchPulseIntervalSec.toString()
        watchPulseDurationSec = AlertPreferences.getWatchPulseDurationSec(context)
        swipeDeletePercent = AlertPreferences.getSwipeDeletePercent(context)
        selectedWidgetTheme = WidgetColorTheme.fromKey(AlertPreferences.getWidgetThemeKey(context))
    }

    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            if (dao.getAllCategories().first().isEmpty()) {
                dao.insertCategory(CategoryEntity(id = 1L, name = "My reminders", colorHex = 0xFF2979FF, iconType = "BELL"))
                dao.insertCategory(CategoryEntity(id = 2L, name = "Personal", colorHex = 0xFF43A047, iconType = "CHECK"))
                dao.insertCategory(CategoryEntity(id = 3L, name = "Work", colorHex = 0xFFFB8C00, iconType = "BELL"))
                dao.insertCategory(CategoryEntity(id = 4L, name = "Shopping", colorHex = 0xFF8E24AA, iconType = "CHECK"))
            }
            val now = System.currentTimeMillis()
            val compDays = AlertPreferences.getCompletedRetentionDays(context)
            if (compDays > 0) {
                dao.purgeOldCompletedReminders(now - compDays * 86_400_000L)
            }
            val recDays = AlertPreferences.getRecycleRetentionDays(context)
            if (recDays > 0) {
                dao.purgeOldDeletedReminders(now - recDays * 86_400_000L)
            }
            ReminderLog.purgeOld(context)
            ReminderWidgetProvider.notifyAllWidgets(context)
        }
    }

    LaunchedEffect(widgetAction, widgetReminderId, activeReminders) {
        if (widgetAction == ReminderWidgetProvider.ACTION_QUICK_ADD) {
            currentScreen = AppScreen.HOME
            showCompleted = false
            showRecycle = false
            focusQuickAddTrigger += 1
            onConsumeWidgetAction()
        } else if (widgetAction == ReminderWidgetProvider.ACTION_OPEN_DETAIL && widgetReminderId != null) {
            if (activeReminders.any { it.id == widgetReminderId }) {
                viewingReminderId = widgetReminderId
                currentScreen = AppScreen.DETAIL
                onConsumeWidgetAction()
            }
        }
    }

    BackHandler(enabled = currentScreen != AppScreen.HOME) {
        currentScreen = when (currentScreen) {
            AppScreen.REPEAT -> AppScreen.EDIT
            AppScreen.EDIT -> if (viewingReminderId != null && editingReminderId == viewingReminderId) AppScreen.DETAIL else AppScreen.HOME
            AppScreen.DETAIL -> AppScreen.HOME
            AppScreen.HOME -> AppScreen.HOME
        }
    }

    val alertBgPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            AlertPreferences.setAlertBackgroundImageUri(context, uri.toString())
            alertBgImageUri = uri.toString()
        }
    }

    // The Google speech popup plays a loud start/stop beep. Mute the sound streams while it is
    // open and restore them as soon as it returns.
    val voiceMutedStreams = remember { mutableListOf<Int>() }

    fun muteVoiceBeep() {
        val am = context.getSystemService(android.content.Context.AUDIO_SERVICE) as? android.media.AudioManager
            ?: return
        listOf(
            android.media.AudioManager.STREAM_MUSIC,
            android.media.AudioManager.STREAM_NOTIFICATION,
            android.media.AudioManager.STREAM_SYSTEM
        ).forEach { stream ->
            try {
                if (!am.isStreamMute(stream)) {
                    am.adjustStreamVolume(stream, android.media.AudioManager.ADJUST_MUTE, 0)
                    voiceMutedStreams.add(stream)
                }
            } catch (_: Exception) {
            }
        }
    }

    fun restoreVoiceBeep() {
        if (voiceMutedStreams.isEmpty()) return
        val am = context.getSystemService(android.content.Context.AUDIO_SERVICE) as? android.media.AudioManager
        voiceMutedStreams.toList().forEach { stream ->
            try {
                am?.adjustStreamVolume(stream, android.media.AudioManager.ADJUST_UNMUTE, 0)
            } catch (_: Exception) {
            }
        }
        voiceMutedStreams.clear()
    }

    // Restores the muted sound streams after a delay. A newer voice session cancels older timers.
    val voiceRestoreToken = remember { intArrayOf(0) }

    fun scheduleVoiceRestore(delayMs: Long) {
        voiceRestoreToken[0] = voiceRestoreToken[0] + 1
        val token = voiceRestoreToken[0]
        scope.launch {
            kotlinx.coroutines.delay(delayMs)
            if (voiceRestoreToken[0] == token) restoreVoiceBeep()
        }
    }

    fun saveSpokenReminder(spoken: String) {
        val parsed = runCatching { ReminderImporter.parseVoiceInput(spoken) }.getOrNull()
        val finalTitle = parsed?.title?.trim()?.takeIf { it.isNotEmpty() } ?: spoken
        val finalTrigger = parsed?.triggerTimeMillis
        val finalRepeat = parsed?.repeatRule ?: RepeatRule()
        val configuredStrength = AlertPreferences.getDefaultAlertStrength(context)

        scope.launch {
            val now = System.currentTimeMillis()
            val entity = ReminderEntity(
                title = finalTitle,
                triggerTimeMillis = finalTrigger,
                repeatRuleJson = converters.repeatRuleToJson(finalRepeat),
                categoryId = selectedCategoryId ?: 1L,
                alertStrength = configuredStrength.name,
                createdAtMillis = now,
                lastModifiedMillis = now
            )
            try {
                val newId = withContext(Dispatchers.IO) { dao.insertReminder(entity) }
                if (newId <= 0L) error("The database did not return a reminder ID.")
                val saved = entity.copy(id = newId)
                if (saved.triggerTimeMillis != null) {
                    AlarmScheduler.ensureChannels(context)
                    AlarmScheduler.scheduleReminder(context, saved)
                }
                ReminderWidgetProvider.notifyAllWidgets(context)
                // Make the home list pick up the new reminder right away.
                homeRefreshKey++
                val msg = buildString {
                    append("Saved: ${saved.title}")
                    if (saved.triggerTimeMillis != null) {
                        val fmt = SimpleDateFormat("EEE, MMM d, h:mm a", Locale.getDefault())
                        append(" (${fmt.format(Date(saved.triggerTimeMillis))})")
                    }
                    if (finalRepeat.enabled && finalRepeat.unit != RepeatUnit.NONE) {
                        append(" • Repeats every ${finalRepeat.interval} ${finalRepeat.unit.pluralLabel}")
                    }
                }
                Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
            } catch (e: Exception) {
                Toast.makeText(context, "Could not save reminder: ${e.localizedMessage ?: "database error"}", Toast.LENGTH_LONG).show()
            }
        }
    }

    // Fallback only: Google's full-screen speech window, used if in-app recognition is unavailable.
    val voiceLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        scheduleVoiceRestore(4_000L)
        val spoken = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.trim()
        if (!spoken.isNullOrBlank()) saveSpokenReminder(spoken)
    }

    // In-app voice input shown as a bottom panel instead of Google's full-screen window.
    var showVoiceSheet by remember { mutableStateOf(false) }
    var voiceStatus by remember { mutableStateOf("Listening…") }
    var voicePartialText by remember { mutableStateOf("") }
    var voiceFailed by remember { mutableStateOf(false) }
    val recognizerHolder = remember { arrayOfNulls<android.speech.SpeechRecognizer>(1) }

    fun destroyRecognizer() {
        val rec = recognizerHolder[0]
        recognizerHolder[0] = null
        try { rec?.cancel() } catch (_: Exception) { }
        try { rec?.destroy() } catch (_: Exception) { }
    }

    fun closeVoiceSheet() {
        destroyRecognizer()
        showVoiceSheet = false
        scheduleVoiceRestore(4_000L)
    }

    fun beginListening() {
        destroyRecognizer()
        voiceFailed = false
        voicePartialText = ""
        voiceStatus = "Listening…"
        showVoiceSheet = true
        voiceRestoreToken[0] = voiceRestoreToken[0] + 1
        muteVoiceBeep()

        val rec = android.speech.SpeechRecognizer.createSpeechRecognizer(context)
        recognizerHolder[0] = rec
        rec.setRecognitionListener(object : android.speech.RecognitionListener {
            override fun onReadyForSpeech(params: android.os.Bundle?) {
                voiceStatus = "Listening… speak now"
            }
            override fun onBeginningOfSpeech() {
                voiceStatus = "Listening…"
            }
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {
                voiceStatus = "Processing…"
            }
            override fun onError(error: Int) {
                if (recognizerHolder[0] !== rec) return
                voiceFailed = true
                voiceStatus = when (error) {
                    android.speech.SpeechRecognizer.ERROR_NO_MATCH,
                    android.speech.SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Didn't catch that. Try again."
                    android.speech.SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission is needed."
                    android.speech.SpeechRecognizer.ERROR_NETWORK,
                    android.speech.SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Network problem. Check your connection."
                    android.speech.SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Speech service is busy. Try again."
                    else -> "Voice input failed. Try again."
                }
            }
            override fun onResults(results: android.os.Bundle?) {
                if (recognizerHolder[0] !== rec) return
                val spoken = results
                    ?.getStringArrayList(android.speech.SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()?.trim()
                closeVoiceSheet()
                if (!spoken.isNullOrBlank()) {
                    saveSpokenReminder(spoken)
                } else {
                    Toast.makeText(context, "Didn't catch that", Toast.LENGTH_SHORT).show()
                }
            }
            override fun onPartialResults(partialResults: android.os.Bundle?) {
                if (recognizerHolder[0] !== rec) return
                val partial = partialResults
                    ?.getStringArrayList(android.speech.SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()?.trim()
                if (!partial.isNullOrBlank()) voicePartialText = partial
            }
            override fun onEvent(eventType: Int, params: android.os.Bundle?) {}
        })

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
        }
        try {
            rec.startListening(intent)
        } catch (_: Exception) {
            voiceFailed = true
            voiceStatus = "Could not start voice input."
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            destroyRecognizer()
            restoreVoiceBeep()
        }
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            beginListening()
        } else {
            Toast.makeText(context, "Microphone permission is needed for voice input", Toast.LENGTH_LONG).show()
        }
    }

    fun startGoogleVoiceInput() {
        try {
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_PROMPT, "Speak your reminder (e.g., Check jobs every 10 minutes)")
            }
            muteVoiceBeep()
            voiceLauncher.launch(intent)
            scheduleVoiceRestore(45_000L)
        } catch (_: Exception) {
            restoreVoiceBeep()
            Toast.makeText(context, "Speech recognition not available on this device", Toast.LENGTH_SHORT).show()
        }
    }

    fun startVoiceInput() {
        if (!android.speech.SpeechRecognizer.isRecognitionAvailable(context)) {
            startGoogleVoiceInput()
            return
        }
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            beginListening()
        } else {
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    LaunchedEffect(widgetAction) {
        if (widgetAction == ReminderWidgetProvider.ACTION_VOICE_ADD) {
            currentScreen = AppScreen.HOME
            showCompleted = false
            showRecycle = false
            onConsumeWidgetAction()
            startVoiceInput()
        }
    }

    val screenshotImportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetMultipleContents()
    ) { uris: List<Uri> ->
        if (uris.isNotEmpty()) {
            isImporting = true
            scope.launch {
                val found = ReminderImporter.extractRemindersFromScreenshots(context, uris)
                isImporting = false
                if (found.isEmpty()) {
                    Toast.makeText(context, "No reminders detected in selected screenshots", Toast.LENGTH_LONG).show()
                } else {
                    importedCandidates = found.map {
                        ImportCandidate(it.title, it.triggerTimeMillis, it.repeatRule)
                    }
                    selectedImportIndices = found.indices.toSet()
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
                    val allItems = withContext(Dispatchers.IO) {
                        activeReminders + completedReminders + deletedReminders
                    }
                    val rules = withContext(Dispatchers.IO) {
                        NotificationRuleStore.load(context)
                    }
                    val preferencesJson = withContext(Dispatchers.IO) {
                        AlertPreferences.toJson(context)
                    }
                    val arr = JSONArray()
                    allItems.forEach { item ->
                        val obj = JSONObject().apply {
                            put("title", item.title)
                            put("checklistJson", item.checklistJson)
                            put("triggerTimeMillis", item.triggerTimeMillis ?: JSONObject.NULL)
                            put("isAllDay", item.isAllDay)
                            put("repeatRuleJson", item.repeatRuleJson)
                            put("placeName", item.placeName ?: JSONObject.NULL)
                            put("categoryId", item.categoryId)
                            put("alertStrength", item.alertStrength)
                            put("isStarred", item.isStarred)
                            put("isCompleted", item.isCompleted)
                            put("completedAtMillis", item.completedAtMillis ?: JSONObject.NULL)
                            put("isDeleted", item.isDeleted)
                            put("deletedAtMillis", item.deletedAtMillis ?: JSONObject.NULL)
                        }
                        arr.put(obj)
                    }
                    val rulesArr = JSONArray()
                    rules.forEach { rule ->
                        rulesArr.put(notificationRuleToJson(rule))
                    }
                    val root = JSONObject().apply {
                        put("version", 4)
                        put("exportedAtMillis", System.currentTimeMillis())
                        put("reminders", arr)
                        put("notificationRules", rulesArr)
                        put("preferences", preferencesJson)
                        put("settings", preferencesJson)
                    }
                    withContext(Dispatchers.IO) {
                        context.contentResolver.openOutputStream(uri)?.use { out ->
                            out.write(root.toString(2).toByteArray(Charsets.UTF_8))
                        } ?: error("Unable to open output stream")
                    }
                    Toast.makeText(
                        context,
                        "Exported ${allItems.size} reminders, ${rules.size} rules, and settings",
                        Toast.LENGTH_SHORT
                    ).show()
                } catch (e: Exception) {
                    Toast.makeText(context, "Backup export failed: ${e.localizedMessage ?: "error"}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    val restoreBackupLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                try {
                    val raw = withContext(Dispatchers.IO) {
                        context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: ""
                    }
                    val root = JSONObject(raw)
                    val arr = root.optJSONArray("reminders") ?: JSONArray()
                    val rulesArr = root.optJSONArray("notificationRules") ?: JSONArray()
                    val prefsObj = root.optJSONObject("preferences") ?: root.optJSONObject("settings")
                    val now = System.currentTimeMillis()
                    var restoredCount = 0
                    var restoredRulesCount = 0
                    var restoredPrefs = false

                    withContext(Dispatchers.IO) {
                        if (prefsObj != null) {
                            AlertPreferences.fromJson(context, prefsObj)
                            restoredPrefs = true
                        }

                        for (i in 0 until arr.length()) {
                            val obj = arr.getJSONObject(i)
                            val trigger = if (obj.isNull("triggerTimeMillis")) null else obj.getLong("triggerTimeMillis")
                            val completedAt = if (obj.isNull("completedAtMillis")) null else obj.getLong("completedAtMillis")
                            val deletedAt = if (obj.isNull("deletedAtMillis")) null else obj.getLong("deletedAtMillis")
                            val entity = ReminderEntity(
                                title = obj.optString("title", ""),
                                checklistJson = obj.optString("checklistJson", "[]"),
                                triggerTimeMillis = trigger,
                                isAllDay = obj.optBoolean("isAllDay", false),
                                repeatRuleJson = obj.optString("repeatRuleJson", "{}"),
                                placeName = if (obj.isNull("placeName")) null else obj.optString("placeName"),
                                categoryId = obj.optLong("categoryId", 1L),
                                alertStrength = obj.optString("alertStrength", AlertPreferences.getDefaultAlertStrength(context).name),
                                isStarred = obj.optBoolean("isStarred", false),
                                isCompleted = obj.optBoolean("isCompleted", false),
                                completedAtMillis = completedAt,
                                isDeleted = obj.optBoolean("isDeleted", false),
                                deletedAtMillis = deletedAt,
                                createdAtMillis = now,
                                lastModifiedMillis = now
                            )
                            val newId = dao.insertReminder(entity)
                            val saved = entity.copy(id = newId)
                            if (!saved.isCompleted && !saved.isDeleted && saved.triggerTimeMillis != null && saved.triggerTimeMillis > now) {
                                AlarmScheduler.scheduleReminder(context, saved)
                            }
                            restoredCount++
                        }

                        if (rulesArr.length() > 0) {
                            val existingRules = NotificationRuleStore.load(context)
                            val existingById = existingRules.associateBy { it.id }.toMutableMap()
                            for (i in 0 until rulesArr.length()) {
                                val ruleObj = rulesArr.optJSONObject(i) ?: continue
                                val parsedRule = notificationRuleFromJson(ruleObj)
                                val targetRule = if (existingById.containsKey(parsedRule.id)) {
                                    parsedRule.copy(id = UUID.randomUUID().toString())
                                } else {
                                    parsedRule
                                }
                                existingById[targetRule.id] = targetRule
                                restoredRulesCount++
                            }
                            NotificationRuleStore.save(context, existingById.values.toList())
                        }
                    }

                    syncSettingsUiFromPrefs()
                    AlarmScheduler.ensureChannels(context)
                    ReminderWidgetProvider.notifyAllWidgets(context)

                    val parts = mutableListOf<String>()
                    parts.add("$restoredCount reminders")
                    if (restoredRulesCount > 0) parts.add("$restoredRulesCount rules")
                    if (restoredPrefs) parts.add("settings")
                    Toast.makeText(context, "Restored ${parts.joinToString(", ")}", Toast.LENGTH_LONG).show()
                } catch (e: Exception) {
                    Toast.makeText(context, "Backup restore failed: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    val ringtonePickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val pickedUri: Uri? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            result.data?.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri::class.java)
        } else {
            @Suppress("DEPRECATION")
            result.data?.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
        }
        if (result.resultCode == android.app.Activity.RESULT_OK) {
            AlertPreferences.setRingtoneUri(context, pickedUri)
            AlarmScheduler.ensureChannels(context)
            ringtoneTitle = AlertPreferences.getRingtoneTitle(context)
        }
    }

    fun openNewEditor(
        initialText: String,
        openChecklist: Boolean,
        openTime: Boolean,
        openPlace: Boolean,
        imageUri: String?,
        catId: Long
    ) {
        editingReminderId = null
        draftTitle = initialText
        draftChecklist = if (openChecklist) listOf(ChecklistItem(text = "", isChecked = false)) else emptyList()
        draftTriggerMillis = if (openTime) System.currentTimeMillis() + 3600_000L else null
        draftIsAllDay = false
        draftRepeatRule = RepeatRule()
        draftPlaceName = if (openPlace) "" else null
        draftImageUri = imageUri
        draftCategoryId = catId
        draftAlertStrength = AlertPreferences.getDefaultAlertStrength(context)
        draftIsStarred = false
        currentScreen = AppScreen.EDIT
    }

    fun openEditorForExisting(reminder: ReminderEntity) {
        editingReminderId = reminder.id
        draftTitle = reminder.title
        draftChecklist = converters.jsonToChecklist(reminder.checklistJson)
        draftTriggerMillis = reminder.triggerTimeMillis
        draftIsAllDay = reminder.isAllDay
        draftRepeatRule = converters.jsonToRepeatRule(reminder.repeatRuleJson)
        draftPlaceName = reminder.placeName
        draftImageUri = reminder.imageUri
        draftCategoryId = reminder.categoryId
        draftAlertStrength = alertStrengthFromString(reminder.alertStrength)
        draftIsStarred = reminder.isStarred
        currentScreen = AppScreen.EDIT
    }

    fun toggleCompletion(reminder: ReminderEntity, onFinished: () -> Unit = {}) {
        scope.launch {
            val now = System.currentTimeMillis()
            val trigger = reminder.triggerTimeMillis
            val rule = converters.jsonToRepeatRule(reminder.repeatRuleJson)

            if (!reminder.isCompleted && trigger != null && rule.enabled && rule.unit != RepeatUnit.NONE) {
                val isCounted = rule.durationType == RepeatDurationType.COUNT
                val remaining = if (isCounted) rule.durationCount - 1 else Int.MAX_VALUE
                val next: Long? = if (remaining > 0) {
                    Recurrence.nextOccurrence(rule, trigger, maxOf(trigger, now))
                } else null

                if (next != null) {
                    val nextRule = if (isCounted) rule.copy(durationCount = remaining) else rule
                    val history = reminder.copy(
                        id = 0L,
                        repeatRuleJson = converters.repeatRuleToJson(RepeatRule()),
                        isCompleted = true,
                        completedAtMillis = now,
                        createdAtMillis = now,
                        lastModifiedMillis = now
                    )
                    val advanced = reminder.copy(
                        triggerTimeMillis = next,
                        repeatRuleJson = converters.repeatRuleToJson(nextRule),
                        isCompleted = false,
                        completedAtMillis = null,
                        lastModifiedMillis = now
                    )
                    withContext(Dispatchers.IO) {
                        dao.insertReminder(history)
                        dao.updateReminder(advanced)
                    }
                    AlarmScheduler.cancelReminder(context, reminder.id)
                    try {
                        (context.getSystemService(android.content.Context.NOTIFICATION_SERVICE)
                            as android.app.NotificationManager).cancel(reminder.id.toInt())
                    } catch (_: Exception) {
                    }
                    AlarmScheduler.scheduleReminder(context, advanced)
                    ReminderLog.markResolved(context, reminder.id, ReminderLog.COMPLETED)
                    ReminderWidgetProvider.notifyAllWidgets(context)
                    val fmt = SimpleDateFormat("EEE, MMM d, h:mm a", Locale.getDefault())
                    Toast.makeText(context, "Done. Next: ${fmt.format(Date(next))}", Toast.LENGTH_SHORT).show()
                    onFinished()
                    return@launch
                }
            }

            val newDone = !reminder.isCompleted
            val updated = reminder.copy(
                isCompleted = newDone,
                completedAtMillis = if (newDone) now else null,
                lastModifiedMillis = now
            )
            withContext(Dispatchers.IO) { dao.updateReminder(updated) }
            if (newDone) {
                ReminderLog.markResolved(context, updated.id, ReminderLog.COMPLETED)
                AlarmScheduler.cancelReminder(context, updated.id)
            } else if (updated.triggerTimeMillis != null && updated.triggerTimeMillis > now) {
                AlarmScheduler.scheduleReminder(context, updated)
            }
            ReminderWidgetProvider.notifyAllWidgets(context)
            onFinished()
        }
    }

    when (currentScreen) {
        AppScreen.HOME -> {
            androidx.compose.runtime.key(homeRefreshKey) {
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
                swipeDeleteFraction = swipeDeletePercent / 100f,
                onSelectCategory = { catId, completed, recycle ->
                    selectedCategoryId = catId
                    showCompleted = completed
                    showRecycle = recycle
                },
                onRenameCategory = { cat, newName ->
                    scope.launch {
                        withContext(Dispatchers.IO) {
                            dao.updateCategory(cat.copy(name = newName.trim()))
                        }
                    }
                },
                onDeleteCategory = { cat ->
                    scope.launch {
                        withContext(Dispatchers.IO) {
                            // Keep the reminders: move them to the default category first.
                            dao.moveRemindersToCategory(cat.id, 1L)
                            dao.deleteCategoryById(cat.id)
                        }
                        if (selectedCategoryId == cat.id) selectedCategoryId = null
                        ReminderWidgetProvider.notifyAllWidgets(context)
                        Toast.makeText(context, "Category deleted. Reminders moved to My reminders", Toast.LENGTH_SHORT).show()
                    }
                },
                onAddCategory = { name ->
                    scope.launch {
                        withContext(Dispatchers.IO) {
                            dao.insertCategory(
                                CategoryEntity(
                                    name = name.trim(),
                                    colorHex = 0xFF2979FF,
                                    iconType = "BELL"
                                )
                            )
                        }
                    }
                },
                onToggleComplete = { reminder -> toggleCompletion(reminder) },
                onOpenDetail = { reminder ->
                    viewingReminderId = reminder.id
                    currentScreen = AppScreen.DETAIL
                },
                onMoveToRecycle = { reminder ->
                    scope.launch {
                        val now = System.currentTimeMillis()
                        val recycled = reminder.copy(
                            isDeleted = true,
                            deletedAtMillis = now,
                            lastModifiedMillis = now
                        )
                        withContext(Dispatchers.IO) { dao.updateReminder(recycled) }
                        AlarmScheduler.cancelReminder(context, recycled.id)
                        ReminderWidgetProvider.notifyAllWidgets(context)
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
                        withContext(Dispatchers.IO) { dao.updateReminder(restored) }
                        if (!restored.isCompleted && restored.triggerTimeMillis != null && restored.triggerTimeMillis > now) {
                            AlarmScheduler.scheduleReminder(context, restored)
                        }
                        ReminderWidgetProvider.notifyAllWidgets(context)
                        Toast.makeText(context, "Restored reminder", Toast.LENGTH_SHORT).show()
                    }
                },
                onDeleteForever = { reminder ->
                    scope.launch {
                        AlarmScheduler.cancelReminder(context, reminder.id)
                        withContext(Dispatchers.IO) { dao.deleteReminder(reminder) }
                        ReminderWidgetProvider.notifyAllWidgets(context)
                    }
                },
                onEmptyRecycleBinClick = {
                    showEmptyRecycleConfirm = true
                },
                onQuickSave = { text, catId ->
                    scope.launch {
                        try {
                            val cleanText = text.trim()
                            if (cleanText.isBlank()) {
                                Toast.makeText(context, "Enter a reminder first", Toast.LENGTH_SHORT).show()
                                return@launch
                            }
                            val now = System.currentTimeMillis()
                            val parsed = ReminderImporter.parseVoiceInput(cleanText)
                            val entity = ReminderEntity(
                                title = parsed.title.ifBlank { cleanText },
                                triggerTimeMillis = parsed.triggerTimeMillis,
                                repeatRuleJson = converters.repeatRuleToJson(parsed.repeatRule),
                                categoryId = catId,
                                alertStrength = AlertPreferences.getDefaultAlertStrength(context).name,
                                createdAtMillis = now,
                                lastModifiedMillis = now
                            )
                            val newId = withContext(Dispatchers.IO) { dao.insertReminder(entity) }
                            if (newId <= 0L) error("The database did not return a reminder ID.")
                            val saved = entity.copy(id = newId)
                            if (saved.triggerTimeMillis != null) {
                                AlarmScheduler.scheduleReminder(context, saved)
                            }
                            ReminderWidgetProvider.notifyAllWidgets(context)
                            Toast.makeText(context, "Saved: ${saved.title}", Toast.LENGTH_SHORT).show()
                        } catch (e: Exception) {
                            Toast.makeText(context, "Could not save reminder: ${e.localizedMessage ?: "database error"}", Toast.LENGTH_LONG).show()
                        }
                    }
                },
                onExpandToFullEditor = { text, openChecklist, openTime, openPlace, imgUri, catId ->
                    openNewEditor(text, openChecklist, openTime, openPlace, imgUri, catId)
                },
                onVoiceInputClick = { startVoiceInput() },
                onImportScreenshotsClick = {
                    screenshotImportLauncher.launch("image/*")
                },
                onExportBackupClick = {
                    val dateStamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.getDefault()).format(Date())
                    exportBackupLauncher.launch("myreminder_backup_$dateStamp.json")
                },
                onRestoreBackupClick = {
                    restoreBackupLauncher.launch(arrayOf("application/json", "*/*"))
                },
                onSoundVibrationSettingsClick = {
                    syncSettingsUiFromPrefs()
                    showSettingsDialog = true
                },
                onAboutClick = {
                    showAboutDialog = true
                }
            )
            }
        }

        AppScreen.EDIT -> {
            CreateEditScreen(
                isEditing = editingReminderId != null,
                title = draftTitle,
                onTitleChange = { draftTitle = it },
                checklist = draftChecklist,
                onChecklistChange = { draftChecklist = it },
                triggerMillis = draftTriggerMillis,
                onTriggerMillisChange = { draftTriggerMillis = it },
                isAllDay = draftIsAllDay,
                onIsAllDayChange = { draftIsAllDay = it },
                repeatRule = draftRepeatRule,
                onOpenRepeatScreen = { currentScreen = AppScreen.REPEAT },
                placeName = draftPlaceName ?: "",
                onPlaceNameChange = { draftPlaceName = it },
                imageUri = draftImageUri,
                onImageUriChange = { draftImageUri = it },
                categories = categories,
                selectedCategoryId = draftCategoryId,
                onCategorySelect = { draftCategoryId = it },
                alertStrength = draftAlertStrength,
                onAlertStrengthChange = { draftAlertStrength = it },
                isStarred = draftIsStarred,
                onToggleStar = { draftIsStarred = !draftIsStarred },
                onCancel = {
                    currentScreen = if (viewingReminderId != null && editingReminderId == viewingReminderId) {
                        AppScreen.DETAIL
                    } else {
                        AppScreen.HOME
                    }
                },
                onSave = {
                    scope.launch {
                        val now = System.currentTimeMillis()
                        val finalTrigger = if (draftIsAllDay && draftTriggerMillis != null) {
                            AlertPreferences.applyAllDayTime(context, draftTriggerMillis!!)
                        } else {
                            draftTriggerMillis
                        }
                        val existing = editingReminderId?.let { id ->
                            (activeReminders + completedReminders + deletedReminders).firstOrNull { it.id == id }
                        }
                        val entity = ReminderEntity(
                            id = existing?.id ?: 0L,
                            title = draftTitle.trim(),
                            checklistJson = converters.checklistToJson(draftChecklist.filter { it.text.isNotBlank() }),
                            triggerTimeMillis = finalTrigger,
                            isAllDay = draftIsAllDay,
                            repeatRuleJson = converters.repeatRuleToJson(if (finalTrigger != null) draftRepeatRule else RepeatRule()),
                            placeName = draftPlaceName?.trim()?.takeIf { it.isNotEmpty() },
                            imageUri = draftImageUri,
                            categoryId = draftCategoryId,
                            alertStrength = draftAlertStrength.name,
                            isStarred = draftIsStarred,
                            isCompleted = existing?.isCompleted ?: false,
                            completedAtMillis = existing?.completedAtMillis,
                            isDeleted = false,
                            deletedAtMillis = null,
                            createdAtMillis = existing?.createdAtMillis ?: now,
                            lastModifiedMillis = now
                        )
                        val savedId = withContext(Dispatchers.IO) {
                            if (entity.id == 0L) dao.insertReminder(entity)
                            else {
                                dao.updateReminder(entity)
                                entity.id
                            }
                        }
                        val saved = entity.copy(id = savedId)
                        if (!saved.isCompleted && saved.triggerTimeMillis != null) {
                            AlarmScheduler.scheduleReminder(context, saved)
                        } else {
                            AlarmScheduler.cancelReminder(context, saved.id)
                        }
                        ReminderWidgetProvider.notifyAllWidgets(context)
                        currentScreen = AppScreen.HOME
                    }
                }
            )
        }

        AppScreen.REPEAT -> {
            RepeatScreen(
                initialRule = draftRepeatRule,
                baseTriggerMillis = draftTriggerMillis ?: System.currentTimeMillis(),
                onBack = { currentScreen = AppScreen.EDIT },
                onDone = { updatedRule ->
                    draftRepeatRule = updatedRule
                    currentScreen = AppScreen.EDIT
                }
            )
        }

        AppScreen.DETAIL -> {
            val reminder = (activeReminders + completedReminders + deletedReminders)
                .firstOrNull { it.id == viewingReminderId }

            if (reminder == null) {
                LaunchedEffect(Unit) { currentScreen = AppScreen.HOME }
            } else {
                val category = categories.firstOrNull { it.id == reminder.categoryId }
                DetailScreen(
                    reminder = reminder,
                    category = category,
                    converters = converters,
                    onBack = { currentScreen = AppScreen.HOME },
                    onEdit = { openEditorForExisting(reminder) },
                    onToggleComplete = { toggleCompletion(reminder) { currentScreen = AppScreen.HOME } },
                    onToggleChecklistItem = { itemId ->
                        scope.launch {
                            val list = converters.jsonToChecklist(reminder.checklistJson)
                            val updatedList = list.map { item ->
                                if (item.id == itemId) item.copy(isChecked = !item.isChecked) else item
                            }
                            val updated = reminder.copy(
                                checklistJson = converters.checklistToJson(updatedList),
                                lastModifiedMillis = System.currentTimeMillis()
                            )
                            withContext(Dispatchers.IO) { dao.updateReminder(updated) }
                            ReminderWidgetProvider.notifyAllWidgets(context)
                        }
                    },
                    onRescheduleMillis = { newMillis ->
                        scope.launch {
                            val now = System.currentTimeMillis()
                            val updated = reminder.copy(
                                triggerTimeMillis = newMillis,
                                isCompleted = false,
                                completedAtMillis = null,
                                lastModifiedMillis = now
                            )
                            withContext(Dispatchers.IO) { dao.updateReminder(updated) }
                            AlarmScheduler.scheduleReminder(context, updated)
                            ReminderWidgetProvider.notifyAllWidgets(context)
                            val fmt = SimpleDateFormat("EEE, MMM d, h:mm a", Locale.getDefault())
                            Toast.makeText(context, "Rescheduled to ${fmt.format(Date(newMillis))}", Toast.LENGTH_SHORT).show()
                        }
                    },
                    onDelete = {
                        scope.launch {
                            val now = System.currentTimeMillis()
                            val recycled = reminder.copy(
                                isDeleted = true,
                                deletedAtMillis = now,
                                lastModifiedMillis = now
                            )
                            withContext(Dispatchers.IO) { dao.updateReminder(recycled) }
                            AlarmScheduler.cancelReminder(context, recycled.id)
                            ReminderWidgetProvider.notifyAllWidgets(context)
                            Toast.makeText(context, "Moved to Recycle", Toast.LENGTH_SHORT).show()
                            currentScreen = AppScreen.HOME
                        }
                    },
                    onShare = {
                        val shareIntent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_SUBJECT, reminder.title)
                            putExtra(Intent.EXTRA_TEXT, buildString {
                                append(reminder.title)
                                reminder.triggerTimeMillis?.let {
                                    val fmt = SimpleDateFormat("EEE, MMM d, h:mm a", Locale.getDefault())
                                    append(" - ${fmt.format(Date(it))}")
                                }
                            })
                        }
                        context.startActivity(Intent.createChooser(shareIntent, "Share reminder"))
                    }
                )
            }
        }
    }

    if (showImportDialog) {
        AlertDialog(
            onDismissRequest = { showImportDialog = false },
            containerColor = CardWhite,
            title = { Text("Import ${importedCandidates.size} detected reminders", color = TextPrimary) },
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
                                onCheckedChange = { isChecked ->
                                    selectedImportIndices = if (isChecked) {
                                        selectedImportIndices + idx
                                    } else {
                                        selectedImportIndices - idx
                                    }
                                }
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(item.title, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                                item.triggerTimeMillis?.let { millis ->
                                    val fmt = SimpleDateFormat("EEE, MMM d, yyyy, h:mm a", Locale.getDefault())
                                    Text(fmt.format(Date(millis)), fontSize = 12.sp, color = AccentBlue)
                                }
                                if (item.repeatRule.unit != RepeatUnit.NONE) {
                                    Text(
                                        item.repeatRule.getSummaryText(item.triggerTimeMillis ?: System.currentTimeMillis()),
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
                        val chosen = selectedImportIndices.sorted().mapNotNull { importedCandidates.getOrNull(it) }
                        showImportDialog = false
                        scope.launch {
                            val now = System.currentTimeMillis()
                            var added = 0
                            withContext(Dispatchers.IO) {
                                chosen.forEach { item ->
                                    val entity = ReminderEntity(
                                        title = item.title,
                                        triggerTimeMillis = item.triggerTimeMillis,
                                        repeatRuleJson = converters.repeatRuleToJson(item.repeatRule),
                                        categoryId = selectedCategoryId ?: 1L,
                                        alertStrength = AlertPreferences.getDefaultAlertStrength(context).name,
                                        createdAtMillis = now,
                                        lastModifiedMillis = now
                                    )
                                    val newId = dao.insertReminder(entity)
                                    val saved = entity.copy(id = newId)
                                    if (saved.triggerTimeMillis != null && saved.triggerTimeMillis > now) {
                                        AlarmScheduler.scheduleReminder(context, saved)
                                    }
                                    added++
                                }
                            }
                            ReminderWidgetProvider.notifyAllWidgets(context)
                            Toast.makeText(context, "Imported $added reminders", Toast.LENGTH_SHORT).show()
                        }
                    }
                ) {
                    Text("Import (${selectedImportIndices.size})", color = AccentBlue, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showImportDialog = false }) {
                    Text("Cancel", color = TextSecondary)
                }
            }
        )
    }

    if (showEmptyRecycleConfirm) {
        AlertDialog(
            onDismissRequest = { showEmptyRecycleConfirm = false },
            containerColor = CardWhite,
            title = { Text("Empty Recycle?", color = TextPrimary) },
            text = { Text("Permanently delete all ${deletedReminders.size} items in Recycle? This cannot be undone.", color = TextSecondary) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showEmptyRecycleConfirm = false
                        scope.launch {
                            withContext(Dispatchers.IO) { dao.emptyRecycleBin() }
                            Toast.makeText(context, "Recycle emptied", Toast.LENGTH_SHORT).show()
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

    if (showSettingsDialog) {
        AlertDialog(
            onDismissRequest = {
                AlertPreferences.stopTestAlert()
                showSettingsDialog = false
            },
            containerColor = CardWhite,
            title = { Text("Reminder settings", color = TextPrimary, fontWeight = FontWeight.Bold) },
            text = {
                LazyColumn(
                    modifier = Modifier.heightIn(max = 480.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item {
                        Text("Presets", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = AccentBlue)
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Show preset times", color = TextPrimary, fontSize = 15.sp)
                            Switch(
                                checked = showPresetTimes,
                                onCheckedChange = { enabled ->
                                    showPresetTimes = enabled
                                    AlertPreferences.setShowPresetTimes(context, enabled)
                                }
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Show preset places", color = TextPrimary, fontSize = 15.sp)
                            Switch(
                                checked = showPresetPlaces,
                                onCheckedChange = { enabled ->
                                    showPresetPlaces = enabled
                                    AlertPreferences.setShowPresetPlaces(context, enabled)
                                }
                            )
                        }
                    }

                    item {
                        HorizontalDivider(color = DividerGray)
                        Spacer(modifier = Modifier.height(8.dp))
                        Text("Alerts", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = AccentBlue)
                        Spacer(modifier = Modifier.height(6.dp))
                        Text("Alert type", fontSize = 15.sp, fontWeight = FontWeight.Medium, color = TextPrimary)
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            AlertStrength.entries.forEach { strength ->
                                FilterChip(
                                    selected = defaultAlertStrength == strength,
                                    onClick = {
                                        defaultAlertStrength = strength
                                        AlertPreferences.setDefaultAlertStrength(context, strength)
                                    },
                                    label = { Text(strength.label, fontSize = 13.sp) }
                                )
                            }
                        }
                    }

                    item {
                        Text("Alert background", fontSize = 15.sp, fontWeight = FontWeight.Medium, color = TextPrimary)
                        Text(
                            "Choose an image or color for the background of your alerts.",
                            fontSize = 12.sp,
                            color = TextSecondary
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            AlertBackgroundPreset.entries.forEach { preset ->
                                val isSelected = alertBgImageUri == null && selectedAlertBgPreset == preset
                                Box(
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(
                                            Brush.verticalGradient(listOf(preset.startColor, preset.endColor))
                                        )
                                        .border(
                                            width = if (isSelected) 2.5.dp else 1.dp,
                                            color = if (isSelected) AccentBlue else DividerGray,
                                            shape = RoundedCornerShape(10.dp)
                                        )
                                        .clickable {
                                            alertBgImageUri = null
                                            selectedAlertBgPreset = preset
                                            AlertPreferences.setAlertBackgroundPreset(context, preset)
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (isSelected) {
                                        Icon(
                                            imageVector = Icons.Default.Check,
                                            contentDescription = preset.label,
                                            tint = Color.White,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                            }
                            Surface(
                                color = BgGray,
                                shape = RoundedCornerShape(10.dp),
                                border = if (alertBgImageUri != null) {
                                    androidx.compose.foundation.BorderStroke(2.dp, AccentBlue)
                                } else null,
                                modifier = Modifier
                                    .size(38.dp)
                                    .clickable {
                                        alertBgPickerLauncher.launch(arrayOf("image/*"))
                                    }
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Outlined.Image,
                                        contentDescription = "Choose image",
                                        tint = AccentBlue,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }
                    }

                    item {
                        Surface(
                            color = BgGray,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    TimePickerDialog(
                                        context,
                                        { _, hour, minute ->
                                            AlertPreferences.setAllDayAlertTime(context, hour, minute)
                                            allDayAlertTimeLabel = AlertPreferences.formatAllDayAlertTime(context)
                                        },
                                        AlertPreferences.getAllDayAlertHour(context),
                                        AlertPreferences.getAllDayAlertMinute(context),
                                        false
                                    ).show()
                                }
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text(
                                    text = "Alert time for all-day reminders",
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = TextPrimary
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = allDayAlertTimeLabel,
                                    fontSize = 13.sp,
                                    color = AccentBlue
                                )
                            }
                        }
                    }

                    item {
                        HorizontalDivider(color = DividerGray)
                        Spacer(modifier = Modifier.height(8.dp))
                        Text("Alarm Ringtone", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = AccentBlue)
                        Spacer(modifier = Modifier.height(4.dp))
                        Surface(
                            color = BgGray,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    val currentUri = AlertPreferences.getRingtoneUri(context)
                                    val intent = Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
                                        putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALARM)
                                        putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, "Select Reminder Ringtone")
                                        putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, currentUri)
                                        putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
                                        putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, true)
                                    }
                                    ringtonePickerLauncher.launch(intent)
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Outlined.NotificationsActive, contentDescription = null, tint = AccentBlue)
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(ringtoneTitle, color = TextPrimary, modifier = Modifier.weight(1f))
                                Text("Change", color = AccentBlue, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                            }
                        }
                    }

                    item {
                        Text("Vibration Pattern", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = AccentBlue)
                        Spacer(modifier = Modifier.height(4.dp))
                        AlertPreferences.VIBRATION_LABELS.forEachIndexed { idx, label ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        selectedVibrationIndex = idx
                                        AlertPreferences.setVibrationIndex(context, idx)
                                    }
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(
                                    selected = selectedVibrationIndex == idx,
                                    onClick = {
                                        selectedVibrationIndex = idx
                                        AlertPreferences.setVibrationIndex(context, idx)
                                    }
                                )
                                Text(label, color = TextPrimary, fontSize = 14.sp)
                            }
                        }
                    }

                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Remind every ${watchPulseIntervalSec}s on Watch", color = TextPrimary, fontWeight = FontWeight.Medium)
                                Text(
                                    if (watchPulseDurationSec == 0) "Re-alert Galaxy Watch until dismissed"
                                    else "Re-alert Galaxy Watch for up to ${watchPulseDurationSec / 60} min or until dismissed",
                                    fontSize = 12.sp,
                                    color = TextSecondary
                                )
                            }
                            Switch(
                                checked = watchPulseEnabled,
                                onCheckedChange = { enabled ->
                                    watchPulseEnabled = enabled
                                    AlertPreferences.setWatchPulseEnabled(context, enabled)
                                }
                            )
                        }
                    }

                    if (watchPulseEnabled) {
                        item {
                            Text("Seconds between watch alerts", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = AccentBlue)
                            Spacer(modifier = Modifier.height(6.dp))
                            val intervalValue = watchIntervalText.toIntOrNull()
                            OutlinedTextField(
                                value = watchIntervalText,
                                onValueChange = { raw ->
                                    val digits = raw.filter { it.isDigit() }.take(3)
                                    watchIntervalText = digits
                                    val parsed = digits.toIntOrNull()
                                    if (parsed != null && parsed in 3..300) {
                                        watchPulseIntervalSec = parsed
                                        AlertPreferences.setWatchPulseIntervalSec(context, parsed)
                                    }
                                },
                                singleLine = true,
                                isError = intervalValue == null || intervalValue !in 3..300,
                                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                                    keyboardType = androidx.compose.ui.text.input.KeyboardType.Number
                                ),
                                supportingText = { Text("Enter 3 to 300 seconds", fontSize = 12.sp) },
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text("Keep re-alerting the watch for", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = AccentBlue)
                            Spacer(modifier = Modifier.height(6.dp))
                            val durationPresets = listOf(60 to "1 min", 120 to "2 min", 300 to "5 min", 600 to "10 min")
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                durationPresets.forEach { (seconds, label) ->
                                    FilterChip(
                                        selected = watchPulseDurationSec == seconds,
                                        onClick = {
                                            watchPulseDurationSec = seconds
                                            AlertPreferences.setWatchPulseDurationSec(context, seconds)
                                        },
                                        label = { Text(label, fontSize = 12.sp) }
                                    )
                                }
                            }
                            FilterChip(
                                selected = watchPulseDurationSec == 0,
                                onClick = {
                                    watchPulseDurationSec = 0
                                    AlertPreferences.setWatchPulseDurationSec(context, 0)
                                },
                                label = { Text("Until dismissed", fontSize = 12.sp) }
                            )
                        }
                    }

                    item {
                        OutlinedButton(
                            onClick = { AlertPreferences.playTestAlert(context) },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text("Test Ringtone & Vibration (3s)", color = AccentBlue)
                        }
                    }

                    item {
                        HorizontalDivider(color = DividerGray)
                        Spacer(modifier = Modifier.height(8.dp))
                        Text("Widget Accent Color", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = AccentBlue)
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            WidgetColorTheme.entries.forEach { theme ->
                                val isSelected = selectedWidgetTheme == theme
                                Box(
                                    modifier = Modifier
                                        .size(38.dp)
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
                    }

                    item {
                        HorizontalDivider(color = DividerGray)
                        Spacer(modifier = Modifier.height(8.dp))
                        Text("Auto-Delete Completed Reminders", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = AccentBlue)
                        Spacer(modifier = Modifier.height(6.dp))
                        val dayPresets = listOf(7, 14, 30, 90, 0)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            dayPresets.forEach { days ->
                                val label = if (days == 0) "Never" else "${days}d"
                                FilterChip(
                                    selected = completedRetentionDays == days,
                                    onClick = {
                                        completedRetentionDays = days
                                        AlertPreferences.setCompletedRetentionDays(context, days)
                                    },
                                    label = { Text(label, fontSize = 12.sp) }
                                )
                            }
                        }
                    }

                    item {
                        Text("Auto-Delete Recycle Items", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = AccentBlue)
                        Spacer(modifier = Modifier.height(6.dp))
                        val dayPresets = listOf(7, 14, 30, 90, 0)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            dayPresets.forEach { days ->
                                val label = if (days == 0) "Never" else "${days}d"
                                FilterChip(
                                    selected = recycleRetentionDays == days,
                                    onClick = {
                                        recycleRetentionDays = days
                                        AlertPreferences.setRecycleRetentionDays(context, days)
                                    },
                                    label = { Text(label, fontSize = 12.sp) }
                                )
                            }
                        }
                    }

                    item {
                        HorizontalDivider(color = DividerGray)
                        Spacer(modifier = Modifier.height(8.dp))
                        Text("Swipe left to delete", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = AccentBlue)
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            "Swipe distance needed: ${swipeDeletePercent}% of the card width. Lower is easier. Deleted reminders go to Recycle.",
                            fontSize = 12.sp,
                            color = TextSecondary
                        )
                        Slider(
                            value = swipeDeletePercent.toFloat(),
                            onValueChange = { swipeDeletePercent = Math.round(it / 5f) * 5 },
                            onValueChangeFinished = {
                                AlertPreferences.setSwipeDeletePercent(context, swipeDeletePercent)
                            },
                            valueRange = 20f..90f,
                            steps = 13
                        )
                    }

                    item {
                        HorizontalDivider(color = DividerGray)
                        Spacer(modifier = Modifier.height(8.dp))
                        Text("Reminder Log (auto-delete)", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = AccentBlue)
                        Spacer(modifier = Modifier.height(6.dp))
                        val logDayPresets = listOf(7, 14, 30, 90, 0)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            logDayPresets.forEach { days ->
                                val label = if (days == 0) "Never" else "${days}d"
                                FilterChip(
                                    selected = logRetentionDays == days,
                                    onClick = {
                                        logRetentionDays = days
                                        AlertPreferences.setLogRetentionDays(context, days)
                                        ReminderLog.purgeOld(context)
                                    },
                                    label = { Text(label, fontSize = 12.sp) }
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = { showLogDialog = true },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("View reminder log", color = AccentBlue)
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

    if (showLogDialog) {
        var logEntries by remember { mutableStateOf(ReminderLog.getAll(context)) }
        val logTimeFormat = remember { SimpleDateFormat("EEE, MMM d, h:mm:ss a", Locale.getDefault()) }
        AlertDialog(
            onDismissRequest = { showLogDialog = false },
            containerColor = CardWhite,
            title = { Text("Reminder log", color = TextPrimary, fontWeight = FontWeight.Bold) },
            text = {
                if (logEntries.isEmpty()) {
                    Text("No reminders have triggered yet.", color = TextSecondary)
                } else {
                    LazyColumn(
                        modifier = Modifier.heightIn(max = 480.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        itemsIndexed(logEntries) { _, entry ->
                            Column(modifier = Modifier.fillMaxWidth()) {
                                Text(
                                    entry.title,
                                    color = TextPrimary,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 14.sp
                                )
                                Text(
                                    "Triggered: ${logTimeFormat.format(Date(entry.triggeredAtMillis))}",
                                    color = TextSecondary,
                                    fontSize = 12.sp
                                )
                                val outcomeTime = entry.outcomeAtMillis
                                Text(
                                    if (outcomeTime != null) {
                                        "${ReminderLog.outcomeLabel(entry.outcome)}: ${logTimeFormat.format(Date(outcomeTime))}"
                                    } else {
                                        ReminderLog.outcomeLabel(entry.outcome)
                                    },
                                    color = AccentBlue,
                                    fontSize = 12.sp
                                )
                            }
                        }
                    }
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        ReminderLog.clear(context)
                        logEntries = ReminderLog.getAll(context)
                    }
                ) {
                    Text("Clear log", color = TextSecondary)
                }
            },
            confirmButton = {
                TextButton(onClick = { showLogDialog = false }) {
                    Text("Close", color = AccentBlue, fontWeight = FontWeight.Bold)
                }
            }
        )
    }

    if (showVoiceSheet) {
        ModalBottomSheet(
            onDismissRequest = { closeVoiceSheet() },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = CardWhite,
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(
                    imageVector = Icons.Default.Mic,
                    contentDescription = null,
                    tint = if (voiceFailed) TextSecondary else AccentBlue,
                    modifier = Modifier.size(44.dp)
                )
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = voiceStatus,
                    color = TextPrimary,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 17.sp
                )
                if (voicePartialText.isNotBlank() && !voiceFailed) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = voicePartialText,
                        color = TextSecondary,
                        fontSize = 15.sp,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                    )
                }
                Spacer(modifier = Modifier.height(18.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedButton(
                        onClick = { closeVoiceSheet() },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Cancel", color = TextSecondary)
                    }
                    Button(
                        onClick = {
                            if (voiceFailed) {
                                beginListening()
                            } else {
                                try {
                                    recognizerHolder[0]?.stopListening()
                                } catch (_: Exception) {
                                }
                            }
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(if (voiceFailed) "Try again" else "Done")
                    }
                }
                Spacer(modifier = Modifier.height(28.dp))
            }
        }
    }

    if (showAboutDialog) {
        val aboutBody = listOf(
            "Version ${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})",
            "Package: ${BuildConfig.APPLICATION_ID}",
            "",
            "Includes Voice & Screenshot OCR Import, Custom Repeat Rules, Galaxy Watch 9 Alerts, Do Not Disturb Respect, Recycle Bin, JSON Backup/Restore, System Dark/Light Mode, and Home Screen Widgets."
        ).joinToString(Character.toString(10.toChar()))

        AlertDialog(
            onDismissRequest = { showAboutDialog = false },
            containerColor = CardWhite,
            title = { Text("About MyReminder", color = TextPrimary, fontWeight = FontWeight.Bold) },
            text = { Text(aboutBody, color = TextSecondary, fontSize = 14.sp) },
            confirmButton = {
                TextButton(onClick = { showAboutDialog = false }) {
                    Text("OK", color = AccentBlue, fontWeight = FontWeight.Bold)
                }
            }
        )
    }
}