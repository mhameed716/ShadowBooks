package com.shadowbooks.ui

import android.Manifest
import android.app.Activity
import android.app.TimePickerDialog
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.shadowbooks.reminder.StudyAlarmItem
import com.shadowbooks.reminder.StudyReminder
import com.shadowbooks.reminder.StudySounds
import com.shadowbooks.reminder.VolumeButtonAction
import com.shadowbooks.store.StoreContent
import com.shadowbooks.store.StoreDownloadState
import com.shadowbooks.store.StoreDownloader
import com.shadowbooks.store.StoreEntry
import com.shadowbooks.store.TrashBin
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val RemBg = Color(0xFF071326)
private val RemSurface = Color(0xFF0F1F36)
private val RemCard = Color(0xFF13233A)
private val RemCardAlt = Color(0xFF1A2F4D)
private val RemLine = Color(0xFF233B5C)
private val RemCyan = Color(0xFF65D4FA)
private val RemCyanInk = Color(0xFF041C2B)
private val RemMuted = Color(0xFF9DADC0)
private val RemOk = Color(0xFF7BE495)
private val RemWarn = Color(0xFFFFD166)
private val RemDanger = Color(0xFFFF9D9D)

private enum class ReminderTab(val label: String) {
    Alarms("منبّه المذاكرة"),
    Stopwatch("ساعة المذاكرة"),
}

private enum class ReminderRoute {
    Home,
    Settings,
    SoundPicker,
}

private data class SoundPickerRequest(
    val allowInheritDefault: Boolean,
    val initialKey: String?,
    val initialRingtoneUri: String?,
    val returnTo: ReminderRoute,
    val onChosen: (soundKey: String?, ringtoneUri: String?) -> Unit,
)

private data class StopwatchLap(
    val number: Int,
    val splitMs: Long,
    val totalMs: Long,
)

/** Persistent daily stopwatch storage so study time survives locking the screen or leaving the app. */
private object StudyStopwatchPrefs {
    private const val PREFS = "study_stopwatch"
    private const val KEY_ACCUM_MS = "accum_ms"
    private const val KEY_RUNNING = "running"
    private const val KEY_START_ELAPSED = "start_elapsed"
    private const val KEY_START_WALL = "start_wall"
    private const val KEY_TODAY_DATE = "today_date"
    private const val KEY_TODAY_TOTAL_MS = "today_total_ms"
    private const val KEY_LAPS = "laps_csv"

    private fun todayKey(): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun load(context: Context): StopwatchSnapshot {
        val p = prefs(context)
        val today = todayKey()
        val storedDate = p.getString(KEY_TODAY_DATE, today)
        val todayTotal = if (storedDate == today) p.getLong(KEY_TODAY_TOTAL_MS, 0L).coerceAtLeast(0L) else 0L
        if (storedDate != today) {
            p.edit().putString(KEY_TODAY_DATE, today).putLong(KEY_TODAY_TOTAL_MS, 0L).apply()
        }
        val running = p.getBoolean(KEY_RUNNING, false)
        val accum = p.getLong(KEY_ACCUM_MS, 0L).coerceAtLeast(0L)
        val startElapsed = p.getLong(KEY_START_ELAPSED, 0L)
        val startWall = p.getLong(KEY_START_WALL, 0L)
        val laps = p.getString(KEY_LAPS, "").orEmpty()
            .split(';')
            .mapNotNull { row ->
                val parts = row.split(',')
                if (parts.size != 3) null else {
                    val n = parts[0].toIntOrNull() ?: return@mapNotNull null
                    val split = parts[1].toLongOrNull() ?: return@mapNotNull null
                    val total = parts[2].toLongOrNull() ?: return@mapNotNull null
                    StopwatchLap(n, split, total)
                }
            }
        return StopwatchSnapshot(
            accumMs = accum,
            running = running,
            startElapsed = startElapsed,
            startWall = startWall,
            todaySavedMs = todayTotal,
            laps = laps,
        )
    }

    fun currentSessionMs(snap: StopwatchSnapshot): Long {
        if (!snap.running) return snap.accumMs
        val nowElapsed = SystemClock.elapsedRealtime()
        val delta = if (snap.startElapsed > 0L && nowElapsed >= snap.startElapsed) {
            nowElapsed - snap.startElapsed
        } else if (snap.startWall > 0L) {
            (System.currentTimeMillis() - snap.startWall).coerceAtLeast(0L)
        } else {
            0L
        }
        return snap.accumMs + delta
    }

    fun save(context: Context, snap: StopwatchSnapshot) {
        val lapsCsv = snap.laps.joinToString(";") { "${it.number},${it.splitMs},${it.totalMs}" }
        prefs(context).edit()
            .putLong(KEY_ACCUM_MS, snap.accumMs.coerceAtLeast(0L))
            .putBoolean(KEY_RUNNING, snap.running)
            .putLong(KEY_START_ELAPSED, snap.startElapsed)
            .putLong(KEY_START_WALL, snap.startWall)
            .putString(KEY_TODAY_DATE, todayKey())
            .putLong(KEY_TODAY_TOTAL_MS, snap.todaySavedMs.coerceAtLeast(0L))
            .putString(KEY_LAPS, lapsCsv)
            .apply()
    }
}

private data class StopwatchSnapshot(
    val accumMs: Long,
    val running: Boolean,
    val startElapsed: Long,
    val startWall: Long,
    val todaySavedMs: Long,
    val laps: List<StopwatchLap>,
)

/**
 * Full-screen «تذكير المذاكرة» room in dark Navy & Cyan with exactly two tabs:
 * - «منبّه المذاكرة»: multi-alarm list, weekday repeat, multi-select delete, settings.
 * - «ساعة المذاكرة»: persistent circular study stopwatch with laps and daily total.
 */
