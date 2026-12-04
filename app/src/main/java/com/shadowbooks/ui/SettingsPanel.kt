package com.shadowbooks.ui

import android.Manifest
import android.app.Activity
import android.app.TimePickerDialog
import android.content.pm.PackageManager
import android.content.Intent
import android.media.RingtoneManager
import android.os.Build
import android.net.Uri
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.ui.semantics.Role
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shadowbooks.R
import com.shadowbooks.reminder.StudyReminder
import com.shadowbooks.reminder.StudySound
import com.shadowbooks.reminder.StudySounds
import com.shadowbooks.store.DeviceTrashItem
import com.shadowbooks.store.TrashBin
import com.shadowbooks.store.TrashItem
import com.shadowbooks.store.TrashReason
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val SettingsCard = Color(0xFF13233A)
private val SettingsCyan = Color(0xFF65D4FA)
private val SettingsMuted = Color(0xFF9DADC0)
private val SettingsDanger = Color(0xFFFF9D9D)
private val SettingsFont = FontFamily(
    Font(R.font.tajawal_regular),
    Font(R.font.tajawal_extrabold, FontWeight.ExtraBold),
)

/**
 * The settings gear: it turns for three seconds, rests for a beat, then
 * turns again — a small living sign that settings live here, on every screen.
 */
@Composable
fun SpinningGearButton(modifier: Modifier = Modifier, onClick: () -> Unit) {
    val transition = rememberInfiniteTransition(label = "settings-gear")
    val angle by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = keyframes {
                durationMillis = 4000
                0f at 0 with LinearEasing
                360f at 3000 with LinearEasing
                360f at 4000
            },
        ),
        label = "settings-gear-angle",
    )
    IconButton(onClick = onClick, modifier = modifier) {
        Icon(
            Icons.Filled.Settings,
            contentDescription = "الإعدادات",
            tint = SettingsCyan,
                modifier = Modifier.size(22.dp).rotate(angle),
        )
    }
}

