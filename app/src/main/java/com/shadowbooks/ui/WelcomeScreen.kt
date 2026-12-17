package com.shadowbooks.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.annotation.StringRes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.shadowbooks.BuildConfig
import com.shadowbooks.R
import java.security.MessageDigest

private const val HeroAspect = 953f / 672f
private val Navy = Color(0xFF02132D)
private val Gold = Color(0xFFFFD263)
private val Cyan = Color(0xFF00CBFF)
private val SeaGlass = Color(0xFF88F0F8)
private val GoldRuleBrush = Brush.horizontalGradient(listOf(Gold.copy(alpha = 0.16f), Gold, Gold.copy(alpha = 0.16f)))
private val EnterBrush = Brush.verticalGradient(listOf(Color(0xFF19E4F6), Color(0xFF00C8F3), Color(0xFF00ACF2)))
private val FollowBrush = Brush.verticalGradient(listOf(Color(0xFF2EE06E), Color(0xFF16B254)))
private val Tajawal = FontFamily(
    Font(R.font.tajawal_regular, FontWeight.Normal),
    Font(R.font.tajawal_extrabold, FontWeight.ExtraBold),
)
private val WhatsGreen = Color(0xFF25D366)

// Channel gate (method "ج"): the code is posted inside the WhatsApp channel only. The app
// never contains the readable code — only its SHA-256 digest is stored (split below and
// reassembled at check time), so the code cannot be read out of the APK. Typing the code
// once unlocks the app on this device.
private const val ChannelUrl = "https://whatsapp.com/channel/0029Vb8xx5LCsU9RQXEXTS1t"
private const val ChannelCodeDigest =
    "e9e013180772e5d3a0fc7f573b6accee" + "38ce953260607251aebc21627ae3b8a1"
private const val GatePreferences = "welcome_gate"
private const val GateUnlockedKey = "channel_unlocked"

private fun gatePreferences(context: Context) =
    context.getSharedPreferences(GatePreferences, Context.MODE_PRIVATE)

/** True when the channel code already unlocked THIS app version on this device. */
internal fun isChannelUnlocked(context: Context): Boolean =
    gatePreferences(context).getInt("channel_unlocked_for", -1) == BuildConfig.VERSION_CODE

/** One correct code unlocks the current app version only; the next update re-locks. */
internal fun markChannelUnlocked(context: Context) {
    gatePreferences(context).edit()
        .putInt("channel_unlocked_for", BuildConfig.VERSION_CODE)
        .apply()
}

/** Settings action: lock the gate again so the next entry asks for the code. */
internal fun lockChannelGate(context: Context) {
    gatePreferences(context).edit().remove("channel_unlocked_for").apply()
}

/** Checks the typed code against the stored digest; the readable code is never stored. */
private fun channelCodeMatches(input: String): Boolean {
    val normalized = input.trim().uppercase()
    if (normalized.isEmpty()) return false
    val typedDigest = MessageDigest.getInstance("SHA-256")
        .digest(normalized.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }
    return MessageDigest.isEqual(
        typedDigest.toByteArray(Charsets.UTF_8),
        ChannelCodeDigest.toByteArray(Charsets.UTF_8),
    )
}