@Composable
fun StudyReminderScreen(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val reminderVersion = StudyReminder.version
    val installedVersion = StoreContent.installedVersion

    var activeTab by rememberSaveable { mutableStateOf(ReminderTab.Alarms) }
    var route by remember { mutableStateOf(ReminderRoute.Home) }
    var soundPickerRequest by remember { mutableStateOf<SoundPickerRequest?>(null) }
    var editingAlarm by remember { mutableStateOf<StudyAlarmItem?>(null) }
    var isCreatingAlarm by remember { mutableStateOf(false) }
    var selectMode by remember { mutableStateOf(false) }
    val selectedIds = remember { mutableStateListOf<Int>() }
    var showBulkDeleteConfirm by remember { mutableStateOf(false) }
    var showMenu by remember { mutableStateOf(false) }
    var permissionTick by remember { mutableIntStateOf(0) }

    var catalog by remember { mutableStateOf(StoreContent.cachedCatalog(context)) }
    var refreshingCatalog by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    val notificationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) {
        permissionTick++
    }

    LaunchedEffect(Unit) {
        StoreContent.refreshCatalog(context).onSuccess { catalog = it }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                permissionTick++
                StudyReminder.scheduleAll(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            StudySounds.stopPreview()
        }
    }

    val alarms = remember(reminderVersion) { StudyReminder.alarms(context) }
    val weekStartDay = remember(reminderVersion) { StudyReminder.weekStartDay(context) }
    val showCentiseconds = remember(reminderVersion) { StudyReminder.stopwatchShowCentiseconds(context) }
    val keepScreenOn = remember(reminderVersion) { StudyReminder.stopwatchKeepScreenOn(context) }

    // Keep screen awake only when inside the stopwatch tab and the setting is enabled.
    val hostActivity = remember(context) { context.findActivity() }
    DisposableEffect(hostActivity, route, activeTab, keepScreenOn) {
        val shouldKeep = route == ReminderRoute.Home && activeTab == ReminderTab.Stopwatch && keepScreenOn
        if (shouldKeep) {
            hostActivity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            if (shouldKeep) {
                hostActivity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }
    }

    fun requestNotificationsIfNeeded() {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    // Stopwatch reactive state persisted across tab switches / screen locks / restarts.
    var swSnap by remember { mutableStateOf(StudyStopwatchPrefs.load(context)) }
    var swDisplayMs by remember { mutableLongStateOf(StudyStopwatchPrefs.currentSessionMs(swSnap)) }
    LaunchedEffect(swSnap.running, swSnap.accumMs, swSnap.startElapsed) {
        swDisplayMs = StudyStopwatchPrefs.currentSessionMs(swSnap)
        while (swSnap.running) {
            delay(33L)
            swDisplayMs = StudyStopwatchPrefs.currentSessionMs(swSnap)
        }
    }

    Dialog(
        onDismissRequest = {
            when {
                route == ReminderRoute.SoundPicker -> {
                    StudySounds.stopPreview()
                    route = soundPickerRequest?.returnTo ?: ReminderRoute.Settings
                    soundPickerRequest = null
                }
                route == ReminderRoute.Settings -> route = ReminderRoute.Home
                selectMode -> {
                    selectMode = false
                    selectedIds.clear()
                }
                else -> {
                    StudySounds.stopPreview()
                    onDismiss()
                }
            }
        },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            BackHandler {
                when {
                    route == ReminderRoute.SoundPicker -> {
                        StudySounds.stopPreview()
                        route = soundPickerRequest?.returnTo ?: ReminderRoute.Settings
                        soundPickerRequest = null
                    }
                    route == ReminderRoute.Settings -> route = ReminderRoute.Home
                    selectMode -> {
                        selectMode = false
                        selectedIds.clear()
                    }
                    else -> {
                        StudySounds.stopPreview()
                        onDismiss()
                    }
                }
            }

            when (route) {
                ReminderRoute.SoundPicker -> {
                    val req = soundPickerRequest
                    if (req != null) {
                        StudySoundPickerScreen(
                            allowInheritDefault = req.allowInheritDefault,
                            selectedKey = req.initialKey,
                            selectedRingtoneUri = req.initialRingtoneUri,
                            catalog = catalog,
                            installedVersion = installedVersion,
                            refreshing = refreshingCatalog,
                            onRefreshCatalog = {
                                if (!refreshingCatalog) {
                                    refreshingCatalog = true
                                    scope.launch {
                                        StoreContent.refreshCatalog(context).onSuccess { catalog = it }
                                        refreshingCatalog = false
                                    }
                                }
                            },
                            onSelect = { newKey, newUri ->
                                req.onChosen(newKey, newUri)
                                soundPickerRequest = req.copy(
                                    initialKey = newKey,
                                    initialRingtoneUri = newUri,
                                )
                            },
                            onRequestNotificationPermission = ::requestNotificationsIfNeeded,
                            onBack = {
                                StudySounds.stopPreview()
                                route = req.returnTo
                                soundPickerRequest = null
                            },
                        )
                    } else {
                        route = ReminderRoute.Home
                    }
                }

                ReminderRoute.Settings -> {
                    val downloadableSoundCount = remember(catalog, installedVersion) {
                        StudySounds.downloadableStoreSounds(context, catalog).size
                    }
                    StudyReminderSettingsScreen(
                        reminderVersion = reminderVersion,
                        permissionTick = permissionTick,
                        downloadableSoundCount = downloadableSoundCount,
                        onOpenSoundPicker = {
                            soundPickerRequest = SoundPickerRequest(
                                allowInheritDefault = false,
                                initialKey = StudySounds.selectedKey(context),
                                initialRingtoneUri = StudySounds.ringtoneUri(context)?.toString(),
                                returnTo = ReminderRoute.Settings,
                                onChosen = { chosenKey, chosenUri ->
                                    val key = chosenKey ?: ""
                                    if (key == StudySounds.SYSTEM_KEY && !chosenUri.isNullOrBlank()) {
                                        StudySounds.setRingtoneUri(context, Uri.parse(chosenUri))
                                    }
                                    StudySounds.setSelected(context, key)
                                    StudyReminder.scheduleAll(context)
                                },
                            )
                            route = ReminderRoute.SoundPicker
                        },
                        onRequestNotificationPermission = ::requestNotificationsIfNeeded,
                        onPermissionCheckBump = { permissionTick++ },
                        onBack = { route = ReminderRoute.Home },
                    )
                }

                ReminderRoute.Home -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(RemBg)
                            .safeDrawingPadding(),
                    ) {
                        // Top bar (normal or multi-select mode matching reference screenshots)
                        if (selectMode && activeTab == ReminderTab.Alarms) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(RemSurface)
                                    .padding(horizontal = 10.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                IconButton(
                                    onClick = {
                                        selectMode = false
                                        selectedIds.clear()
                                    },
                                ) {
                                    Icon(Icons.Filled.Close, contentDescription = "إلغاء التحديد", tint = Color.White)
                                }
                                Text(
                                    text = if (selectedIds.isEmpty()) "تحديد المنبّهات" else "تم تحديد ${selectedIds.size}",
                                    color = Color.White,
                                    fontFamily = SettingsFont,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 17.sp,
                                    modifier = Modifier.weight(1f),
                                )
                                val allSelected = alarms.isNotEmpty() && selectedIds.size == alarms.size
                                IconButton(
                                    onClick = {
                                        if (allSelected) {
                                            selectedIds.clear()
                                        } else {
                                            selectedIds.clear()
                                            selectedIds.addAll(alarms.map(StudyAlarmItem::id))
                                        }
                                    },
                                ) {
                                    Icon(
                                        Icons.Filled.SelectAll,
                                        contentDescription = "تحديد الكل",
                                        tint = if (allSelected) RemCyan else Color.White,
                                    )
                                }
                            }
                        } else {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 8.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                IconButton(
                                    onClick = {
                                        StudySounds.stopPreview()
                                        onDismiss()
                                    },
                                ) {
                                    Icon(
                                        Icons.AutoMirrored.Filled.ArrowBack,
                                        contentDescription = "رجوع",
                                        tint = RemCyan,
                                    )
                                }
                                Text(
                                    text = activeTab.label,
                                    color = Color.White,
                                    fontFamily = SettingsFont,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 24.sp,
                                    modifier = Modifier.weight(1f).padding(start = 4.dp),
                                )
                                Box {
                                    IconButton(onClick = { showMenu = true }) {
                                        Icon(Icons.Filled.MoreVert, contentDescription = "القائمة", tint = Color.White)
                                    }
                                    DropdownMenu(
                                        expanded = showMenu,
                                        onDismissRequest = { showMenu = false },
                                        containerColor = RemCardAlt,
                                    ) {
                                        if (activeTab == ReminderTab.Alarms && alarms.isNotEmpty()) {
                                            DropdownMenuItem(
                                                text = {
                                                    Text("تحديد", color = Color.White, fontFamily = SettingsFont, fontSize = 14.sp)
                                                },
                                                onClick = {
                                                    showMenu = false
                                                    selectMode = true
                                                    selectedIds.clear()
                                                },
                                            )
                                        }
                                        if (activeTab == ReminderTab.Stopwatch && swSnap.todaySavedMs > 0L) {
                                            DropdownMenuItem(
                                                text = {
                                                    Text("تصفير سجل اليوم", color = Color.White, fontFamily = SettingsFont, fontSize = 14.sp)
                                                },
                                                onClick = {
                                                    showMenu = false
                                                    val updated = swSnap.copy(todaySavedMs = 0L)
                                                    swSnap = updated
                                                    StudyStopwatchPrefs.save(context, updated)
                                                },
                                            )
                                        }
                                        DropdownMenuItem(
                                            text = {
                                                Text("الإعدادات", color = Color.White, fontFamily = SettingsFont, fontSize = 14.sp)
                                            },
                                            onClick = {
                                                showMenu = false
                                                route = ReminderRoute.Settings
                                            },
                                        )
                                    }
                                }
                            }
                        }

                        // Content body
                        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                            when (activeTab) {
                                ReminderTab.Alarms -> {
                                    AlarmsTabBody(
                                        alarms = alarms,
                                        weekStartDay = weekStartDay,
                                        selectMode = selectMode,
                                        selectedIds = selectedIds,
                                        onToggleAlarm = { alarm, enabled ->
                                            if (enabled) requestNotificationsIfNeeded()
                                            val triggerAt = StudyReminder.setAlarmEnabled(context, alarm.id, enabled)
                                            if (enabled && triggerAt != null) {
                                                Toast.makeText(
                                                    context,
                                                    StudyReminder.formatRemainingUntil(triggerAt),
                                                    Toast.LENGTH_SHORT,
                                                ).show()
                                            }
                                        },
                                        onClickAlarm = { alarm ->
                                            if (selectMode) {
                                                if (alarm.id in selectedIds) selectedIds.remove(alarm.id)
                                                else selectedIds.add(alarm.id)
                                            } else {
                                                isCreatingAlarm = false
                                                editingAlarm = alarm
                                            }
                                        },
                                        onLongPressAlarm = { alarm ->
                                            if (!selectMode) {
                                                selectMode = true
                                                selectedIds.clear()
                                                selectedIds.add(alarm.id)
                                            }
                                        },
                                        onAddClick = {
                                            val now = Calendar.getInstance()
                                            isCreatingAlarm = true
                                            editingAlarm = StudyAlarmItem(
                                                id = 0,
                                                hour = now.get(Calendar.HOUR_OF_DAY),
                                                minute = now.get(Calendar.MINUTE),
                                                enabled = true,
                                                label = "",
                                                daysOfWeek = StudyReminder.ALL_DAYS,
                                                soundKey = null,
                                                ringtoneUri = null,
                                                vibrate = StudyReminder.defaultVibrate(context),
                                            )
                                        },
                                    )
                                }

                                ReminderTab.Stopwatch -> {
                                    StopwatchTabBody(
                                        displayMs = swDisplayMs,
                                        running = swSnap.running,
                                        todayTotalMs = swSnap.todaySavedMs + swDisplayMs,
                                        showCentiseconds = showCentiseconds,
                                        laps = swSnap.laps,
                                        onToggleRun = {
                                            val updated = if (swSnap.running) {
                                                val elapsed = StudyStopwatchPrefs.currentSessionMs(swSnap)
                                                swSnap.copy(
                                                    accumMs = elapsed,
                                                    running = false,
                                                    startElapsed = 0L,
                                                    startWall = 0L,
                                                )
                                            } else {
                                                swSnap.copy(
                                                    running = true,
                                                    startElapsed = SystemClock.elapsedRealtime(),
                                                    startWall = System.currentTimeMillis(),
                                                )
                                            }
                                            swSnap = updated
                                            swDisplayMs = StudyStopwatchPrefs.currentSessionMs(updated)
                                            StudyStopwatchPrefs.save(context, updated)
                                        },
                                        onLap = {
                                            val total = StudyStopwatchPrefs.currentSessionMs(swSnap)
                                            val prevTotal = swSnap.laps.firstOrNull()?.totalMs ?: 0L
                                            val newLap = StopwatchLap(
                                                number = swSnap.laps.size + 1,
                                                splitMs = (total - prevTotal).coerceAtLeast(0L),
                                                totalMs = total,
                                            )
                                            val updated = swSnap.copy(laps = listOf(newLap) + swSnap.laps)
                                            swSnap = updated
                                            StudyStopwatchPrefs.save(context, updated)
                                        },
                                        onReset = {
                                            val session = StudyStopwatchPrefs.currentSessionMs(swSnap)
                                            val updated = StopwatchSnapshot(
                                                accumMs = 0L,
                                                running = false,
                                                startElapsed = 0L,
                                                startWall = 0L,
                                                todaySavedMs = swSnap.todaySavedMs + session,
                                                laps = emptyList(),
                                            )
                                            swSnap = updated
                                            swDisplayMs = 0L
                                            StudyStopwatchPrefs.save(context, updated)
                                            if (session >= 1_000L) {
                                                Toast.makeText(
                                                    context,
                                                    "تم حفظ الجلسة في مجموع اليوم",
                                                    Toast.LENGTH_SHORT,
                                                ).show()
                                            }
                                        },
                                    )
                                }
                            }
                        }

                        // Bottom bar: either multi-select delete bar or the 2 tabs ONLY
                        HorizontalDivider(color = RemLine)
                        if (selectMode && activeTab == ReminderTab.Alarms) {
                            val enabledDelete = selectedIds.isNotEmpty()
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(RemSurface)
                                    .clickable(enabled = enabledDelete) { showBulkDeleteConfirm = true }
                                    .padding(vertical = 12.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Icon(
                                    Icons.Filled.DeleteOutline,
                                    contentDescription = "حذف",
                                    tint = if (enabledDelete) RemDanger else RemMuted.copy(alpha = 0.4f),
                                    modifier = Modifier.size(24.dp),
                                )
                                Text(
                                    "حذف",
                                    color = if (enabledDelete) RemDanger else RemMuted.copy(alpha = 0.4f),
                                    fontFamily = SettingsFont,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.sp,
                                )
                            }
                        } else {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(RemSurface)
                                    .padding(vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceEvenly,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                ReminderTab.entries.forEach { tab ->
                                    val selected = tab == activeTab
                                    val icon = when (tab) {
                                        ReminderTab.Alarms -> Icons.Filled.Alarm
                                        ReminderTab.Stopwatch -> Icons.Filled.Timer
                                    }
                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(14.dp))
                                            .clickable(role = Role.Tab) {
                                                activeTab = tab
                                                selectMode = false
                                                selectedIds.clear()
                                                showMenu = false
                                            }
                                            .padding(vertical = 6.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(3.dp),
                                    ) {
                                        Icon(
                                            imageVector = icon,
                                            contentDescription = tab.label,
                                            tint = if (selected) RemCyan else RemMuted,
                                            modifier = Modifier.size(24.dp),
                                        )
                                        Text(
                                            text = tab.label,
                                            color = if (selected) RemCyan else RemMuted,
                                            fontFamily = SettingsFont,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                            fontSize = 12.sp,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Alarm add / edit dialog
            val targetAlarm = editingAlarm
            if (targetAlarm != null && route == ReminderRoute.Home) {
                AlarmEditorDialog(
                    initial = targetAlarm,
                    isNew = isCreatingAlarm,
                    weekStartDay = weekStartDay,
                    onPickSound = { draft ->
                        editingAlarm = draft
                        soundPickerRequest = SoundPickerRequest(
                            allowInheritDefault = true,
                            initialKey = draft.soundKey,
                            initialRingtoneUri = draft.ringtoneUri,
                            returnTo = ReminderRoute.Home,
                            onChosen = { chosenKey, chosenUri ->
                                editingAlarm = (editingAlarm ?: draft).copy(
                                    soundKey = chosenKey,
                                    ringtoneUri = chosenUri,
                                )
                            },
                        )
                        route = ReminderRoute.SoundPicker
                    },
                    onSave = { saved ->
                        requestNotificationsIfNeeded()
                        val active = if (isCreatingAlarm) {
                            StudyReminder.addAlarm(
                                context = context,
                                hour = saved.hour,
                                minute = saved.minute,
                                label = saved.label,
                                daysOfWeek = saved.daysOfWeek,
                                soundKey = saved.soundKey,
                                ringtoneUri = saved.ringtoneUri,
                                vibrate = saved.vibrate,
                                enabled = true,
                            )
                        } else {
                            StudyReminder.updateAlarm(context, saved.copy(enabled = true))
                            saved.copy(enabled = true)
                        }
                        val nextAt = StudyReminder.computeNextTriggerMillisForDays(
                            hour = active.hour,
                            minute = active.minute,
                            daysOfWeek = active.daysOfWeek,
                            nowMillis = System.currentTimeMillis(),
                        )
                        Toast.makeText(
                            context,
                            StudyReminder.formatRemainingUntil(nextAt),
                            Toast.LENGTH_SHORT,
                        ).show()
                        editingAlarm = null
                    },
                    onDelete = if (isCreatingAlarm) {
                        null
                    } else {
                        {
                            StudyReminder.deleteAlarm(context, targetAlarm.id)
                            editingAlarm = null
                        }
                    },
                    onDismiss = { editingAlarm = null },
                )
            }

            if (showBulkDeleteConfirm) {
                val count = selectedIds.size
                AlertDialog(
                    onDismissRequest = { showBulkDeleteConfirm = false },
                    containerColor = RemCard,
                    title = {
                        Text(
                            "حذف المنبّهات المحددة",
                            color = Color.White,
                            fontFamily = SettingsFont,
                            fontWeight = FontWeight.Bold,
                        )
                    },
                    text = {
                        Text(
                            if (count == 1) "هل تريد حذف المنبّه المحدد؟" else "هل تريد حذف $count منبّهات محددة؟",
                            color = RemMuted,
                            fontFamily = SettingsFont,
                            fontSize = 14.sp,
                        )
                    },
                    confirmButton = {
                        TextButton(
                            onClick = {
                                StudyReminder.deleteAlarms(context, selectedIds.toList())
                                selectedIds.clear()
                                selectMode = false
                                showBulkDeleteConfirm = false
                            },
                        ) {
                            Text("حذف", color = RemDanger, fontFamily = SettingsFont, fontWeight = FontWeight.Bold)
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { showBulkDeleteConfirm = false }) {
                            Text("إلغاء", color = RemCyan, fontFamily = SettingsFont)
                        }
                    },
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AlarmsTabBody(
    alarms: List<StudyAlarmItem>,
    weekStartDay: Int,
    selectMode: Boolean,
    selectedIds: List<Int>,
    onToggleAlarm: (StudyAlarmItem, Boolean) -> Unit,
    onClickAlarm: (StudyAlarmItem) -> Unit,
    onLongPressAlarm: (StudyAlarmItem) -> Unit,
    onAddClick: () -> Unit,
) {
    val context = LocalContext.current
    Box(modifier = Modifier.fillMaxSize()) {
        if (alarms.isEmpty()) {
            Column(
                modifier = Modifier.fillMaxSize().padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(76.dp)
                        .clip(CircleShape)
                        .background(RemCyan.copy(alpha = 0.12f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Filled.Alarm,
                        contentDescription = null,
                        tint = RemCyan,
                        modifier = Modifier.size(38.dp),
                    )
                }
                Spacer(Modifier.height(14.dp))
                Text(
                    "لا توجد منبّهات بعد",
                    color = Color.White,
                    fontFamily = SettingsFont,
                    fontWeight = FontWeight.Bold,
                    fontSize = 17.sp,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    "اضغط على + لإضافة منبّه للمذاكرة",
                    color = RemMuted,
                    fontFamily = SettingsFont,
                    fontSize = 13.sp,
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(alarms, key = StudyAlarmItem::id) { alarm ->
                    val isSelected = alarm.id in selectedIds
                    val daysText = StudyReminder.formatDaysSummary(alarm.daysOfWeek, weekStartDay)
                    val customSoundName = remember(alarm.soundKey, alarm.ringtoneUri) {
                        alarm.soundKey?.let { key ->
                            StudySounds.titleOf(
                                context,
                                key,
                                alarm.ringtoneUri?.let { Uri.parse(it) },
                            )
                        }
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .background(if (isSelected) RemCardAlt else RemCard)
                            .border(
                                width = 1.dp,
                                color = if (isSelected) RemCyan else RemLine.copy(alpha = 0.6f),
                                shape = RoundedCornerShape(18.dp),
                            )
                            .combinedClickable(
                                onClick = { onClickAlarm(alarm) },
                                onLongClick = { onLongPressAlarm(alarm) },
                            )
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (selectMode) {
                            Checkbox(
                                checked = isSelected,
                                onCheckedChange = { onClickAlarm(alarm) },
                                colors = CheckboxDefaults.colors(
                                    checkedColor = RemCyan,
                                    uncheckedColor = RemMuted,
                                    checkmarkColor = RemCyanInk,
                                ),
                            )
                            Spacer(Modifier.width(6.dp))
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.Bottom,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = StudyReminder.formatTimeDigits(alarm.hour, alarm.minute),
                                    color = if (alarm.enabled) Color.White else RemMuted,
                                    fontFamily = SettingsFont,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 30.sp,
                                )
                                Text(
                                    text = StudyReminder.formatPeriod(alarm.hour),
                                    color = if (alarm.enabled) RemCyan else RemMuted,
                                    fontFamily = SettingsFont,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.sp,
                                    modifier = Modifier.padding(bottom = 5.dp),
                                )
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                if (alarm.label.isNotBlank()) {
                                    Text(
                                        text = alarm.label,
                                        color = if (alarm.enabled) RemCyan else RemMuted,
                                        fontFamily = SettingsFont,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 13.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Text(
                                    text = daysText,
                                    color = if (alarm.enabled) Color(0xFFD2E0F0) else RemMuted,
                                    fontFamily = SettingsFont,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (!customSoundName.isNullOrBlank()) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Icon(
                                        Icons.Filled.MusicNote,
                                        contentDescription = null,
                                        tint = RemMuted,
                                        modifier = Modifier.size(13.dp),
                                    )
                                    Text(
                                        text = customSoundName,
                                        color = RemMuted,
                                        fontFamily = SettingsFont,
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                        if (!selectMode) {
                            Switch(
                                checked = alarm.enabled,
                                onCheckedChange = { onToggleAlarm(alarm, it) },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = RemCyanInk,
                                    checkedTrackColor = RemCyan,
                                    uncheckedThumbColor = RemMuted,
                                    uncheckedTrackColor = RemCardAlt,
                                ),
                            )
                        }
                    }
                }
            }
        }

        if (!selectMode) {
            FloatingActionButton(
                onClick = onAddClick,
                shape = CircleShape,
                containerColor = RemCyan,
                contentColor = RemCyanInk,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 22.dp)
                    .size(60.dp),
            ) {
                Icon(Icons.Filled.Add, contentDescription = "إضافة منبّه", modifier = Modifier.size(30.dp))
            }
        }
    }
}

@Composable
private fun StopwatchTabBody(
    displayMs: Long,
    running: Boolean,
    todayTotalMs: Long,
    showCentiseconds: Boolean,
    laps: List<StopwatchLap>,
    onToggleRun: () -> Unit,
    onLap: () -> Unit,
    onReset: () -> Unit,
) {
    val sweepFraction = ((displayMs % 60_000L).toFloat() / 60_000f).coerceIn(0f, 1f)
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(6.dp))
        // Compact daily total chip
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(999.dp))
                .background(RemCard)
                .border(1.dp, RemLine, RoundedCornerShape(999.dp))
                .padding(horizontal = 14.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = "مذاكرة اليوم:",
                color = RemMuted,
                fontFamily = SettingsFont,
                fontSize = 12.sp,
            )
            Text(
                text = formatHoursMinutesSeconds(todayTotalMs),
                color = RemCyan,
                fontFamily = SettingsFont,
                fontWeight = FontWeight.Bold,
                fontSize = 13.sp,
            )
        }

        Spacer(Modifier.height(if (laps.isEmpty()) 44.dp else 20.dp))

        // Circular stopwatch ring (inspired by reference screenshot, in Navy & Cyan)
        val ringSize = if (laps.isEmpty()) 250.dp else 196.dp
        Box(
            modifier = Modifier.size(ringSize),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val strokePx = 9.dp.toPx()
                val pad = strokePx / 2f
                val arcSize = Size(size.width - strokePx, size.height - strokePx)
                drawArc(
                    color = RemCardAlt,
                    startAngle = 0f,
                    sweepAngle = 360f,
                    useCenter = false,
                    topLeft = Offset(pad, pad),
                    size = arcSize,
                    style = Stroke(width = strokePx),
                )
                if (displayMs > 0L) {
                    drawArc(
                        color = RemCyan,
                        startAngle = -90f,
                        sweepAngle = (sweepFraction * 360f).coerceAtLeast(3f),
                        useCenter = false,
                        topLeft = Offset(pad, pad),
                        size = arcSize,
                        style = Stroke(width = strokePx, cap = StrokeCap.Round),
                    )
                }
            }
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Text(
                    text = formatStopwatchTime(displayMs, showCentiseconds),
                    color = Color.White,
                    fontFamily = SettingsFont,
                    fontWeight = FontWeight.Bold,
                    fontSize = if (laps.isEmpty()) 36.sp else 28.sp,
                    textAlign = TextAlign.Center,
                    style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum"),
                )
            }
        }

        Spacer(Modifier.height(16.dp))

        if (laps.isNotEmpty()) {
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(RemCard.copy(alpha = 0.7f)),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(laps, key = StopwatchLap::number) { lap ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "جولة ${lap.number}",
                            color = RemCyan,
                            fontFamily = SettingsFont,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                            modifier = Modifier.weight(1f),
                        )
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            Text(
                                text = "+" + formatStopwatchTime(lap.splitMs, showCentiseconds),
                                color = RemMuted,
                                fontFamily = SettingsFont,
                                fontSize = 12.sp,
                                style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum"),
                            )
                            Spacer(Modifier.width(14.dp))
                            Text(
                                text = formatStopwatchTime(lap.totalMs, showCentiseconds),
                                color = Color.White,
                                fontFamily = SettingsFont,
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp,
                                style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum"),
                            )
                        }
                    }
                    HorizontalDivider(color = RemLine.copy(alpha = 0.4f))
                }
            }
        } else {
            Spacer(Modifier.weight(1f))
        }

        // Control buttons row
        Row(
            modifier = Modifier.padding(vertical = 22.dp),
            horizontalArrangement = Arrangement.spacedBy(22.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (displayMs > 0L) {
                IconButton(
                    onClick = onReset,
                    modifier = Modifier
                        .size(50.dp)
                        .clip(CircleShape)
                        .background(RemCardAlt),
                ) {
                    Icon(Icons.Filled.Refresh, contentDescription = "حفظ وتصفير", tint = Color.White)
                }
            }

            FloatingActionButton(
                onClick = onToggleRun,
                shape = CircleShape,
                containerColor = RemCyan,
                contentColor = RemCyanInk,
                modifier = Modifier.size(64.dp),
            ) {
                Icon(
                    imageVector = if (running) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    contentDescription = if (running) "إيقاف مؤقت" else "بدء",
                    modifier = Modifier.size(32.dp),
                )
            }

            if (displayMs > 0L) {
                IconButton(
                    onClick = onLap,
                    enabled = running,
                    modifier = Modifier
                        .size(50.dp)
                        .clip(CircleShape)
                        .background(if (running) RemCardAlt else RemCard),
                ) {
                    Icon(
                        Icons.Filled.Flag,
                        contentDescription = "تسجيل جولة",
                        tint = if (running) RemCyan else RemMuted.copy(alpha = 0.4f),
                    )
                }
            }
        }
    }
}

@Composable
private fun AlarmEditorDialog(
    initial: StudyAlarmItem,
    isNew: Boolean,
    weekStartDay: Int,
    onPickSound: (StudyAlarmItem) -> Unit,
    onSave: (StudyAlarmItem) -> Unit,
    onDelete: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    var hour by remember(initial.id) { mutableIntStateOf(initial.hour) }
    var minute by remember(initial.id) { mutableIntStateOf(initial.minute) }
    var label by remember(initial.id) { mutableStateOf(initial.label) }
    var days by remember(initial.id) { mutableStateOf(initial.daysOfWeek) }
    var vibrate by remember(initial.id) { mutableStateOf(initial.vibrate) }
    val soundKey = initial.soundKey
    val ringtoneUri = initial.ringtoneUri

    val orderedDays = remember(weekStartDay) { StudyReminder.orderedDaysOfWeek(weekStartDay) }
    val soundDisplay = remember(soundKey, ringtoneUri) {
        if (soundKey == null) {
            "الافتراضي (${StudySounds.titleOf(context, StudySounds.selectedKey(context))})"
        } else {
            StudySounds.titleOf(context, soundKey, ringtoneUri?.let { Uri.parse(it) })
        }
    }

    fun currentDraft() = initial.copy(
        hour = hour,
        minute = minute,
        label = label,
        daysOfWeek = days,
        soundKey = soundKey,
        ringtoneUri = ringtoneUri,
        vibrate = vibrate,
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = RemCard,
        title = {
            Text(
                text = if (isNew) "منبّه جديد" else "تعديل المنبّه",
                color = Color.White,
                fontFamily = SettingsFont,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 18.sp,
            )
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                // Big clickable time tile launching native TimePickerDialog
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(RemCardAlt)
                        .border(1.dp, RemCyan.copy(alpha = 0.5f), RoundedCornerShape(16.dp))
                        .clickable {
                            TimePickerDialog(
                                context,
                                { _, h, m ->
                                    hour = h
                                    minute = m
                                },
                                hour,
                                minute,
                                false,
                            ).show()
                        }
                        .padding(vertical = 14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Row(
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = StudyReminder.formatTimeDigits(hour, minute),
                            color = Color.White,
                            fontFamily = SettingsFont,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 38.sp,
                        )
                        Text(
                            text = StudyReminder.formatPeriod(hour),
                            color = RemCyan,
                            fontFamily = SettingsFont,
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp,
                            modifier = Modifier.padding(bottom = 7.dp),
                        )
                    }
                    Text(
                        text = "اضغط لتغيير الوقت",
                        color = RemCyan,
                        fontFamily = SettingsFont,
                        fontSize = 11.sp,
                    )
                }

                // Weekday selection
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "أيام التكرار",
                            color = Color.White,
                            fontFamily = SettingsFont,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            StudyReminder.formatDaysSummary(days, weekStartDay),
                            color = RemCyan,
                            fontFamily = SettingsFont,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        orderedDays.forEach { day ->
                            val active = day in days
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(if (active) RemCyan else RemCardAlt)
                                    .border(1.dp, if (active) RemCyan else RemLine, CircleShape)
                                    .clickable {
                                        days = if (active) days - day else days + day
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = StudyReminder.dayShortLabel(day),
                                    color = if (active) RemCyanInk else Color.White,
                                    fontFamily = SettingsFont,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.sp,
                                )
                            }
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        QuickPresetChip("كل يوم", selected = days.size == 7) {
                            days = StudyReminder.ALL_DAYS
                        }
                        QuickPresetChip("أيام الدراسة", selected = days == StudyReminder.STUDY_DAYS) {
                            days = StudyReminder.STUDY_DAYS
                        }
                        QuickPresetChip("مرة واحدة", selected = days.isEmpty()) {
                            days = emptySet()
                        }
                    }
                }

                // Optional label
                OutlinedTextField(
                    value = label,
                    onValueChange = { if (it.length <= 40) label = it },
                    label = { Text("التسمية (اختياري)", fontFamily = SettingsFont, fontSize = 12.sp) },
                    placeholder = { Text("مثل: مذاكرة قرآن، صلاة...", fontFamily = SettingsFont, fontSize = 12.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = RemCyan,
                        unfocusedBorderColor = RemLine,
                        focusedLabelColor = RemCyan,
                        unfocusedLabelColor = RemMuted,
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        cursorColor = RemCyan,
                    ),
                )

                // Per-alarm sound row
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(RemCardAlt)
                        .clickable { onPickSound(currentDraft()) }
                        .padding(horizontal = 12.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Filled.MusicNote, contentDescription = null, tint = RemCyan, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Column(Modifier.weight(1f)) {
                        Text("صوت المنبّه", color = Color.White, fontFamily = SettingsFont, fontSize = 13.sp)
                        Text(
                            soundDisplay,
                            color = RemMuted,
                            fontFamily = SettingsFont,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Icon(Icons.Filled.ChevronLeft, contentDescription = null, tint = RemMuted)
                }

                // Vibrate toggle
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "الاهتزاز",
                        color = Color.White,
                        fontFamily = SettingsFont,
                        fontSize = 14.sp,
                        modifier = Modifier.weight(1f),
                    )
                    Switch(
                        checked = vibrate,
                        onCheckedChange = { vibrate = it },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = RemCyanInk,
                            checkedTrackColor = RemCyan,
                            uncheckedThumbColor = RemMuted,
                            uncheckedTrackColor = RemCardAlt,
                        ),
                    )
                }

                if (onDelete != null) {
                    OutlinedButton(
                        onClick = onDelete,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = RemDanger),
                        border = androidx.compose.foundation.BorderStroke(1.dp, RemDanger.copy(alpha = 0.5f)),
                    ) {
                        Icon(Icons.Filled.DeleteOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("حذف المنبّه", fontFamily = SettingsFont, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(currentDraft()) }) {
                Text("حفظ", color = RemCyan, fontFamily = SettingsFont, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("إلغاء", color = RemMuted, fontFamily = SettingsFont)
            }
        },
    )
}

