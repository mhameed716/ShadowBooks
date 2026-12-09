package com.shadowbooks.ui.reader

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shadowbooks.R

/**
 * «القراءة الآلية»: the same circular, translucent button as the page
 * translation control, so the reader's two aids look like siblings.
 */
@Composable
internal fun PageListenButton(
    listening: Boolean,
    page: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val description = stringResource(
        if (listening) R.string.listen_stop_description else R.string.listen_start_description,
        (page + 1).arabicDigits(),
    )
    val scheme = MaterialTheme.colorScheme
    TextButton(
        onClick = onClick,
        modifier = modifier.heightIn(min = 48.dp).semantics { contentDescription = description },
        shape = CircleShape,
        border = BorderStroke(1.dp, scheme.primary.copy(alpha = .55f)),
        colors = ButtonDefaults.textButtonColors(
            containerColor = Color.Transparent,
            contentColor = scheme.primary,
        ),
        contentPadding = PaddingValues(horizontal = 9.dp, vertical = 2.dp),
    ) {
        Icon(
            // While the book is being read aloud this button is the way OUT of
            // the listening mode (the bar's ■ also ends it): a pause icon made
            // it look like it only stopped for a moment.
            if (listening) Icons.Filled.Close else Icons.Filled.PlayArrow,
            null,
            Modifier.size(18.dp),
        )
        Spacer(Modifier.width(5.dp))
        Text(
            stringResource(if (listening) R.string.listen_button_active else R.string.listen_button),
            style = MaterialTheme.typography.labelLarge.copy(
                shadow = Shadow(color = scheme.surface, blurRadius = 3f),
            ),
        )
    }
}

/**
 * The light control strip under the page: play/pause, stop, voice, speed,
 * line/page arrows and the pointing finger. Deliberately small — two thin rows
 * over a translucent parchment, never covering the text.
 */
@Composable
internal fun NarrationControls(
    session: NarrationSession,
    onPlayPause: () -> Unit,
    onStop: () -> Unit,
    onLine: (Int) -> Unit,
    onPage: (Int) -> Unit,
    onVoice: (Int) -> Unit,
    onSpeed: (Float) -> Unit,
    onFinger: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val ink = scheme.onSurface
    val accent = scheme.primary
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(18.dp),
        color = scheme.surface.copy(alpha = 0.90f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.35f)),
        tonalElevation = 0.dp,
        shadowElevation = 2.dp,
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            // Row 1 — transport, kept physical LTR so the arrows point where they act.
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    // The button is the button: never hidden behind punctuation.
                    val playLabel = stringResource(
                        if (session.playing) R.string.listen_pause else R.string.listen_play,
                    )
                    IconButton(onClick = onPlayPause, modifier = Modifier.size(34.dp)) {
                        if (session.preparing) {
                            CircularProgressIndicator(
                                Modifier.size(17.dp),
                                strokeWidth = 2.dp,
                                color = accent,
                            )
                        } else {
                            Icon(
                                if (session.playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                contentDescription = playLabel,
                                tint = accent,
                                modifier = Modifier.size(24.dp),
                            )
                        }
                    }
                    IconButton(
                        onClick = onStop,
                        enabled = session.playing || session.preparing,
                        modifier = Modifier.size(30.dp),
                    ) {
                        Icon(
                            Icons.Filled.Stop,
                            contentDescription = stringResource(R.string.listen_stop),
                            tint = ink.copy(alpha = if (session.playing || session.preparing) 0.85f else 0.3f),
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    Box(
                        Modifier.width(1.dp).height(18.dp)
                            .background(ink.copy(alpha = 0.15f)),
                    )
                    IconButton(onClick = { onLine(-1) }, modifier = Modifier.size(30.dp)) {
                        Icon(
                            Icons.Filled.SkipPrevious,
                            contentDescription = stringResource(R.string.listen_previous_line),
                            tint = ink.copy(alpha = 0.8f),
                            modifier = Modifier.size(17.dp),
                        )
                    }
                    IconButton(onClick = { onLine(1) }, modifier = Modifier.size(30.dp)) {
                        Icon(
                            Icons.Filled.SkipNext,
                            contentDescription = stringResource(R.string.listen_next_line),
                            tint = ink.copy(alpha = 0.8f),
                            modifier = Modifier.size(17.dp),
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    TextButton(
                        onClick = { onPage(-1) },
                        contentPadding = PaddingValues(horizontal = 6.dp),
                        modifier = Modifier.heightIn(min = 30.dp),
                    ) {
                        Text(
                            stringResource(R.string.listen_previous_page),
                            color = ink.copy(alpha = 0.8f),
                            fontSize = 11.sp,
                        )
                    }
                    TextButton(
                        onClick = { onPage(1) },
                        contentPadding = PaddingValues(horizontal = 6.dp),
                        modifier = Modifier.heightIn(min = 30.dp),
                    ) {
                        Text(
                            stringResource(R.string.listen_next_page),
                            color = ink.copy(alpha = 0.8f),
                            fontSize = 11.sp,
                        )
                    }
                }
            }
            // Row 2 — voice, speed, and the finger.
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                VoiceChip(
                    label = stringResource(R.string.listen_voice_female),
                    description = stringResource(R.string.listen_voice_female_label),
                    selected = session.voiceIndex == 0,
                    onClick = { onVoice(0) },
                )
                VoiceChip(
                    label = stringResource(R.string.listen_voice_male),
                    description = stringResource(R.string.listen_voice_male_label),
                    selected = session.voiceIndex == 1,
                    onClick = { onVoice(1) },
                )
                Spacer(Modifier.weight(1f))
                NARRATION_SPEEDS.forEach { speed ->
                    val selected = kotlin.math.abs(session.speed - speed) < 0.01f
                    Surface(
                        onClick = { onSpeed(speed) },
                        shape = RoundedCornerShape(50),
                        color = if (selected) accent.copy(alpha = 0.18f) else Color.Transparent,
                        border = BorderStroke(
                            1.dp,
                            (if (selected) accent else ink).copy(alpha = if (selected) 0.7f else 0.20f),
                        ),
                        modifier = Modifier.heightIn(min = 24.dp),
                    ) {
                        Text(
                            if (speed == 1f) "1×" else "${speed}×",
                            color = if (selected) accent else ink.copy(alpha = 0.75f),
                            fontSize = 10.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                        )
                    }
                }
                val fingerLabel = stringResource(
                    if (session.showFinger) R.string.listen_hide_finger else R.string.listen_show_finger,
                )
                IconButton(onClick = onFinger, modifier = Modifier.size(30.dp)) {
                    Text(
                        if (session.showFinger) "👆" else "🖐",
                        fontSize = 15.sp,
                        modifier = Modifier.semantics { contentDescription = fingerLabel },
                    )
                }
            }
        }
    }
}

@Composable
private fun VoiceChip(label: String, description: String, selected: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(50),
        color = if (selected) scheme.primary.copy(alpha = 0.18f) else Color.Transparent,
        border = BorderStroke(
            1.dp,
            (if (selected) scheme.primary else scheme.onSurface).copy(alpha = if (selected) 0.7f else 0.20f),
        ),
        modifier = Modifier.heightIn(min = 24.dp).semantics { contentDescription = description },
    ) {
        Text(
            label,
            color = if (selected) scheme.primary else scheme.onSurface.copy(alpha = 0.75f),
            fontSize = 10.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
        )
    }
}