/** The settings popup. Its first citizen is the trash bin (سلة المحذوفات). */
@Composable
fun SettingsSheet(onDismiss: () -> Unit) {
    val context = LocalContext.current
    var showTrash by rememberSaveable { mutableStateOf(false) }
    var showSupport by remember { mutableStateOf(false) }
    var showDownloaded by remember { mutableStateOf(false) }
    var showTransfer by remember { mutableStateOf(false) }
    var reminderOn by remember { mutableStateOf(StudyReminder.isEnabled(context)) }
    var reminderHour by remember { mutableStateOf(StudyReminder.hour(context)) }
    var reminderMinute by remember { mutableStateOf(StudyReminder.minute(context)) }
    var studySoundKey by remember { mutableStateOf(StudySounds.selectedKey(context)) }
    var showSoundPicker by remember { mutableStateOf(false) }
    val ringtoneLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode != android.app.Activity.RESULT_OK) return@rememberLauncherForActivityResult
        val picked = result.data?.let { data ->
            if (Build.VERSION.SDK_INT >= 33) {
                data.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri::class.java)
            } else {
                @Suppress("DEPRECATION")
                data.getParcelableExtra<Uri>(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
            }
        }
        if (picked != null) {
            try {
                context.contentResolver.takePersistableUriPermission(
                    picked,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            } catch (_: Exception) {
                // System ringtone URIs do not require or support persistable grants.
            }
            StudySounds.setRingtoneUri(context, picked)
            studySoundKey = StudySounds.SYSTEM_KEY
            StudySounds.setSelected(context, StudySounds.SYSTEM_KEY)
            StudySounds.playPreview(context, StudySounds.SYSTEM_KEY)
        }
    }
    val trashVersion = TrashBin.version
    val trashCount = remember(trashVersion) { TrashBin.count(context) }
    val trashBytes = remember(trashVersion) { TrashBin.totalBytes(context) }

    var alarmStatusTick by remember { mutableIntStateOf(0) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) alarmStatusTick++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val hasNotificationPermission = remember(alarmStatusTick) {
        Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    }
    val canExactAlarm = remember(alarmStatusTick) { StudyReminder.canScheduleExactAlarms(context) }
    val batteryUnrestricted = remember(alarmStatusTick) { StudyReminder.isIgnoringBatteryOptimizations(context) }
    val canFullScreen = remember(alarmStatusTick) { StudyReminder.canUseFullScreenIntent(context) }
    val alarmMuted = remember(alarmStatusTick) { StudyReminder.isAlarmVolumeMuted(context) }

    val notificationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { alarmStatusTick++ }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(
            Modifier.fillMaxSize()
                .background(Color(0xFF071326))
                .safeDrawingPadding(),
        ) {
            Row(
                Modifier.fillMaxWidth()
                    .background(SettingsCard)
                    .padding(horizontal = 18.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.Settings, contentDescription = null, tint = SettingsCyan, modifier = Modifier.size(24.dp))
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text("الإعدادات", color = Color.White, fontFamily = SettingsFont, fontWeight = FontWeight.ExtraBold, fontSize = 21.sp)
                    Text("خصّص ShadowBooks بالطريقة التي تناسبك", color = SettingsMuted, fontFamily = SettingsFont, fontSize = 12.sp)
                }
                TextButton(onClick = onDismiss) {
                    Text("إغلاق", color = SettingsCyan, fontFamily = SettingsFont, fontWeight = FontWeight.Bold)
                }
            }

            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                SettingsGroup("الملفات وسلة المحذوفات") {
                    SettingsRow(
                        title = "سلة المحذوفات",
                        detail = when {
                            trashCount == 0 -> "فارغة"
                            else -> "$trashCount ملف · ${formatSettingsSize(trashBytes)}"
                        },
                    ) { showTrash = true }
                    SettingsRow(
                        title = "الملفات المحمّلة",
                        detail = "افتح أو انقل ملفاتك المنزّلة إلى السلة",
                    ) { showDownloaded = true }
                    SettingsRow(
                        title = "إرسال واستيراد الملفات",
                        detail = "أرسل ملفاتك لصديق أو استورد ملفاته",
                    ) { showTransfer = true }
                }

                SettingsGroup("التذكير اليومي") {
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("تذكير المذاكرة اليومي", color = Color.White, fontFamily = SettingsFont, fontSize = 14.sp)
                            Text(
                                if (reminderOn) "الساعة " + StudyReminder.formatTime(reminderHour, reminderMinute) else "متوقف",
                                color = SettingsMuted, fontFamily = SettingsFont, fontSize = 11.sp,
                            )
                        }
                        if (reminderOn) {
                            TextButton(onClick = {
                                TimePickerDialog(
                                    context,
                                    { _, h, m ->
                                        reminderHour = h
                                        reminderMinute = m
                                        StudyReminder.setTime(context, h, m)
                                    },
                                    reminderHour,
                                    reminderMinute,
                                    false,
                                ).show()
                            }) {
                                Text("الوقت", color = SettingsCyan, fontFamily = SettingsFont, fontSize = 13.sp)
                            }
                        }
                        Switch(
                            checked = reminderOn,
                            onCheckedChange = { enabled ->
                                reminderOn = enabled
                                StudyReminder.setEnabled(context, enabled)
                                alarmStatusTick++
                                if (enabled && Build.VERSION.SDK_INT >= 33 &&
                                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                                ) {
                                    notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                                }
                            },
                        )
                    }
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("صوت التذكير", color = Color.White, fontFamily = SettingsFont, fontSize = 14.sp)
                            Text(
                                StudySounds.titleOf(context, studySoundKey) + " مع الاهتزاز",
                                color = SettingsMuted, fontFamily = SettingsFont, fontSize = 11.sp,
                            )
                        }
                        TextButton(onClick = { showSoundPicker = true }) {
                            Text("تغيير", color = SettingsCyan, fontFamily = SettingsFont, fontSize = 13.sp)
                        }
                    }
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("تجربة المنبّه في وضع السكون", color = Color.White, fontFamily = SettingsFont, fontSize = 14.sp)
                            Text(
                                "يرن بعد 10 ثوانٍ — اقفل الشاشة أو اخرج للتأكد",
                                color = SettingsMuted, fontFamily = SettingsFont, fontSize = 11.sp,
                            )
                        }
                        TextButton(onClick = {
                            if (Build.VERSION.SDK_INT >= 33 && !hasNotificationPermission) {
                                notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                            StudyReminder.scheduleTestAlarm(context, delaySeconds = 10)
                            Toast.makeText(
                                context,
                                "سيرن المنبّه التجريبي بعد 10 ثوانٍ — يمكنك قفل الشاشة الآن",
                                Toast.LENGTH_LONG,
                            ).show()
                        }) {
                            Text("جرّب", color = SettingsCyan, fontFamily = SettingsFont, fontSize = 13.sp)
                        }
                    }
                    if (reminderOn) {
                        val allReady = hasNotificationPermission && canExactAlarm && batteryUnrestricted && canFullScreen && !alarmMuted
                        if (allReady) {
                            Text(
                                "جاهز — سيعمل المنبّه في وضع السكون وحتى بعد الخروج من التطبيق.",
                                color = Color(0xFF7BE495),
                                fontFamily = SettingsFont,
                                fontSize = 11.sp,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        } else {
                            if (!batteryUnrestricted) {
                                AlarmPermissionRow(
                                    title = "السماح بالعمل في الخلفية (البطارية)",
                                    detail = "مهم حتى لا يوقف الهاتف المنبّه أثناء النوم أو بعد إغلاق التطبيق",
                                    actionLabel = "تفعيل",
                                    onAction = { openUnrestrictedDownload(context) },
                                )
                            }
                            if (!canExactAlarm) {
                                AlarmPermissionRow(
                                    title = "إذن المنبّهات الدقيقة",
                                    detail = "لإيقاظ الهاتف في الدقيقة المحددة دون تأخير",
                                    actionLabel = "تفعيل",
                                    onAction = { StudyReminder.openExactAlarmSettings(context) },
                                )
                            }
                            if (!hasNotificationPermission && Build.VERSION.SDK_INT >= 33) {
                                AlarmPermissionRow(
                                    title = "إذن الإشعارات",
                                    detail = "لإظهار شاشة وزر إيقاف المنبّه",
                                    actionLabel = "سماح",
                                    onAction = { notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS) },
                                )
                            }
                            if (!canFullScreen) {
                                AlarmPermissionRow(
                                    title = "إظهار المنبّه فوق شاشة القفل",
                                    detail = "لإضاءة الشاشة وعرض أزرار الإيقاف والغفوة مباشرة",
                                    actionLabel = "تفعيل",
                                    onAction = { StudyReminder.openFullScreenIntentSettings(context) },
                                )
                            }
                            if (alarmMuted) {
                                Text(
                                    "تنبيه: مستوى صوت المنبّه في هاتفك صفر — ارفعه من أزرار الصوت حتى تسمع الرنين.",
                                    color = Color(0xFFFFD166),
                                    fontFamily = SettingsFont,
                                    fontSize = 11.sp,
                                    modifier = Modifier.padding(top = 4.dp),
                                )
                            }
                        }
                    }
                }

                SettingsGroup("التنزيل وإدارة التطبيق") {
                    SettingsRow("التنزيل من غير قيود", "فعّله لتنزيل بلا مشاكل") {
                        openUnrestrictedDownload(context)
                    }
                    SettingsRow("إعادة قفل بوابة القناة الآن", "سيُطلب إدخال الكود عند الدخول القادم") {
                        lockChannelGate(context)
                        onDismiss()
                    }
                    SettingsRow(
                        title = "فريق الدعم",
                        detail = "إصدار التطبيق على هاتفك: بناء " + com.shadowbooks.BuildConfig.VERSION_CODE,
                    ) { showSupport = true }
                }
            }
        }
    }

    if (showSoundPicker) StudySoundPickerDialog(
        selectedKey = studySoundKey,
        onSelect = { key ->
            if (key == StudySounds.SYSTEM_KEY) {
                // The phone's own ringtone list; the choice is saved when the student picks one.
                showSoundPicker = false
                ringtoneLauncher.launch(
                    Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
                        putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALL)
                        putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, "اختر نغمة التذكير")
                        putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
                        putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
                        putExtra(
                            RingtoneManager.EXTRA_RINGTONE_EXISTING_URI,
                            StudySounds.ringtoneUri(context),
                        )
                    },
                )
            } else {
                studySoundKey = key
                StudySounds.setSelected(context, key)
                StudySounds.playPreview(context, key)
            }
        },
        onPreview = { key -> StudySounds.playPreview(context, key) },
        onDismiss = {
            StudySounds.stopPreview()
            showSoundPicker = false
        },
    )
    if (showTrash) TrashDialog(onDismiss = { showTrash = false })
    if (showSupport) SupportDialog(onDismiss = { showSupport = false })
    if (showDownloaded) {
        DownloadedFilesSheet(
            onDismiss = { showDownloaded = false },
            onOpenFile = {
                showDownloaded = false
                onDismiss()
            },
        )
    }
    if (showTransfer) FileTransferSheet(onDismiss = { showTransfer = false })
}

