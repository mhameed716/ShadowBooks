package com.shadowbooks.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.FolderCopy
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SupportAgent
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.shadowbooks.BuildConfig
import com.shadowbooks.R

private val SettingsBg = Color(0xFF071326)
private val SettingsCard = Color(0xFF13233A)
private val SettingsLine = Color(0xFF233B5C)
private val SettingsCyan = Color(0xFF65D4FA)
private val SettingsMuted = Color(0xFF9DADC0)

internal val SettingsFont = FontFamily(
    Font(R.font.tajawal_regular),
    Font(R.font.tajawal_extrabold, FontWeight.Bold),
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

/** Clean titles-only Settings screen routing to full-screen Trash and Study Reminder rooms. */
@Composable
fun SettingsSheet(onDismiss: () -> Unit) {
    val context = LocalContext.current
    var showTrash by rememberSaveable { mutableStateOf(false) }
    var showReminder by rememberSaveable { mutableStateOf(false) }
    var showSupport by remember { mutableStateOf(false) }
    var showDownloaded by rememberSaveable { mutableStateOf(false) }
    var showTransfer by rememberSaveable { mutableStateOf(false) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(SettingsBg)
                    .safeDrawingPadding(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(SettingsCard)
                        .padding(horizontal = 18.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        Icons.Filled.Settings,
                        contentDescription = null,
                        tint = SettingsCyan,
                        modifier = Modifier.size(24.dp),
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = "الإعدادات",
                        color = Color.White,
                        fontFamily = SettingsFont,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 21.sp,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onDismiss) {
                        Text(
                            text = "إغلاق",
                            color = SettingsCyan,
                            fontFamily = SettingsFont,
                            fontWeight = FontWeight.Bold,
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
                    SettingsGroup("الملفات") {
                        SettingsTitleRow(
                            title = "سلة المهملات",
                            icon = Icons.Filled.DeleteOutline,
                        ) { showTrash = true }
                        HorizontalDivider(color = SettingsLine.copy(alpha = 0.5f))
                        SettingsTitleRow(
                            title = "الملفات المحمّلة",
                            icon = Icons.Filled.FolderCopy,
                        ) { showDownloaded = true }
                        HorizontalDivider(color = SettingsLine.copy(alpha = 0.5f))
                        SettingsTitleRow(
                            title = "إرسال واستيراد الملفات",
                            icon = Icons.Filled.SwapHoriz,
                        ) { showTransfer = true }
                    }

                    SettingsGroup("المذاكرة") {
                        SettingsTitleRow(
                            title = "تذكير المذاكرة",
                            icon = Icons.Filled.Alarm,
                        ) { showReminder = true }
                    }

                    SettingsGroup("التطبيق") {
                        SettingsTitleRow(
                            title = "التنزيل من غير قيود",
                            icon = Icons.Filled.CloudDownload,
                        ) { openUnrestrictedDownload(context) }
                        HorizontalDivider(color = SettingsLine.copy(alpha = 0.5f))
                        SettingsTitleRow(
                            title = "إعادة قفل بوابة القناة الآن",
                            icon = Icons.Filled.Lock,
                        ) {
                            lockChannelGate(context)
                            onDismiss()
                        }
                        HorizontalDivider(color = SettingsLine.copy(alpha = 0.5f))
                        SettingsTitleRow(
                            title = "فريق الدعم",
                            icon = Icons.Filled.SupportAgent,
                        ) { showSupport = true }
                    }
                }
            }
        }
    }

    if (showTrash) TrashScreen(onDismiss = { showTrash = false })
    if (showReminder) StudyReminderScreen(onDismiss = { showReminder = false })
    if (showSupport) SupportDialog(onDismiss = { showSupport = false })
    if (showDownloaded) {
        DownloadedFilesScreen(
            onDismiss = { showDownloaded = false },
            onOpenFile = {
                showDownloaded = false
                onDismiss()
            },
        )
    }
    if (showTransfer) FileTransferScreen(onDismiss = { showTransfer = false })
}

@Composable
private fun SettingsGroup(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = title,
            color = SettingsCyan,
            fontFamily = SettingsFont,
            fontWeight = FontWeight.Bold,
            fontSize = 13.sp,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(SettingsCard)
                .padding(horizontal = 14.dp, vertical = 4.dp),
            content = content,
        )
    }
}

@Composable
private fun SettingsTitleRow(
    title: String,
    icon: ImageVector,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = SettingsCyan,
            modifier = Modifier.size(21.dp),
        )
        Spacer(Modifier.width(12.dp))
        Text(
            text = title,
            color = Color.White,
            fontFamily = SettingsFont,
            fontWeight = FontWeight.Bold,
            fontSize = 15.sp,
            modifier = Modifier.weight(1f),
        )
        Icon(
            imageVector = Icons.Filled.ChevronLeft,
            contentDescription = null,
            tint = SettingsMuted,
            modifier = Modifier.size(20.dp),
        )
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
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            Column(
                modifier = Modifier
                    .fillMaxWidth(0.86f)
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
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    "إصدار التطبيق على هاتفك: بناء " + BuildConfig.VERSION_CODE,
                    color = SettingsMuted,
                    fontFamily = SettingsFont,
                    fontSize = 11.sp,
                )
                Spacer(Modifier.height(12.dp))
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color(0xFF1FA855).copy(alpha = 0.16f))
                        .clickable {
                            val message = Uri.encode(
                                "مرحبًا فريق دعم ShadowBooks، أواجه مشكلة في التطبيق " +
                                    "(بناء " + BuildConfig.VERSION_CODE + "): ",
                            )
                            val intent = Intent(
                                Intent.ACTION_VIEW,
                                Uri.parse("https://wa.me/962770767679?text=$message"),
                            )
                            try {
                                context.startActivity(intent)
                            } catch (_: Exception) {
                                // No browser/WhatsApp available.
                            }
                        }
                        .padding(horizontal = 18.dp, vertical = 10.dp),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_whatsapp),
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
}