@Composable
private fun QuickPresetChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Text(
        text = label,
        color = if (selected) RemCyanInk else RemMuted,
        fontFamily = SettingsFont,
        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
        fontSize = 11.sp,
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(if (selected) RemCyan else RemCardAlt)
            .border(1.dp, if (selected) RemCyan else RemLine, RoundedCornerShape(999.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp),
    )
}

@Composable
private fun StudyReminderSettingsScreen(
    reminderVersion: Int,
    permissionTick: Int,
    downloadableSoundCount: Int,
    onOpenSoundPicker: () -> Unit,
    onRequestNotificationPermission: () -> Unit,
    onPermissionCheckBump: () -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val audioManager = remember { context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager }
    val maxVol = remember { (audioManager?.getStreamMaxVolume(AudioManager.STREAM_ALARM) ?: 7).coerceAtLeast(1) }
    var currentVol by remember(permissionTick) {
        mutableFloatStateOf((audioManager?.getStreamVolume(AudioManager.STREAM_ALARM) ?: maxVol).toFloat())
    }

    val defaultSoundTitle = remember(reminderVersion) {
        StudySounds.titleOf(context, StudySounds.selectedKey(context))
    }
    val silentAfter = remember(reminderVersion) { StudyReminder.silentAfterMinutes(context) }
    val crescendo = remember(reminderVersion) { StudyReminder.crescendoSeconds(context) }
    val snoozeMin = remember(reminderVersion) { StudyReminder.snoozeMinutes(context) }
    val defaultVibrate = remember(reminderVersion) { StudyReminder.defaultVibrate(context) }
    val volumeAction = remember(reminderVersion) { StudyReminder.volumeButtonAction(context) }
    val weekStart = remember(reminderVersion) { StudyReminder.weekStartDay(context) }
    val showCentis = remember(reminderVersion) { StudyReminder.stopwatchShowCentiseconds(context) }
    val keepAwake = remember(reminderVersion) { StudyReminder.stopwatchKeepScreenOn(context) }

    val hasNotifications = remember(permissionTick) {
        Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    }
    val canExact = remember(permissionTick) { StudyReminder.canScheduleExactAlarms(context) }
    val batteryUnrestricted = remember(permissionTick) { StudyReminder.isIgnoringBatteryOptimizations(context) }
    val canFullScreen = remember(permissionTick) { StudyReminder.canUseFullScreenIntent(context) }
    val alarmMuted = currentVol.toInt() == 0

    var showSilentDialog by remember { mutableStateOf(false) }
    var showCrescendoDialog by remember { mutableStateOf(false) }
    var showSnoozeDialog by remember { mutableStateOf(false) }
    var showVolumeActionDialog by remember { mutableStateOf(false) }
    var showWeekStartDialog by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(RemBg)
            .safeDrawingPadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(RemSurface)
                .padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع", tint = RemCyan)
            }
            Text(
                text = "الإعدادات",
                color = Color.White,
                fontFamily = SettingsFont,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 20.sp,
            )
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            RemSettingsSection("الأصوات") {
                RemSettingsValueRow(
                    title = "صوت المنبّه",
                    value = buildString {
                        append(defaultSoundTitle)
                        if (downloadableSoundCount > 0) append(" · $downloadableSoundCount قابل للتنزيل")
                    },
                    onClick = onOpenSoundPicker,
                )
            }

            RemSettingsSection("التنبيهات") {
                RemSettingsValueRow(
                    title = "صامت بعد",
                    value = StudyReminder.formatSilentAfter(silentAfter),
                    onClick = { showSilentDialog = true },
                )
                HorizontalDivider(color = RemLine.copy(alpha = 0.5f))
                Column(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "مستوى صوت المنبّه",
                            color = Color.White,
                            fontFamily = SettingsFont,
                            fontSize = 14.sp,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            "${((currentVol / maxVol) * 100f).toInt()}%",
                            color = if (alarmMuted) RemWarn else RemCyan,
                            fontFamily = SettingsFont,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp,
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = if (alarmMuted) Icons.Filled.VolumeOff else Icons.Filled.VolumeUp,
                            contentDescription = null,
                            tint = if (alarmMuted) RemWarn else RemCyan,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Slider(
                            value = currentVol,
                            onValueChange = { value ->
                                currentVol = value
                                runCatching {
                                    audioManager?.setStreamVolume(
                                        AudioManager.STREAM_ALARM,
                                        value.toInt().coerceIn(0, maxVol),
                                        0,
                                    )
                                }
                            },
                            valueRange = 0f..maxVol.toFloat(),
                            steps = (maxVol - 1).coerceAtLeast(0),
                            modifier = Modifier.weight(1f),
                            colors = SliderDefaults.colors(
                                thumbColor = RemCyan,
                                activeTrackColor = RemCyan,
                                inactiveTrackColor = RemCardAlt,
                            ),
                        )
                    }
                }
                HorizontalDivider(color = RemLine.copy(alpha = 0.5f))
                RemSettingsValueRow(
                    title = "رفع مستوى الصوت تدريجيًا",
                    value = StudyReminder.formatCrescendo(crescendo),
                    onClick = { showCrescendoDialog = true },
                )
                HorizontalDivider(color = RemLine.copy(alpha = 0.5f))
                RemSettingsValueRow(
                    title = "مدة الغفوة",
                    value = StudyReminder.formatSnooze(snoozeMin),
                    onClick = { showSnoozeDialog = true },
                )
                HorizontalDivider(color = RemLine.copy(alpha = 0.5f))
                RemSettingsSwitchRow(
                    title = "اهتزاز المنبّه",
                    checked = defaultVibrate,
                    onCheckedChange = { StudyReminder.setDefaultVibrate(context, it) },
                )
                HorizontalDivider(color = RemLine.copy(alpha = 0.5f))
                RemSettingsValueRow(
                    title = "أزرار مستوى الصوت",
                    value = volumeAction.labelAr,
                    onClick = { showVolumeActionDialog = true },
                )
                HorizontalDivider(color = RemLine.copy(alpha = 0.5f))
                RemSettingsValueRow(
                    title = "بداية الأسبوع يوم",
                    value = StudyReminder.dayFullName(weekStart),
                    onClick = { showWeekStartDialog = true },
                )
            }

            RemSettingsSection("ساعة المذاكرة") {
                RemSettingsSwitchRow(
                    title = "عرض أجزاء الثانية",
                    checked = showCentis,
                    onCheckedChange = { StudyReminder.setStopwatchShowCentiseconds(context, it) },
                )
                HorizontalDivider(color = RemLine.copy(alpha = 0.5f))
                RemSettingsSwitchRow(
                    title = "إبقاء الشاشة مضاءة",
                    checked = keepAwake,
                    onCheckedChange = { StudyReminder.setStopwatchKeepScreenOn(context, it) },
                )
            }

            RemSettingsSection("الاختبار والأذونات") {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "تجربة المنبّه",
                            color = Color.White,
                            fontFamily = SettingsFont,
                            fontSize = 14.sp,
                        )
                        Text(
                            "يرن بعد 10 ثوانٍ حتى عند قفل الشاشة",
                            color = RemMuted,
                            fontFamily = SettingsFont,
                            fontSize = 11.sp,
                        )
                    }
                    TextButton(
                        onClick = {
                            if (!hasNotifications) onRequestNotificationPermission()
                            StudyReminder.scheduleTestAlarm(context, delaySeconds = 10)
                            Toast.makeText(
                                context,
                                "سيرن المنبّه التجريبي بعد 10 ثوانٍ",
                                Toast.LENGTH_LONG,
                            ).show()
                        },
                    ) {
                        Text("جرّب", color = RemCyan, fontFamily = SettingsFont, fontWeight = FontWeight.Bold)
                    }
                }
                val allReady = hasNotifications && canExact && batteryUnrestricted && canFullScreen && !alarmMuted
                if (allReady) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(RemOk.copy(alpha = 0.12f))
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = RemOk, modifier = Modifier.size(18.dp))
                        Text(
                            "جاهز — سيعمل المنبّه في وضع السكون وبعد الخروج من التطبيق.",
                            color = RemOk,
                            fontFamily = SettingsFont,
                            fontSize = 12.sp,
                        )
                    }
                } else {
                    if (!batteryUnrestricted) {
                        RemPermissionRow("العمل في الخلفية (البطارية)", "تفعيل") {
                            openUnrestrictedDownload(context)
                            onPermissionCheckBump()
                        }
                    }
                    if (!canExact) {
                        RemPermissionRow("إذن المنبّهات الدقيقة", "تفعيل") {
                            StudyReminder.openExactAlarmSettings(context)
                            onPermissionCheckBump()
                        }
                    }
                    if (!hasNotifications && Build.VERSION.SDK_INT >= 33) {
                        RemPermissionRow("إذن الإشعارات", "سماح") {
                            onRequestNotificationPermission()
                        }
                    }
                    if (!canFullScreen) {
                        RemPermissionRow("الظهور فوق شاشة القفل", "تفعيل") {
                            StudyReminder.openFullScreenIntentSettings(context)
                            onPermissionCheckBump()
                        }
                    }
                    if (alarmMuted) {
                        Text(
                            "تنبيه: مستوى صوت المنبّه صفر — ارفعه أعلاه لسماع الرنين.",
                            color = RemWarn,
                            fontFamily = SettingsFont,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                }
            }
        }
    }

    if (showSilentDialog) {
        SingleChoiceDialog(
            title = "صامت بعد",
            options = StudyReminder.SILENT_AFTER_CHOICES.map { it to StudyReminder.formatSilentAfter(it) },
            selected = silentAfter,
            onSelect = {
                StudyReminder.setSilentAfterMinutes(context, it)
                showSilentDialog = false
            },
            onDismiss = { showSilentDialog = false },
        )
    }
    if (showCrescendoDialog) {
        SingleChoiceDialog(
            title = "رفع مستوى الصوت تدريجيًا",
            options = StudyReminder.CRESCENDO_CHOICES.map { it to StudyReminder.formatCrescendo(it) },
            selected = crescendo,
            onSelect = {
                StudyReminder.setCrescendoSeconds(context, it)
                showCrescendoDialog = false
            },
            onDismiss = { showCrescendoDialog = false },
        )
    }
    if (showSnoozeDialog) {
        SingleChoiceDialog(
            title = "مدة الغفوة",
            options = StudyReminder.SNOOZE_CHOICES.map { it to StudyReminder.formatSnooze(it) },
            selected = snoozeMin,
            onSelect = {
                StudyReminder.setSnoozeMinutes(context, it)
                showSnoozeDialog = false
            },
            onDismiss = { showSnoozeDialog = false },
        )
    }
    if (showVolumeActionDialog) {
        SingleChoiceDialog(
            title = "أزرار مستوى الصوت",
            options = VolumeButtonAction.entries.map { it to it.labelAr },
            selected = volumeAction,
            onSelect = {
                StudyReminder.setVolumeButtonAction(context, it)
                showVolumeActionDialog = false
            },
            onDismiss = { showVolumeActionDialog = false },
        )
    }
    if (showWeekStartDialog) {
        SingleChoiceDialog(
            title = "بداية الأسبوع يوم",
            options = StudyReminder.WEEK_START_CHOICES.map { it to StudyReminder.dayFullName(it) },
            selected = weekStart,
            onSelect = {
                StudyReminder.setWeekStartDay(context, it)
                showWeekStartDialog = false
            },
            onDismiss = { showWeekStartDialog = false },
        )
    }
}