@Composable
private fun AlarmPermissionRow(
    title: String,
    detail: String,
    actionLabel: String,
    onAction: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xFF1F2D3D))
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = Color(0xFFFFD166), fontFamily = SettingsFont, fontWeight = FontWeight.Bold, fontSize = 12.sp)
            Text(detail, color = SettingsMuted, fontFamily = SettingsFont, fontSize = 11.sp)
        }
        TextButton(onClick = onAction) {
            Text(actionLabel, color = SettingsCyan, fontFamily = SettingsFont, fontWeight = FontWeight.Bold, fontSize = 12.sp)
        }
    }
}

@Composable
private fun SettingsGroup(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(SettingsCard)
            .padding(horizontal = 13.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
        content = {
            Text(title, color = SettingsCyan, fontFamily = SettingsFont, fontWeight = FontWeight.ExtraBold, fontSize = 14.sp)
            content()
        },
    )
}

@Composable
private fun SettingsRow(title: String, detail: String, onClick: () -> Unit) {
    TextButton(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth()) {
            Text(
                title,
                color = Color.White,
                fontFamily = SettingsFont,
                fontSize = 15.sp,
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                detail,
                color = SettingsMuted,
                fontFamily = SettingsFont,
                fontSize = 12.sp,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun TrashDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val version = TrashBin.version
    val items = remember(version) { TrashBin.items(context) }
    val deviceItems = remember(version) { TrashBin.deviceItems(context) }
    var emptyConfirm by remember { mutableStateOf(false) }
    var foreverItem by remember { mutableStateOf<TrashItem?>(null) }
    var deleteDeviceItem by remember { mutableStateOf<DeviceTrashItem?>(null) }
    var restoringId by remember { mutableStateOf<String?>(null) }
    // Store IDs, not model instances, so pending Android approval survives rotation.
    var restoreDeviceTargetId by rememberSaveable { mutableStateOf("") }
    var deleteDeviceTargetId by rememberSaveable { mutableStateOf("") }

    val restoreDeviceLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult(),
    ) { result ->
        val targetId = restoreDeviceTargetId
        restoreDeviceTargetId = ""
        val target = TrashBin.deviceItems(context).firstOrNull { it.id == targetId }
        if (target != null) {
            if (result.resultCode == Activity.RESULT_OK) {
                TrashBin.removeDeviceFile(context, target)
                Toast.makeText(context, "أُعيد الملف إلى مكانه الأصلي.", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(context, "لم تتم الاستعادة؛ رفض Android الطلب أو منعها مزوّد الملفات.", Toast.LENGTH_LONG).show()
            }
        }
    }

    val deleteDeviceLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult(),
    ) { result ->
        val targetId = deleteDeviceTargetId
        deleteDeviceTargetId = ""
        val target = TrashBin.deviceItems(context).firstOrNull { it.id == targetId }
        if (target != null) {
            if (result.resultCode == Activity.RESULT_OK) {
                TrashBin.removeDeviceFile(context, target)
                Toast.makeText(context, "حُذف الملف نهائيًا بموافقة Android.", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(context, "لم يوافق Android على الحذف النهائي؛ بقي الملف في السلة.", Toast.LENGTH_LONG).show()
            }
        }
    }

    fun restorePhoneFile(item: DeviceTrashItem) {
        if (Build.VERSION.SDK_INT < 30) {
            Toast.makeText(context, "استعادة سلة ملفات الهاتف تتطلب Android 11 أو أحدث؛ لم يتغير الملف.", Toast.LENGTH_LONG).show()
            return
        }
        runCatching {
            val request = MediaStore.createTrashRequest(
                context.contentResolver,
                listOf(Uri.parse(item.uri)),
                false,
            )
            restoreDeviceTargetId = item.id
            restoreDeviceLauncher.launch(IntentSenderRequest.Builder(request.intentSender).build())
        }.onFailure {
            restoreDeviceTargetId = ""
            Toast.makeText(context, "تعذّرت الاستعادة. تحقّق من صلاحية الملف ودعم مزوّد الملفات.", Toast.LENGTH_LONG).show()
        }
    }

    fun permanentlyDeletePhoneFile(item: DeviceTrashItem) {
        if (Build.VERSION.SDK_INT < 30) {
            Toast.makeText(context, "الحذف النهائي من سلة الهاتف يتطلب Android 11 أو أحدث.", Toast.LENGTH_LONG).show()
            return
        }
        runCatching {
            val request = MediaStore.createDeleteRequest(context.contentResolver, listOf(Uri.parse(item.uri)))
            deleteDeviceTargetId = item.id
            deleteDeviceLauncher.launch(IntentSenderRequest.Builder(request.intentSender).build())
        }.onFailure {
            deleteDeviceTargetId = ""
            Toast.makeText(context, "تعذّر طلب الحذف النهائي من Android؛ بقي الملف في السلة.", Toast.LENGTH_LONG).show()
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SettingsCard,
        title = {
            Text("سلة المحذوفات", color = Color.White, fontFamily = SettingsFont, fontWeight = FontWeight.Bold)
        },
        text = {
            Column {
                Text(
                    "ملفات التطبيق والنسخ القديمة المستبدلة بالتحديث تبقى هنا 30 يومًا. عند استعادة نسخة وهناك نسخة حالية، تُنقل الحالية تلقائيًا إلى السلة لتبديلهما بسهولة.",
                    color = SettingsMuted, fontFamily = SettingsFont, fontSize = 12.sp,
                )
                Spacer(Modifier.height(10.dp))
                if (items.isEmpty() && deviceItems.isEmpty()) {
                    Text("السلة فارغة.", color = Color.White, fontFamily = SettingsFont, fontSize = 14.sp)
                } else {
                    Column(
                        Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        items.forEach { item ->
                            val reasonText = when (item.reason) {
                                TrashReason.REPLACED_BY_UPDATE -> "نسخة قديمة (قبل التحديث)"
                                TrashReason.SWAPPED_ON_RESTORE -> "نسخة سابقة (عند الاستعادة)"
                                TrashReason.DELETED -> "ملف محذوف"
                            }
                            val revText = if (item.rev > 0) " · إصدار ${item.rev}" else ""
                            val isRestoring = restoringId == item.id
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        item.fileName
                                            .removeSuffix(".pdf")
                                            .removeSuffix(".json")
                                            .replace('_', ' ')
                                            .replace('-', ' '),
                                        color = Color.White, fontFamily = SettingsFont, fontSize = 13.sp, maxLines = 2,
                                    )
                                    Text(
                                        "$reasonText$revText · ${formatSettingsSize(item.size)} · ${trashAge(item.deletedAt)}",
                                        color = if (item.reason == TrashReason.DELETED) SettingsMuted else Color(0xFFFFD166),
                                        fontFamily = SettingsFont,
                                        fontSize = 11.sp,
                                    )
                                }
                                IconButton(
                                    enabled = restoringId == null,
                                    onClick = {
                                        restoringId = item.id
                                        scope.launch {
                                            val result = withContext(Dispatchers.IO) {
                                                TrashBin.restore(context, item)
                                            }
                                            restoringId = null
                                            val message = when {
                                                !result.success -> "تعذّر استرجاع الملف."
                                                result.swappedCurrentToTrash && result.hasNewerUpdate ->
                                                    "تمت الاستعادة ونُقلت النسخة الحالية للسلة · يتوفر تحديث"
                                                result.swappedCurrentToTrash ->
                                                    "تمت الاستعادة ونُقلت النسخة السابقة إلى سلة المحذوفات"
                                                result.hasNewerUpdate ->
                                                    "تمت الاستعادة · هذه نسخة قديمة ويتوفر لها تحديث"
                                                else -> "تمت استعادة الملف بنجاح"
                                            }
                                            Toast.makeText(context, message, Toast.LENGTH_LONG).show()
                                        }
                                    },
                                ) {
                                    if (isRestoring) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(18.dp),
                                            strokeWidth = 2.dp,
                                            color = SettingsCyan,
                                        )
                                    } else {
                                        Icon(Icons.Filled.Restore, contentDescription = "استرجاع", tint = SettingsCyan)
                                    }
                                }
                                IconButton(
                                    enabled = restoringId == null,
                                    onClick = { foreverItem = item },
                                ) {
                                    Icon(Icons.Filled.DeleteOutline, contentDescription = "حذف نهائي", tint = SettingsDanger)
                                }
                            }
                        }
                        deviceItems.forEach { item ->
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(item.displayName, color = Color.White, fontFamily = SettingsFont, fontSize = 13.sp, maxLines = 2)
                                    Text(
                                        "ملف هاتف في سلة Android · ${formatSettingsSize(item.size)} · ${trashAge(item.deletedAt)}",
                                        color = SettingsMuted, fontFamily = SettingsFont, fontSize = 11.sp,
                                    )
                                }
                                IconButton(onClick = { restorePhoneFile(item) }) {
                                    Icon(Icons.Filled.Restore, contentDescription = "استعادة ملف الهاتف", tint = SettingsCyan)
                                }
                                IconButton(onClick = { deleteDeviceItem = item }) {
                                    Icon(Icons.Filled.DeleteOutline, contentDescription = "حذف ملف الهاتف نهائيًا", tint = SettingsDanger)
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Row {
                if (items.isNotEmpty()) {
                    TextButton(onClick = { emptyConfirm = true }) {
                        Text("إفراغ ملفات التطبيق", color = SettingsDanger, fontFamily = SettingsFont)
                    }
                }
                TextButton(onClick = onDismiss) {
                    Text("إغلاق", color = SettingsCyan, fontFamily = SettingsFont)
                }
            }
        },
    )

    if (emptyConfirm) {
        ConfirmTwiceDialog(
            what = "ملفات المتجر المحذوفة (${items.size} ملف)",
            note = "مسح نهائي لا يمكن التراجع عنه. ملفات الهاتف في سلة Android لا تتأثر.",
            onDismiss = { emptyConfirm = false },
            onConfirmed = {
                emptyConfirm = false
                TrashBin.emptyAll(context)
            },
        )
    }
    foreverItem?.let { item ->
        ConfirmTwiceDialog(
            what = item.fileName.removeSuffix(".pdf").replace('_', ' '),
            note = "مسح نهائي من السلة لا يمكن التراجع عنه.",
            onDismiss = { foreverItem = null },
            onConfirmed = {
                foreverItem = null
                TrashBin.deleteForever(context, item)
            },
        )
    }
    deleteDeviceItem?.let { item ->
        ConfirmTwiceDialog(
            what = item.displayName,
            note = "سيطلب Android موافقتك على الحذف النهائي. بعد تأكيد النظام لن يمكن استعادة الملف.",
            confirmLabel = "طلب الحذف النهائي",
            onDismiss = { deleteDeviceItem = null },
            onConfirmed = {
                deleteDeviceItem = null
                permanentlyDeletePhoneFile(item)
            },
        )
    }
}

private fun trashAge(deletedAt: Long): String {
    val days = ((System.currentTimeMillis() - deletedAt) / 86_400_000L).toInt()
    return when {
        days <= 0 -> "اليوم"
        days == 1 -> "قبل يوم"
        else -> "قبل $days يوم"
    }
}

private fun formatSettingsSize(bytes: Long): String {
    val megabytes = bytes / 1_048_576.0
    return if (megabytes < 1024.0) {
        String.format(Locale.US, "%.1f ميجا", megabytes)
    } else {
        String.format(Locale.US, "%.2f جيجا", megabytes / 1024.0)
    }
}

/**
 * «فريق الدعم»: who the support team is and how to reach it. The team's
 * number is never shown as text anywhere in the app — the WhatsApp button
 * simply opens a chat with the team when tapped.
 */
@Composable
private fun SupportDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth(0.86f)
                .clip(RoundedCornerShape(18.dp))
                .background(SettingsCard)
                .padding(horizontal = 16.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                "فريق الدعم",
                color = Color.White,
                fontFamily = SettingsFont,
                fontWeight = FontWeight.Bold,
                fontSize = 17.sp,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "نحن فريق دعم ShadowBooks، وهدفنا أن تصلك كتبك وملخصاتك ونماذجك " +
                    "بلا أي عائق. إذا واجهتك أي مشكلة في التطبيق — تنزيل لا يكتمل، " +
                    "ملف لا يفتح، أو خلل لاحظته في أي واجهة — فلا تتردد في إبلاغنا؛ " +
                    "بلاغك يساعدنا على إصلاح الخلل لك ولجميع زملائك الطلاب في أقرب " +
                    "تحديث. اكتب لنا وصفًا قصيرًا للمشكلة ومتى حدثت، ويسعدنا أيضًا " +
                    "سماع اقتراحاتك لتطوير التطبيق وجعله أفضل لك.",
                color = Color(0xFFE0E9F4),
                fontFamily = SettingsFont,
                fontSize = 13.sp,
                lineHeight = 20.sp,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                "إصدار التطبيق على هاتفك: بناء " + com.shadowbooks.BuildConfig.VERSION_CODE,
                color = SettingsMuted,
                fontFamily = SettingsFont,
                fontSize = 11.sp,
            )
            Spacer(Modifier.height(12.dp))
            // WhatsApp button: the icon itself, with the invitation under it.
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xFF1FA855).copy(alpha = 0.16f))
                    .clickable {
                        val message = android.net.Uri.encode(
                            "مرحبًا فريق دعم ShadowBooks، أواجه مشكلة في التطبيق " +
                                "(بناء " + com.shadowbooks.BuildConfig.VERSION_CODE + "): ",
                        )
                        val intent = android.content.Intent(
                            android.content.Intent.ACTION_VIEW,
                            android.net.Uri.parse("https://wa.me/962770767679?text=$message"),
                        )
                        try {
                            context.startActivity(intent)
                        } catch (e: Exception) {
                            // No browser/WhatsApp: nothing more we can open.
                        }
                    }
                    .padding(horizontal = 18.dp, vertical = 10.dp),
            ) {
                Icon(
                    painter = androidx.compose.ui.res.painterResource(R.drawable.ic_whatsapp),
                    contentDescription = "واتساب فريق الدعم",
                    tint = Color.Unspecified,
                    modifier = Modifier.size(40.dp),
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "اضغط لكي تبلّغ عن المشكلة",
                    color = Color(0xFF7BE3A8),
                    fontFamily = SettingsFont,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                )
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss) {
                    Text("إغلاق", color = SettingsCyan, fontFamily = SettingsFont, fontSize = 13.sp)
                }
            }
        }
    }
}

@Composable
private fun StudySoundPickerDialog(
    selectedKey: String,
    onSelect: (String) -> Unit,
    onPreview: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF122338),
        title = {
            Text("صوت التذكير", color = Color.White, fontFamily = SettingsFont, fontWeight = FontWeight.ExtraBold)
        },
        text = {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                StudySounds.options.forEach { option: StudySound ->
                    Row(
                        Modifier.fillMaxWidth()
                            .clickable(role = Role.RadioButton) { onSelect(option.resName) }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = option.resName == selectedKey,
                            onClick = { onSelect(option.resName) },
                            colors = RadioButtonDefaults.colors(selectedColor = SettingsCyan),
                        )
                        Text(
                            option.title,
                            modifier = Modifier.weight(1f),
                            color = Color.White,
                            fontFamily = SettingsFont,
                            fontSize = 14.sp,
                        )
                        TextButton(onClick = { onPreview(option.resName) }) {
                            Text("استماع", color = SettingsCyan, fontFamily = SettingsFont, fontSize = 13.sp)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("تم", color = SettingsCyan, fontFamily = SettingsFont, fontWeight = FontWeight.Bold)
            }
        },
    )
}