@Composable
fun WelcomeScreen(onEnter: () -> Unit) {
    val phase = rememberWelcomePhase()
    val context = LocalContext.current
    var showGate by rememberSaveable { mutableStateOf(false) }
    // The welcome "دخول" button never enters directly on a locked device: it raises the
    // channel gate first. One correct code unlocks this app version only.
    val enter: () -> Unit = {
        if (isChannelUnlocked(context)) onEnter() else showGate = true
    }
    BoxWithConstraints(
        modifier = Modifier.fillMaxSize().background(Navy).safeDrawingPadding(),
        contentAlignment = Alignment.TopCenter,
    ) {
        if (BuildConfig.BUILD_TYPE == "trial") {
            TrialWelcomeContent(maxWidth, maxHeight, phase, enter)
        } else {
            // Avoid a screen-sized illustration in short landscape or split-screen windows.
            val panelWidth = minOf(maxWidth, 520.dp, (maxHeight * 0.7f).coerceAtLeast(340.dp))
            val bodyMinHeight = (maxHeight - panelWidth / HeroAspect).coerceAtLeast(0.dp)
            Column(
                modifier = Modifier.width(panelWidth).fillMaxHeight().verticalScroll(rememberScrollState()),
            ) {
                Box(Modifier.fillMaxWidth().aspectRatio(HeroAspect)) {
                    WelcomeBackdrop(WelcomePlane.Sky, phase, Modifier.matchParentSize())
                    // Original emblem, wordmark and neon book: fixed above the moving blue sky.
                    Image(
                        painter = painterResource(R.drawable.welcome_hero),
                        contentDescription = stringResource(R.string.welcome_identity),
                        contentScale = ContentScale.FillBounds,
                        modifier = Modifier.matchParentSize(),
                    )
                }
                WelcomeDetails(panelWidth, bodyMinHeight, phase, enter)
            }
        }
    }
    if (showGate) {
        ChannelGateDialog(
            onDismiss = { showGate = false },
            onUnlocked = {
                markChannelUnlocked(context)
                showGate = false
                onEnter()
            },
        )
    }
}