/**
 * Full-screen alarm sound picker:
 * - Built-in sounds (phone default + bundled motivational MP3 clips).
 * - Already-downloaded store sounds (`audio/alarms/...`).
 * - Phone ringtone picker.
 * - Live store-downloadable alarm sounds with Download / Pause / Resume / Update buttons.
 */
@Composable
private fun StudySoundPickerScreen(
    allowInheritDefault: Boolean,
    selectedKey: String?,
    selectedRingtoneUri: String?,
    catalog: List<StoreEntry>,
    installedVersion: Int,
    refreshing: Boolean,
    onRefreshCatalog: () -> Unit,
    onSelect: (soundKey: String?, ringtoneUri: String?) -> Unit,
    onRequestNotificationPermission: () -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val previewingKey = StudySounds.previewingKey
    val downloadedSounds = remember(installedVersion, catalog) {
        StudySounds.downloadedStoreSounds(context)
    }
    val downloadableSounds = remember(catalog, installedVersion) {
        StudySounds.downloadableStoreSounds(context, catalog)
    }
    var trashSoundTarget by remember { mutableStateOf<StoreEntry?>(null) }

    val ringtoneLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode != Activity.RESULT_OK) return@rememberLauncherForActivityResult
        val data = result.data ?: return@rememberLauncherForActivityResult
        val picked: Uri? = if (Build.VERSION.SDK_INT >= 33) {
            data.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri::class.java)
        } else {
            @Suppress("DEPRECATION")
            data.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
        }
        if (picked != null) {
            onSelect(StudySounds.SYSTEM_KEY, picked.toString())
            StudySounds.playPreview(context, StudySounds.SYSTEM_KEY, picked)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(RemBg)
            .safeDrawingPadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(RemSurface)
                .padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع", tint = RemCyan)
            }
            Text(
                text = "أصوات المنبّه",
                color = Color.White,
                fontFamily = SettingsFont,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 20.sp,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = onRefreshCatalog, enabled = !refreshing) {
                Icon(
                    Icons.Filled.Refresh,
                    contentDescription = "تحديث أصوات المتجر",
                    tint = if (refreshing) RemMuted else RemCyan,
                )
            }
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            RemSettingsSection("الأصوات الجاهزة") {
                if (allowInheritDefault) {
                    val globalTitle = StudySounds.titleOf(context, StudySounds.selectedKey(context))
                    SoundChoiceRow(
                        title = "الافتراضي ($globalTitle)",
                        selected = selectedKey == null,
                        playing = previewingKey == StudySounds.selectedKey(context) && selectedKey == null,
                        onSelect = {
                            onSelect(null, null)
                            StudySounds.playPreview(context, StudySounds.selectedKey(context))
                        },
                        onTogglePreview = {
                            StudySounds.togglePreview(context, StudySounds.selectedKey(context))
                        },
                    )
                    HorizontalDivider(color = RemLine.copy(alpha = 0.45f))
                }

                StudySounds.builtInSounds.forEachIndexed { idx, option ->
                    if (idx > 0) HorizontalDivider(color = RemLine.copy(alpha = 0.45f))
                    SoundChoiceRow(
                        title = option.title,
                        selected = selectedKey == option.resName,
                        playing = previewingKey == option.resName,
                        onSelect = {
                            onSelect(option.resName, null)
                            StudySounds.playPreview(context, option.resName)
                        },
                        onTogglePreview = {
                            StudySounds.togglePreview(context, option.resName)
                        },
                    )
                }

                downloadedSounds.forEach { entry ->
                    val key = StudySounds.storeKey(entry.dest)
                    val title = entry.soundTitle.ifBlank { StoreContent.defaultAlarmSoundTitle(entry.dest) }
                    HorizontalDivider(color = RemLine.copy(alpha = 0.45f))
                    SoundChoiceRow(
                        title = title,
                        subtitle = formatCompactBytes(entry.size),
                        selected = selectedKey == key,
                        playing = previewingKey == key,
                        onSelect = {
                            onSelect(key, null)
                            StudySounds.playPreview(context, key)
                        },
                        onTogglePreview = {
                            StudySounds.togglePreview(context, key)
                        },
                        onDelete = { trashSoundTarget = entry },
                    )
                }

                HorizontalDivider(color = RemLine.copy(alpha = 0.45f))
                val systemSelected = selectedKey == StudySounds.SYSTEM_KEY
                val systemSubtitle = if (systemSelected) {
                    StudySounds.titleOf(context, StudySounds.SYSTEM_KEY, selectedRingtoneUri?.let { Uri.parse(it) })
                } else {
                    null
                }
                SoundChoiceRow(
                    title = "نغمة من هاتفك",
                    subtitle = systemSubtitle?.takeIf { it != "نغمة من هاتفك" },
                    selected = systemSelected,
                    playing = previewingKey == StudySounds.SYSTEM_KEY,
                    onSelect = {
                        StudySounds.stopPreview()
                        val existing = selectedRingtoneUri?.let { Uri.parse(it) } ?: StudySounds.ringtoneUri(context)
                        ringtoneLauncher.launch(
                            Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
                                putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALL)
                                putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, "اختر نغمة المنبّه")
                                putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
                                putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
                                putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, existing)
                            },
                        )
                    },
                    onTogglePreview = {
                        val existing = selectedRingtoneUri?.let { Uri.parse(it) } ?: StudySounds.ringtoneUri(context)
                        if (existing != null) {
                            StudySounds.togglePreview(context, StudySounds.SYSTEM_KEY, existing)
                        } else {
                            ringtoneLauncher.launch(
                                Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
                                    putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALL)
                                    putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, "اختر نغمة المنبّه")
                                    putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
                                    putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
                                },
                            )
                        }
                    },
                )
            }

            RemSettingsSection("أصوات إضافية من المتجر") {
                if (downloadableSounds.isEmpty()) {
                    Text(
                        text = if (refreshing) {
                            "جارٍ التحقق من أصوات المتجر…"
                        } else {
                            "لا توجد أصوات إضافية غير محمّلة حاليًا. أي صوت جديد يُرفع للمتجر سيظهر هنا تلقائيًا مع زر التحميل."
                        },
                        color = RemMuted,
                        fontFamily = SettingsFont,
                        fontSize = 12.sp,
                        lineHeight = 19.sp,
                        modifier = Modifier.padding(vertical = 8.dp),
                    )
                } else {
                    downloadableSounds.forEachIndexed { idx, entry ->
                        if (idx > 0) HorizontalDivider(color = RemLine.copy(alpha = 0.45f))
                        StoreAlarmSoundDownloadRow(
                            entry = entry,
                            onRequestNotificationPermission = onRequestNotificationPermission,
                        )
                    }
                }
            }
        }
    }

    val deleteTarget = trashSoundTarget
    if (deleteTarget != null) {
        val label = deleteTarget.soundTitle.ifBlank { StoreContent.defaultAlarmSoundTitle(deleteTarget.dest) }
        AlertDialog(
            onDismissRequest = { trashSoundTarget = null },
            containerColor = RemCard,
            title = {
                Text("نقل إلى سلة المهملات", color = Color.White, fontFamily = SettingsFont, fontWeight = FontWeight.Bold)
            },
            text = {
                Text("سيُنقل الصوت \"$label\" إلى سلة المهملات.", color = RemMuted, fontFamily = SettingsFont, fontSize = 13.sp)
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val key = StudySounds.storeKey(deleteTarget.dest)
                        if (StudySounds.previewingKey == key) StudySounds.stopPreview()
                        TrashBin.moveToTrash(context, deleteTarget)
                        if (selectedKey == key) {
                            onSelect(if (allowInheritDefault) null else "", null)
                        }
                        if (StudySounds.selectedKey(context) == key) {
                            StudySounds.setSelected(context, "")
                        }
                        trashSoundTarget = null
                    },
                ) {
                    Text("نقل للسلة", color = RemDanger, fontFamily = SettingsFont, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { trashSoundTarget = null }) {
                    Text("إلغاء", color = RemCyan, fontFamily = SettingsFont)
                }
            },
        )
    }
}

