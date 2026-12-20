package com.shadowbooks.reminder

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AlarmOff
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Snooze
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shadowbooks.MainActivity
import com.shadowbooks.R
import com.shadowbooks.ui.theme.ShadowBooksTheme
import java.util.Calendar

/**
 * Full-screen alarm window shown over the lock screen when the daily study reminder rings.
 * Turns the display on, keeps it awake while ringing, and gives large Stop / Snooze / Open controls.
 */
class StudyAlarmActivity : ComponentActivity() {
    private val onAlarmStopped: () -> Unit = {
        runOnUiThread {
            if (!isFinishing && !isDestroyed) finish()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        configureLockScreenWindow()
        StudyAlarmState.addStopListener(onAlarmStopped)

        val isTest = intent?.getBooleanExtra(StudyReminder.EXTRA_IS_TEST, false) == true
        val alarmLabel = intent?.getStringExtra(StudyReminder.EXTRA_ALARM_LABEL)?.trim().orEmpty()
        val soundKey = if (intent?.hasExtra(StudyReminder.EXTRA_SOUND_KEY) == true) {
            intent.getStringExtra(StudyReminder.EXTRA_SOUND_KEY).orEmpty()
        } else {
            StudySounds.selectedKey(this)
        }
        val ringtoneUri = intent?.getStringExtra(StudyReminder.EXTRA_RINGTONE_URI)?.let { Uri.parse(it) }
        val soundTitle = StudySounds.titleOf(this, soundKey, ringtoneUri)
        val snoozeMin = StudyReminder.snoozeMinutes(this)
        val now = Calendar.getInstance()
        val timeLabel = StudyReminder.formatTime(
            now.get(Calendar.HOUR_OF_DAY),
            now.get(Calendar.MINUTE),
        )

        setContent {
            ShadowBooksTheme {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    // Keep the controls on screen until the user explicitly stops, snoozes, or opens the app.
                    BackHandler(enabled = true) { }
                    StudyAlarmScreen(
                        timeLabel = timeLabel,
                        isTest = isTest,
                        alarmLabel = alarmLabel,
                        soundTitle = soundTitle,
                        snoozeMinutes = snoozeMin,
                        onOpenApp = ::openAppAndStop,
                        onSnooze = ::snoozeAndClose,
                        onStop = ::stopAndClose,
                    )
                }
            }
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val code = event.keyCode
        if (code == KeyEvent.KEYCODE_VOLUME_UP || code == KeyEvent.KEYCODE_VOLUME_DOWN) {
            val action = StudyReminder.volumeButtonAction(this)
            if (action != VolumeButtonAction.NONE) {
                if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                    when (action) {
                        VolumeButtonAction.SNOOZE -> snoozeAndClose()
                        VolumeButtonAction.DISMISS -> stopAndClose()
                        VolumeButtonAction.NONE -> Unit
                    }
                }
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onDestroy() {
        StudyAlarmState.removeStopListener(onAlarmStopped)
        super.onDestroy()
    }

    private fun configureLockScreenWindow() {
        window.statusBarColor = android.graphics.Color.rgb(7, 19, 38)
        window.navigationBarColor = android.graphics.Color.rgb(7, 19, 38)
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON,
            )
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private fun stopAndClose() {
        StudyReminder.stopRinging(this)
        finish()
    }

    private fun snoozeAndClose() {
        val snoozeMin = StudyReminder.snoozeMinutes(this)
        StudyReminder.scheduleSnooze(this, snoozeMin)
        Toast.makeText(
            this,
            "تم تأجيل المنبّه ${StudyReminder.formatSnooze(snoozeMin)}",
            Toast.LENGTH_SHORT,
        ).show()
        finish()
    }

    private fun openAppAndStop() {
        StudyReminder.stopRinging(this)
        val launchMain = {
            startActivity(
                Intent(this, MainActivity::class.java)
                    .putExtra(StudyReminder.EXTRA_FROM_ALARM, true)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            )
            finish()
        }
        if (Build.VERSION.SDK_INT >= 26) {
            val km = getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
            if (km?.isKeyguardLocked == true) {
                km.requestDismissKeyguard(
                    this,
                    object : KeyguardManager.KeyguardDismissCallback() {
                        override fun onDismissSucceeded() = launchMain()
                        override fun onDismissCancelled() = finish()
                        override fun onDismissError() = launchMain()
                    },
                )
                return
            }
        }
        launchMain()
    }
}

private val AlarmFont = FontFamily(
    Font(R.font.tajawal_regular),
    Font(R.font.tajawal_extrabold, FontWeight.Bold),
    Font(R.font.tajawal_extrabold, FontWeight.ExtraBold),
)

@Composable
private fun StudyAlarmScreen(
    timeLabel: String,
    isTest: Boolean,
    alarmLabel: String,
    soundTitle: String,
    snoozeMinutes: Int,
    onOpenApp: () -> Unit,
    onSnooze: () -> Unit,
    onStop: () -> Unit,
) {
    val pulse by rememberInfiniteTransition(label = "alarm_pulse").animateFloat(
        initialValue = 0.94f,
        targetValue = 1.08f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 700, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "alarm_scale",
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(Color(0xFF071326), Color(0xFF0E2444), Color(0xFF071326)),
                ),
            )
            .safeDrawingPadding()
            .padding(horizontal = 24.dp, vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = "ShadowBooks",
            color = Color(0xFF65D4FA),
            fontFamily = AlarmFont,
            fontWeight = FontWeight.Bold,
            fontSize = 15.sp,
        )

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(104.dp)
                    .scale(pulse)
                    .clip(CircleShape)
                    .background(Color(0xFF65D4FA).copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(72.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF65D4FA).copy(alpha = 0.28f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Filled.NotificationsActive,
                        contentDescription = null,
                        tint = Color(0xFF65D4FA),
                        modifier = Modifier.size(40.dp),
                    )
                }
            }
            Text(
                text = timeLabel,
                color = Color.White,
                fontFamily = AlarmFont,
                fontWeight = FontWeight.Bold,
                fontSize = 46.sp,
            )
            Text(
                text = when {
                    isTest -> "تجربة منبّه المذاكرة"
                    alarmLabel.isNotBlank() -> alarmLabel
                    else -> "حان وقت المذاكرة"
                },
                color = Color.White,
                fontFamily = AlarmFont,
                fontWeight = FontWeight.Bold,
                fontSize = 24.sp,
                textAlign = TextAlign.Center,
            )
            Text(
                text = "جلسة تركيز قصيرة اليوم تصنع فرقًا كبيرًا غدًا.",
                color = Color(0xFFBBD0E6),
                fontFamily = AlarmFont,
                fontSize = 15.sp,
                lineHeight = 24.sp,
                textAlign = TextAlign.Center,
            )
            Text(
                text = soundTitle,
                color = Color(0xFF65D4FA),
                fontFamily = AlarmFont,
                fontWeight = FontWeight.SemiBold,
                fontSize = 13.sp,
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color(0xFF132C4E))
                    .padding(horizontal = 14.dp, vertical = 5.dp),
            )
        }

        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Button(
                onClick = onOpenApp,
                modifier = Modifier.fillMaxWidth().height(54.dp),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xFF65D4FA),
                    contentColor = Color(0xFF061B29),
                ),
            ) {
                Icon(Icons.Filled.MenuBook, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("افتح ShadowBooks للمذاكرة", fontFamily = AlarmFont, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            }
            OutlinedButton(
                onClick = onSnooze,
                modifier = Modifier.fillMaxWidth().height(50.dp),
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, Color(0xFF65D4FA).copy(alpha = 0.55f)),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
            ) {
                Icon(Icons.Filled.Snooze, contentDescription = null, modifier = Modifier.size(19.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    "غفوة ${StudyReminder.formatSnooze(snoozeMinutes)}",
                    fontFamily = AlarmFont,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp,
                )
            }
            Button(
                onClick = onStop,
                modifier = Modifier.fillMaxWidth().height(54.dp),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xFFC62828),
                    contentColor = Color.White,
                ),
            ) {
                Icon(Icons.Filled.AlarmOff, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("إيقاف المنبّه", fontFamily = AlarmFont, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            }
        }
    }
}