/** The installed/public welcome stays unchanged. Only the trial opts into this composition. */
@Composable
private fun TrialWelcomeContent(width: Dp, height: Dp, phase: State<Float>, onEnter: () -> Unit) {
    val geometry = remember(width, height) { welcomeTrialGeometry(width.value, height.value) }
    val scale = (geometry.contentWidth / 390f).coerceIn(0.90f, 1.12f)
    Box(Modifier.fillMaxSize()) {
        // Retain the SAME moving night bands and blue rays, driven by the original lifecycle-aware clock.
        WelcomeBackdrop(WelcomePlane.Night, phase, Modifier.matchParentSize())
        Column(
            modifier = Modifier.align(Alignment.TopCenter).width(geometry.contentWidth.dp)
                .fillMaxHeight().verticalScroll(rememberScrollState())
                .padding(horizontal = geometry.horizontalInset.dp)
                .padding(top = geometry.topInset.dp, bottom = geometry.bottomInset.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(Modifier.fillMaxWidth().aspectRatio(3.17f)) {
                WelcomeBackdrop(WelcomePlane.Sky, phase, Modifier.matchParentSize())
                // Both untouched logos share a single original crop: no redrawing or text replacement.
                WelcomeArtworkRegion(0, 0, 745, 235, Modifier.matchParentSize(),
                    stringResource(R.string.welcome_identity))
            }
            Spacer(Modifier.height(12.dp))
            Box(Modifier.width(geometry.iconWidth.dp).aspectRatio(550f / 452f), contentAlignment = Alignment.Center) {
                Canvas(Modifier.matchParentSize()) {
                    val breathe = (1f - kotlin.math.cos(phase.value * 2f * kotlin.math.PI.toFloat())) / 2f
                    drawCircle(Brush.radialGradient(listOf(Cyan.copy(alpha = 0.14f + 0.04f * breathe),
                        Cyan.copy(alpha = 0.035f), Color.Transparent), center = center,
                        radius = size.minDimension * 0.6f), radius = size.minDimension * 0.6f)
                }
                WelcomeArtworkRegion(205, 220, 550, 452, Modifier.matchParentSize(), null)
            }
            Spacer(Modifier.height(10.dp))
            WelcomeLabel(R.string.welcome_title, (28 * scale).sp, Color.White, FontWeight.ExtraBold,
                modifier = Modifier.semantics { heading() })
            Spacer(Modifier.height(4.dp))
            WelcomeLabel(R.string.welcome_subtitle, (21 * scale).sp, SeaGlass)
            Spacer(Modifier.height(geometry.sectionGap.dp))
            RuledLine(Modifier.fillMaxWidth(), labelMaxWidth = geometry.contentWidth.dp * 0.72f) {
                WelcomeLabel(R.string.welcome_project, (19 * scale).sp, Gold, FontWeight.ExtraBold)
            }
            Spacer(Modifier.height(10.dp))
            RuledLine(Modifier.fillMaxWidth(0.88f), labelMaxWidth = geometry.contentWidth.dp * 0.58f, diamonds = true) {
                WelcomeLabel(R.string.welcome_year, (16 * scale).sp, Color(0xFFCDDFEE), style = FontStyle.Italic)
            }
            Spacer(Modifier.height(geometry.sectionGap.dp))
            WelcomeLabel(R.string.welcome_wish, (18 * scale).sp, Color.White, FontWeight.ExtraBold)
            Spacer(Modifier.height(24.dp))
            TrialEnterButton(scale, phase, onEnter)
            Spacer(Modifier.height(18.dp))
            WelcomeLabel(R.string.welcome_credit, (15 * scale).sp, Color(0xFFB7CADB))
        }
    }
}

/** Draw the existing lossless source region at its original aspect ratio; never regenerate a logo. */
@Composable
private fun WelcomeArtworkRegion(x: Int, y: Int, width: Int, height: Int, modifier: Modifier, description: String?) {
    val artwork = ImageBitmap.imageResource(R.drawable.welcome_hero)
    Canvas(modifier.then(if (description != null) Modifier.semantics {
        contentDescription = description
    } else Modifier)) {
        drawImage(artwork, srcOffset = IntOffset(x, y), srcSize = IntSize(width, height),
            dstSize = IntSize(size.width.toInt().coerceAtLeast(1), size.height.toInt().coerceAtLeast(1)))
    }
}

@Composable
private fun TrialEnterButton(scale: Float, phase: State<Float>, onEnter: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val pressScale by animateFloatAsState(if (pressed) 0.975f else 1f, tween(140), label = "Welcome press")
    Button(
        onClick = onEnter, interactionSource = interaction,
        modifier = Modifier.fillMaxWidth().heightIn(min = 58.dp)
            .graphicsLayer { scaleX = pressScale; scaleY = pressScale }
            .drawBehind {
                val breathe = (1f - kotlin.math.cos(phase.value * 2f * kotlin.math.PI.toFloat())) / 2f
                for (layer in 16 downTo 1) {
                    val spread = 17.dp.toPx() * layer / 16f
                    drawRoundRect(Cyan.copy(alpha = (0.008f + (16 - layer) * 0.001f) * (0.85f + breathe * 0.15f)),
                        topLeft = Offset(-spread, -spread), size = Size(size.width + spread * 2, size.height + spread * 2),
                        cornerRadius = CornerRadius(size.height / 2 + spread))
                }
            }.background(EnterBrush, CircleShape),
        shape = CircleShape, border = BorderStroke(1.dp, Color(0xFF48EAFF)),
        colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent, contentColor = Navy),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
    ) {
        WelcomeLabel(R.string.welcome_enter, (25 * scale).sp, Navy, FontWeight.ExtraBold)
    }
}