@Composable
private fun SoundChoiceRow(
    title: String,
    selected: Boolean,
    playing: Boolean,
    subtitle: String? = null,
    onSelect: () -> Unit,
    onTogglePreview: () -> Unit,
    onDelete: (() -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.RadioButton, onClick = onSelect)
            .padding(vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(
            selected = selected,
            onClick = onSelect,
            colors = RadioButtonDefaults.colors(
                selectedColor = RemCyan,
                unselectedColor = RemMuted,
            ),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = Color.White,
                fontFamily = SettingsFont,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                fontSize = 14.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    color = RemMuted,
                    fontFamily = SettingsFont,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (onDelete != null) {
            IconButton(onClick = onDelete) {
                Icon(
                    Icons.Filled.DeleteOutline,
                    contentDescription = "نقل للسلة",
                    tint = RemMuted,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
        IconButton(onClick = onTogglePreview) {
            Icon(
                imageVector = if (playing) Icons.Filled.Stop else Icons.Filled.PlayArrow,
                contentDescription = if (playing) "إيقاف" else "استماع",
                tint = RemCyan,
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

@Composable
private fun StoreAlarmSoundDownloadRow(
    entry: StoreEntry,
    onRequestNotificationPermission: () -> Unit,
) {
    val context = LocalContext.current
    val state = StoreDownloader.states[entry.dest]
    val hasUpdate = StoreContent.hasUpdate(context, entry)
    val running = state as? StoreDownloadState.Running
    val paused = state as? StoreDownloadState.Paused
    val failed = state as? StoreDownloadState.Failed
    val title = entry.soundTitle.ifBlank { StoreContent.defaultAlarmSoundTitle(entry.dest) }

    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(RemCyan.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Filled.NotificationsActive, contentDescription = null, tint = RemCyan, modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    color = Color.White,
                    fontFamily = SettingsFont,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = formatCompactBytes(entry.size),
                    color = RemMuted,
                    fontFamily = SettingsFont,
                    fontSize = 11.sp,
                )
            }
            Button(
                onClick = {
                    if (running != null) {
                        StoreDownloader.pause(entry.dest)
                    } else {
                        onRequestNotificationPermission()
                        StoreDownloader.enqueue(context, entry)
                    }
                },
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (running != null) RemCardAlt else RemCyan,
                    contentColor = if (running != null) Color.White else RemCyanInk,
                ),
            ) {
                if (running == null && paused == null && !hasUpdate && failed == null) {
                    Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                }
                Text(
                    text = when {
                        running != null -> "إيقاف"
                        paused != null -> "استئناف"
                        hasUpdate -> "تحديث"
                        failed != null -> "إعادة"
                        else -> "تحميل"
                    },
                    fontFamily = SettingsFont,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp,
                )
            }
        }
        if (running != null || paused != null) {
            val done = running?.done ?: paused?.done ?: 0L
            val total = (running?.total ?: paused?.total ?: entry.size).coerceAtLeast(1L)
            val progress = (done.toFloat() / total.toFloat()).coerceIn(0f, 1f)
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(999.dp)),
                color = RemCyan,
                trackColor = RemCardAlt,
            )
        }
        if (failed != null) {
            Text(
                text = failed.message,
                color = RemDanger,
                fontFamily = SettingsFont,
                fontSize = 11.sp,
            )
        }
    }
}

@Composable
private fun RemSettingsSection(
    title: String,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = title,
            color = RemCyan,
            fontFamily = SettingsFont,
            fontWeight = FontWeight.Bold,
            fontSize = 13.sp,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(RemCard)
                .padding(horizontal = 14.dp, vertical = 6.dp),
            content = content,
        )
    }
}

