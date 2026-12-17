package com.shadowbooks.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.shadowbooks.R
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Trial only. Exact supplied composition; light is drawn only in decorative regions. */
@Composable
internal fun ReferenceTrialWelcome(phase: State<Float>, onEnter: () -> Unit) {
    val identity = stringResource(R.string.welcome_identity)
    val title = stringResource(R.string.welcome_title)
    val subtitle = stringResource(R.string.welcome_subtitle)
    val project = stringResource(R.string.welcome_project)
    val year = stringResource(R.string.welcome_year)
    val wish = stringResource(R.string.welcome_wish)
    val credit = stringResource(R.string.welcome_credit)
    val enter = stringResource(R.string.welcome_enter)
    val interaction = remember { MutableInteractionSource() }
    BoxWithConstraints(Modifier.fillMaxSize().background(Color(0xFF02132D)), contentAlignment = Alignment.Center) {
        val frame = welcomeReferenceFrame(maxWidth.value, maxHeight.value)
        Box(Modifier.size(frame.width.dp, frame.height.dp)) {
            Image(painterResource(R.drawable.welcome_trial_reference),
                contentDescription = listOf(identity, title, subtitle, project, year, wish, credit).joinToString(". "),
                contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
            Canvas(Modifier.fillMaxSize()) {
                val angle = phase.value * 2f * PI.toFloat()
                // Zero at both ends: the unlit frame is exactly the supplied image.
                val pulse = (1f - cos(angle)) / 2f
                fun glow(x: Float, y: Float, radius: Float, alpha: Float) {
                    val center = Offset(x / WELCOME_REFERENCE_WIDTH * size.width, y / WELCOME_REFERENCE_HEIGHT * size.height)
                    val r = radius / WELCOME_REFERENCE_WIDTH * size.width
                    drawCircle(brush = Brush.radialGradient(listOf(Color(0xFF00CBFF).copy(alpha = alpha * pulse),
                        Color.Transparent), center = center, radius = r), radius = r, center = center)
                }
                // Sky light / existing orbit sparks. Logos, book glyph and all text remain stationary.
                glow(797f - sin(angle) * 8f, 22f, 105f, .14f)
                glow(725f, 175f + sin(angle) * 5f, 28f, .35f)
                glow(142f + sin(angle) * 5f, 446f, 22f, .30f)
                glow(666f - sin(angle) * 5f, 434f, 22f, .30f)
                glow(359f, 600f, 95f, .12f)
                // Button glints and lower ribbon: never illuminate or warp its printed label.
                glow(420f + sin(angle) * 16f, 1406f, 52f, .22f)
                glow(420f - sin(angle) * 12f, 1532f, 48f, .20f)
                glow(420f + sin(angle) * 18f, 1665f, 140f, .13f)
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