@Composable
private fun WelcomeDetails(width: Dp, minHeight: Dp, phase: State<Float>, onEnter: () -> Unit) {
    val scale = (width.value / 390f).coerceIn(0.80f, 1.30f)
    Box(Modifier.fillMaxWidth()) {
        WelcomeBackdrop(WelcomePlane.Night, phase, Modifier.matchParentSize())
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = minHeight)
                .padding(top = 2.dp, bottom = 28.dp * scale),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(Modifier.padding(horizontal = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                WelcomeLabel(
                    R.string.welcome_title, (29 * scale).sp, Color.White, FontWeight.ExtraBold,
                    modifier = Modifier.semantics { heading() },
                )
                Spacer(Modifier.height(3.dp * scale))
                WelcomeLabel(R.string.welcome_subtitle, (25 * scale).sp, SeaGlass)
            }
            Column(Modifier.padding(top = 14.dp * scale), horizontalAlignment = Alignment.CenterHorizontally) {
                RuledLine(Modifier.fillMaxWidth(), labelMaxWidth = width * 0.84f) {
                    WelcomeLabel(R.string.welcome_project, (20 * scale).sp, Gold, FontWeight.ExtraBold)
                }
                Spacer(Modifier.height(8.dp * scale))
                RuledLine(Modifier.fillMaxWidth(0.85f), labelMaxWidth = width * 0.60f, diamonds = true) {
                    WelcomeLabel(R.string.welcome_year, (18 * scale).sp, Color(0xFFCDDFEE), style = FontStyle.Italic)
                }
            }
            WelcomeLabel(
                R.string.welcome_wish, (21 * scale).sp, Color.White, FontWeight.ExtraBold,
                modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 18.dp * scale),
            )
            Column(
                modifier = Modifier.fillMaxWidth().padding(top = 30.dp * scale),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                EnterButton(scale, onEnter)
                Spacer(Modifier.height(16.dp * scale))
                WelcomeLabel(R.string.welcome_credit, (17 * scale).sp, Color(0xFFB7CADB))
            }
        }
    }
}

@Composable
private fun WelcomeLabel(
    @StringRes label: Int,
    size: TextUnit,
    color: Color,
    weight: FontWeight = FontWeight.Normal,
    modifier: Modifier = Modifier,
    style: FontStyle = FontStyle.Normal,
) {
    Text(
        text = stringResource(label),
        modifier = modifier,
        color = color,
        fontFamily = Tajawal,
        fontSize = size,
        lineHeight = size * 1.35f,
        letterSpacing = 0.sp,
        fontWeight = weight,
        fontStyle = style,
        textAlign = TextAlign.Center,
    )
}

@Composable
private fun RuledLine(
    modifier: Modifier,
    labelMaxWidth: Dp,
    diamonds: Boolean = false,
    label: @Composable () -> Unit,
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        GoldRule(Modifier.weight(1f), if (diamonds) Alignment.CenterStart else null)
        Box(Modifier.widthIn(max = labelMaxWidth)) { label() }
        GoldRule(Modifier.weight(1f), if (diamonds) Alignment.CenterEnd else null)
    }
}

@Composable
private fun GoldRule(modifier: Modifier, diamond: Alignment?) {
    Box(modifier.height(12.dp), contentAlignment = Alignment.Center) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(GoldRuleBrush))
        if (diamond != null) {
            Box(Modifier.align(diamond).size(8.dp).rotate(45f).background(Gold))
        }
    }
}

@Composable
private fun EnterButton(scale: Float, onEnter: () -> Unit) {
    val glowColor = Cyan
    Button(
        onClick = onEnter,
        modifier = Modifier
            .fillMaxWidth(0.89f)
            .heightIn(min = (55.dp * scale).coerceAtLeast(48.dp))
            .drawBehind {
                // Paint outside the pill, not over its text or Material press indication.
                for (layer in 12 downTo 1) {
                    val spread = 14.dp.toPx() * layer / 12f
                    drawRoundRect(
                        color = glowColor.copy(alpha = 0.012f + 0.002f * (12 - layer)),
                        topLeft = Offset(-spread, -spread),
                        size = Size(size.width + spread * 2, size.height + spread * 2),
                        cornerRadius = CornerRadius(size.height / 2 + spread),
                    )
                }
            }
            .background(EnterBrush, CircleShape),
        shape = CircleShape,
        border = BorderStroke(1.dp, Color(0xFF48EAFF)),
        colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent, contentColor = Navy),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
    ) {
        WelcomeLabel(R.string.welcome_enter, (28 * scale).sp, Navy, FontWeight.ExtraBold)
    }
}