@Composable
private fun RemSettingsValueRow(
    title: String,
    value: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = Color.White, fontFamily = SettingsFont, fontSize = 14.sp)
            Text(
                value,
                color = RemMuted,
                fontFamily = SettingsFont,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Icon(Icons.Filled.ChevronLeft, contentDescription = null, tint = RemMuted)
    }
}

@Composable
private fun RemSettingsSwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            color = Color.White,
            fontFamily = SettingsFont,
            fontSize = 14.sp,
            modifier = Modifier.weight(1f),
        )
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = RemCyanInk,
                checkedTrackColor = RemCyan,
                uncheckedThumbColor = RemMuted,
                uncheckedTrackColor = RemCardAlt,
            ),
        )
    }
}

@Composable
private fun RemPermissionRow(
    title: String,
    actionLabel: String,
    onAction: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(RemCardAlt)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            color = Color.White,
            fontFamily = SettingsFont,
            fontSize = 12.sp,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = onAction) {
            Text(actionLabel, color = RemCyan, fontFamily = SettingsFont, fontWeight = FontWeight.Bold, fontSize = 12.sp)
        }
    }
}

@Composable
private fun <T> SingleChoiceDialog(
    title: String,
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = RemCard,
        title = {
            Text(title, color = Color.White, fontFamily = SettingsFont, fontWeight = FontWeight.Bold, fontSize = 17.sp)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                options.forEach { (value, label) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(role = Role.RadioButton) { onSelect(value) }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = value == selected,
                            onClick = { onSelect(value) },
                            colors = RadioButtonDefaults.colors(
                                selectedColor = RemCyan,
                                unselectedColor = RemMuted,
                            ),
                        )
                        Text(label, color = Color.White, fontFamily = SettingsFont, fontSize = 14.sp)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("إغلاق", color = RemCyan, fontFamily = SettingsFont)
            }
        },
    )
}

