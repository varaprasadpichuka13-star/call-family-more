package com.ammaclose.app.ui

import android.animation.ValueAnimator
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

internal const val RESPONSE = 160
internal const val TRAVEL = 220

// Compose scales finite animations itself. Timed illustrations and live drawing
// also need to stop their own clocks when Android disables animations.
internal val LocalMotion = compositionLocalOf { true }

@Composable
internal fun motionEnabled() = LocalMotion.current

@Composable
internal fun systemMotionEnabled(): Boolean {
    val scale = rememberCoroutineScope().coroutineContext[MotionDurationScale]
    return scale?.let { it.scaleFactor > 0f } ?: ValueAnimator.areAnimatorsEnabled()
}

// Replace interactive content immediately. Only the current controls can receive taps,
// own focus, sample the microphone or run screen-specific effects.
@Composable
internal fun Modifier.arrive(
    key: Any? = Unit, distance: Dp = 8.dp, horizontal: Boolean = false, initial: Boolean = true
): Modifier {
    if (!motionEnabled()) return this
    val progress = remember(key) { Animatable(0f) }
    // Nested content already enters with its screen. Animate subsequent changes only.
    val first = remember { progress }
    if (!initial && progress === first) return this
    LaunchedEffect(progress) { progress.animateTo(1f, tween(TRAVEL, easing = LinearOutSlowInEasing)) }
    return graphicsLayer {
        val left = 1f - progress.value
        alpha = 1f - (if (horizontal) .4f else .65f) * left
        if (horizontal) translationX = distance.toPx() * left else translationY = distance.toPx() * left
    }
}

@Composable
internal fun Modifier.pressFeedback(source: MutableInteractionSource): Modifier {
    val down by source.collectIsPressedAsState()
    val factor by animateFloatAsState(if (down) 0.96f else 1f,
        tween(if (down) 70 else RESPONSE), label = "Press")
    return graphicsLayer { scaleX = factor; scaleY = factor }
}

@Composable
internal fun SwitchTrack(checked: Boolean) {
    val position by animateFloatAsState(if (checked) 1f else 0f, tween(RESPONSE), label = "Switch thumb")
    val track by animateColorAsState(if (checked) Palette.primary else Palette.muted, tween(RESPONSE), label = "Switch track")
    Box(Modifier.size(44.dp,26.dp).background(track, CircleShape).padding(3.dp), Alignment.CenterStart) {
        Box(Modifier.offset { androidx.compose.ui.unit.IntOffset((18.dp.toPx() * position).toInt(), 0) }
            .size(20.dp).background(Color.White, CircleShape))
    }
}

@Composable
internal fun Busy() {
    if (motionEnabled()) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
    else Glyph("more", Palette.muted, 20.dp)
}
