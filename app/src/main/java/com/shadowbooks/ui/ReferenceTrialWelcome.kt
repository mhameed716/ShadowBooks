package com.shadowbooks.ui

import android.graphics.Paint as NativePaint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.res.ResourcesCompat
import com.shadowbooks.R

/** Exact approved composition in both final and trial builds; only decorative light layers move. */
@Composable
internal fun ReferenceWelcome(phase: State<Float>, onEnter: () -> Unit) {
    val identity = stringResource(R.string.welcome_identity)
    val title = stringResource(R.string.welcome_title)
    val subtitle = stringResource(R.string.welcome_subtitle)
    val project = stringResource(R.string.welcome_project)
    val year = stringResource(R.string.welcome_year)
    val wish = stringResource(R.string.welcome_wish)
    val credit = stringResource(R.string.welcome_credit)
    val enter = stringResource(R.string.welcome_enter)
    val context = LocalContext.current
    val projectTypeface = remember(context) {
        ResourcesCompat.getFont(context, R.font.tajawal_extrabold)
            ?: Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    val projectGlowPaint = remember(projectTypeface) {
        NativePaint(NativePaint.ANTI_ALIAS_FLAG).apply {
            typeface = projectTypeface
            textSize = 52f
            textAlign = NativePaint.Align.CENTER
            color = 0xFFFACA28.toInt()
            setShadowLayer(7f, 0f, 0f, 0xA0FFB31F.toInt())
        }
    }
    val projectOutlinePaint = remember(projectTypeface) {
        NativePaint(NativePaint.ANTI_ALIAS_FLAG).apply {
            typeface = projectTypeface
            textSize = 52f
            textAlign = NativePaint.Align.CENTER
            style = NativePaint.Style.STROKE
            strokeWidth = 1.5f
            strokeJoin = NativePaint.Join.ROUND
            color = 0xFF7E4E09.toInt()
        }
    }
    val projectFillPaint = remember(projectTypeface) {
        NativePaint(NativePaint.ANTI_ALIAS_FLAG).apply {
            typeface = projectTypeface
            textSize = 52f
            textAlign = NativePaint.Align.CENTER
            color = 0xFFFACA28.toInt()
        }
    }
    val bitmap = ImageBitmap.imageResource(R.drawable.welcome_trial_reference).asAndroidBitmap()
    val motion = remember(bitmap) { ReferenceWelcomeMotion(bitmap) }
    val interaction = remember { MutableInteractionSource() }
    BoxWithConstraints(Modifier.fillMaxSize().background(Color(0xFF02132D)), contentAlignment = Alignment.Center) {
        val frame = welcomeReferenceFrame(maxWidth.value, maxHeight.value)
        Box(Modifier.size(frame.width.dp, frame.height.dp)) {
            Canvas(Modifier.fillMaxSize().semantics {
                contentDescription = listOf(identity, title, subtitle, project, year, wish, credit).joinToString(". ")
            }) {
                drawIntoCanvas { canvas ->
                    val nativeCanvas = canvas.nativeCanvas
                    motion.draw(nativeCanvas, size.width, size.height, phase.value)

                    // Draw the exact string resource with Android RTL shaping instead of
                    // baking Arabic glyphs into the background bitmap.
                    val saved = nativeCanvas.save()
                    nativeCanvas.scale(size.width / WELCOME_REFERENCE_WIDTH, size.height / WELCOME_REFERENCE_HEIGHT)
                    val metrics = projectFillPaint.fontMetrics
                    val baseline = 926f - (metrics.ascent + metrics.descent) / 2f
                    nativeCanvas.drawTextRun(
                        project, 0, project.length, 0, project.length,
                        421f, baseline, true, projectGlowPaint,
                    )
                    nativeCanvas.drawTextRun(
                        project, 0, project.length, 0, project.length,
                        421f, baseline, true, projectOutlinePaint,
                    )
                    nativeCanvas.drawTextRun(
                        project, 0, project.length, 0, project.length,
                        421f, baseline, true, projectFillPaint,
                    )
                    nativeCanvas.restoreToCount(saved)
                }
            }
            // Native accessible button/ripple exactly over the pictured pill. No duplicate label/artwork.
            Box(Modifier.absoluteOffset(x = (frame.width * WelcomeReferenceEnter.left).dp,
                y = (frame.height * WelcomeReferenceEnter.top).dp)
                .size((frame.width * WelcomeReferenceEnter.width).dp, (frame.height * WelcomeReferenceEnter.height).dp)
                .clip(CircleShape)
                .semantics { contentDescription = enter }
                .clickable(interactionSource = interaction, indication = ripple(color = Color(0xFF02132D)),
                    role = Role.Button, onClickLabel = enter, onClick = onEnter))
        }
    }
}