internal fun formatCompactBytes(bytes: Long): String {
    val safe = bytes.coerceAtLeast(0L)
    return when {
        safe < 1024L -> "$safe بايت"
        safe < 1_048_576L -> String.format(Locale.US, "%.0f ك.ب", safe / 1024.0)
        safe < 1_073_741_824L -> String.format(Locale.US, "%.1f ميجا", safe / 1_048_576.0)
        else -> String.format(Locale.US, "%.2f جيجا", safe / 1_073_741_824.0)
    }
}

private fun formatStopwatchTime(ms: Long, showCentiseconds: Boolean): String {
    val safe = ms.coerceAtLeast(0L)
    val totalSeconds = safe / 1_000L
    val hours = totalSeconds / 3_600L
    val minutes = (totalSeconds % 3_600L) / 60L
    val seconds = totalSeconds % 60L
    val centis = (safe % 1_000L) / 10L
    return when {
        hours > 0L && showCentiseconds ->
            String.format(Locale.US, "%d:%02d:%02d.%02d", hours, minutes, seconds, centis)
        hours > 0L ->
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        showCentiseconds ->
            String.format(Locale.US, "%02d:%02d,%02d", minutes, seconds, centis)
        else ->
            String.format(Locale.US, "%02d:%02d", minutes, seconds)
    }
}

private fun formatHoursMinutesSeconds(ms: Long): String {
    val totalSeconds = ms.coerceAtLeast(0L) / 1_000L
    val hours = totalSeconds / 3_600L
    val minutes = (totalSeconds % 3_600L) / 60L
    val seconds = totalSeconds % 60L
    return String.format(Locale.US, "%02d:%02d:%02d", hours, minutes, seconds)
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