/** Popup raised by the welcome "دخول" button: follow the channel, copy its posted code, enter. */
@Composable
private fun ChannelGateDialog(onDismiss: () -> Unit, onUnlocked: () -> Unit) {
    var code by rememberSaveable { mutableStateOf("") }
    var error by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    val openChannel = {
        runCatching {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(ChannelUrl)).setFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
        Unit
    }
    Dialog(onDismissRequest = onDismiss) {
        Box(Modifier.fillMaxWidth().padding(top = 42.dp)) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color(0xFF0C3A7A), Color(0xFF041A40))), RoundedCornerShape(26.dp))
                    .border(1.5.dp, Color(0xFFFFD876), RoundedCornerShape(26.dp))
                    .padding(start = 20.dp, end = 20.dp, top = 60.dp, bottom = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = stringResource(R.string.welcome_gate_title),
                    color = Color.White, fontFamily = Tajawal, fontWeight = FontWeight.ExtraBold,
                    fontSize = 25.sp, textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.welcome_gate_subtitle),
                    color = SeaGlass, fontFamily = Tajawal, fontSize = 15.sp, textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(18.dp))
                OutlinedTextField(
                    value = code,
                    onValueChange = { code = it.take(32); error = false },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    isError = error,
                    shape = RoundedCornerShape(24.dp),
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Ascii,
                        capitalization = KeyboardCapitalization.Characters,
                    ),
                    textStyle = TextStyle(
                        fontSize = 18.sp, letterSpacing = 2.sp, textAlign = TextAlign.Center,
                        textDirection = TextDirection.Ltr,
                    ),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Cyan,
                        unfocusedBorderColor = Cyan,
                        errorBorderColor = Color(0xFFFF8A80),
                        focusedLabelColor = Cyan,
                        unfocusedLabelColor = SeaGlass,
                        cursorColor = Cyan,
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        focusedContainerColor = Color(0xFF07224A),
                        unfocusedContainerColor = Color(0xFF07224A),
                    ),
                )
                if (error) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.welcome_gate_error),
                        color = Color(0xFFFFB4A8), fontFamily = Tajawal, fontSize = 13.5.sp,
                        textAlign = TextAlign.Center,
                    )
                }
                Spacer(Modifier.height(20.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    // RTL order: the first child sits at the right — دخول right, تابع left.
                    Button(
                        onClick = { if (channelCodeMatches(code)) onUnlocked() else error = true },
                        modifier = Modifier.weight(1f).heightIn(min = 50.dp).background(EnterBrush, CircleShape),
                        shape = CircleShape,
                        border = BorderStroke(1.dp, Color(0xFF48EAFF)),
                        colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent, contentColor = Navy),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    ) {
                        Text(
                            stringResource(R.string.welcome_enter),
                            fontFamily = Tajawal, fontWeight = FontWeight.ExtraBold, fontSize = 19.sp,
                        )
                    }
                    Button(
                        onClick = openChannel,
                        modifier = Modifier.weight(1f).heightIn(min = 50.dp).background(FollowBrush, CircleShape),
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent, contentColor = Color.White),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    ) {
                        Image(
                            painter = painterResource(R.drawable.gate_whatsapp),
                            contentDescription = null,
                            modifier = Modifier.size(21.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            stringResource(R.string.welcome_gate_follow),
                            fontFamily = Tajawal, fontWeight = FontWeight.ExtraBold, fontSize = 19.sp,
                        )
                    }
                }
            }
            ChannelLogoBadge(Modifier.align(Alignment.TopCenter).offset(y = (-48).dp).size(96.dp))
        }
    }
}

/** Circular badge showing the shadowFamily channel logo itself over a soft green halo. */
@Composable
private fun ChannelLogoBadge(modifier: Modifier = Modifier) {
    Box(modifier, contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .size(112.dp)
                .background(
                    Brush.radialGradient(listOf(WhatsGreen.copy(alpha = 0.45f), Color.Transparent)),
                    CircleShape,
                ),
        )
        Image(
            painter = painterResource(R.drawable.gate_channel_logo),
            contentDescription = stringResource(R.string.welcome_gate_badge),
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(96.dp)
                .clip(CircleShape)
                .border(1.dp, Color(0xFF8CF5B6), CircleShape),
        )
    }
}
