package com.ammaclose.app.ui

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import kotlin.math.sin

internal enum class Lesson(val title: String, val instructions: String) {
    SETUP("Turn on the floating mic",
        "Allow the microphone. On Home, turn on Voice Assistant and tap Floating Mic. In Accessibility, open Downloaded apps and review Sideby floating mic access."),
    DRAFT("Speak a message",
        "Tap a message box, then the mic above the keyboard. Speak and tap ✓. Review the sample draft. Only you can send it."),
    LISTEN("Listen to a message",
        "Copy a received Telugu message. In Settings → Voice Assistant, paste it in Telugu text and tap Listen."),
    CALL("Call family",
        "Add a family contact on Home. Tap Call, then start the call in Phone. When you return, confirm if you spoke."),
    JAR("Keep a special recording",
        "With Voice history on, finish a floating mic recording with ✓. Open Voice Jar and tap its heart to find it in Favourites.")
}

// Each illustration is a single finite timeline. Reading time in draw passes
// keeps the text, semantics and page layout out of frame-by-frame composition.
private class ExampleClock(val time: Animatable<Float, AnimationVector1D>) {
    fun part(start: Int, length: Int) = ((time.value - start) / length).coerceIn(0f, 1f)
    fun Modifier.tap(at: Int) = drawWithContent {
        drawContent()
        val t = part(at - 380, 480)
        if (t > 0f && t < 1f) {
            val focus = Offset(size.width - 14.dp.toPx(), size.height * .65f)
            drawCircle(Palette.raised, 8.dp.toPx(), focus)
            drawCircle(Palette.primary, 5.dp.toPx(), focus)
            drawCircle(Palette.primary, (9 + 16 * t).dp.toPx(), focus, 1f - t, style = Stroke(2.dp.toPx()))
        }
    }
}

@Composable
internal fun LessonCard(lesson: Lesson, language: String) {
    var replay by remember(lesson) { mutableIntStateOf(0) }
    val motion = motionEnabled()
    val clock = remember(lesson, replay, motion) { ExampleClock(Animatable(if (motion) 0f else 6000f)) }
    LaunchedEffect(clock) {
        if (motion) clock.time.animateTo(6000f, tween(6000, easing = LinearEasing))
    }
    Heading(lesson.title)
    Copy(lesson.instructions)
    if (lesson == Lesson.SETUP) Note("Floating mic requires Android 13 or newer.")
    if (lesson == Lesson.LISTEN) Note("Gateway mode only. This sends the pasted text to Sarvam. Preview simulates playback.")
    Row(full.heightIn(min = target), Arrangement.SpaceBetween, center) {
        Note("Example")
        if (motion) Link("Replay") { replay++ }
    }
    Box(full.clearAndSetSemantics { }.background(Palette.surface, modalShape)
        .padding(16.dp).heightIn(min = 184.dp), Alignment.Center) {
        with(clock) {
            val phase by remember(clock) { derivedStateOf {
                when {
                    time.value < 1250 -> 0
                    time.value < 2600 -> 1
                    time.value < 4100 -> 2
                    time.value < 4850 -> 3
                    else -> 4
                }
            } }
            Column(full, gap(2)) {
                when (lesson) {
                    Lesson.SETUP -> {
                        ExampleRow("wave", "Voice Assistant", Modifier.tap(1250)) { SwitchTrack(phase >= 1) }
                        ExampleRow("mic", "Floating Mic", Modifier.tap(2600)) { Glyph("next") }
                        Box(full.graphicsLayer { alpha = part(2600, TRAVEL) }) {
                            ExampleRow("settings", "Sideby floating mic", Modifier.tap(4100)) { SwitchTrack(phase >= 3) }
                        }
                    }
                    Lesson.DRAFT -> {
                        Box(full.heightIn(min = target), Alignment.CenterEnd) {
                            when (phase) {
                                0 -> Unit
                                1 -> ExampleButton("mic", "Speak", Modifier.tap(2600))
                                2 -> Row(Modifier.background(Palette.raised, CircleShape).padding(start = 12.dp),
                                    gap(2), center) {
                                    ActivityBars(Modifier.weight(1f, fill = false).width(104.dp))
                                    ExampleButton("check", "Finish", Modifier.tap(4100))
                                }
                                3 -> Busy()
                                else -> ExampleButton("check", "Review draft")
                            }
                        }
                        Box(full.background(Palette.raised, fieldShape).tap(1250).padding(12.dp)) {
                            DraftText(language)
                            if (phase < 4) Note("Message")
                        }
                        Keyboard()
                    }
                    Lesson.LISTEN -> {
                        ExampleRow("user", "అమ్మా, ఎలా ఉన్నావు?", Modifier.tap(1250)) {
                            Glyph(if (phase == 0) "more" else "check")
                        }
                        ExampleRow("paste", if (phase < 2) "Telugu text" else "అమ్మా, ఎలా ఉన్నావు?", Modifier.tap(2600))
                        Row(full, gap(3), center) {
                            ExampleButton("listen", "Listen", Modifier.tap(4100))
                            if (phase >= 3) ActivityBars(Modifier.weight(1f))
                        }
                    }
                    Lesson.CALL -> {
                        ExampleRow("user", "Amma")
                        ExampleButton("phone", "Call", Modifier.tap(1250))
                        Box(full.heightIn(min = 56.dp), Alignment.Center) {
                            when (phase) {
                                0 -> Unit
                                1, 2 -> ExampleButton("phone", "Phone · Call", Modifier.arrive().tap(4100))
                                else -> ExampleRow("check", "Did you speak with Amma?", Modifier.arrive())
                            }
                        }
                    }
                    Lesson.JAR -> {
                        if (phase == 0) ExampleButton("check", "Finish", Modifier.tap(1250))
                        else ExampleRow("jar", "Voice Jar", Modifier.arrive())
                        ExampleRow("play", "Birthday wishes") {
                            val fill by animateFloatAsState(if (phase >= 2) 1f else 0f, tween(RESPONSE), label = "Save")
                            Box(Modifier.tap(2600)) { Glyph("heart", fill = fill) }
                        }
                        Box(Modifier.graphicsLayer { alpha = part(2600, TRAVEL) }) {
                            ExampleButton(if (phase >= 3) "check" else "heart", "Favourites", Modifier.tap(4100))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ExampleClock.DraftText(language: String) {
    val sample = if (language == "te") "అమ్మా, రాత్రి ఫోన్ చేస్తాను." else "Amma, I’ll call tonight."
    // Reveal complete words, including their vowel marks, without reflowing the field.
    val end by remember(this, sample) {
        val stops = sample.indices.filter { sample[it] == ' ' } + sample.length
        derivedStateOf {
            if (time.value < 4850) 0 else stops[(part(4850, 700) * stops.lastIndex).toInt()]
        }
    }
    Text(buildAnnotatedString {
        append(sample.substring(0, end))
        withStyle(SpanStyle(color = Color.Transparent)) { append(sample.substring(end)) }
    }, style = type(16, 24, face = if (language == "te") telugu else sans))
}

@Composable
private fun ExampleRow(icon: String, label: String, modifier: Modifier = Modifier, end: @Composable () -> Unit = {}) {
    Row(full.background(Palette.raised, fieldShape).then(modifier).heightIn(min = target)
        .padding(horizontal = 10.dp, vertical = 6.dp), gap(2), center) {
        Glyph(icon, side = 20.dp)
        Text(label, Modifier.weight(1f), style = appTypography.labelLarge)
        end()
    }
}

@Composable
private fun ExampleButton(icon: String, label: String, modifier: Modifier = Modifier) {
    Row(modifier.background(Palette.primary, CircleShape).heightIn(min = target)
        .padding(horizontal = 16.dp, vertical = 6.dp), gap(2), center) {
        Glyph(icon, Color.White, 20.dp)
        Text(label, color = Color.White, style = appTypography.labelLarge)
    }
}

@Composable
private fun ExampleClock.Keyboard() {
    Box(full.height(72.dp).clipToBounds()) {
        Canvas(Modifier.fillMaxSize().graphicsLayer {
            translationY = size.height * (1f - LinearOutSlowInEasing.transform(part(1250, 260)))
        }.background(Palette.border, fieldShape).padding(5.dp)) {
            val unit = size.width / 10
            val row = size.height / 4
            val inset = 1.5.dp.toPx()
            for (r in 0..3) {
                val count = if (r == 3) 1 else 10 - r
                val w = if (r == 3) unit * 5 else unit
                for (i in 0 until count) {
                    drawRoundRect(Palette.raised, Offset((size.width - count*w)/2 + i*w + inset, r*row + inset),
                        Size(w - 2*inset, row - 2*inset), CornerRadius(3.dp.toPx()))
                }
            }
        }
    }
}

@Composable
private fun ExampleClock.ActivityBars(modifier: Modifier) {
    Canvas(modifier.height(36.dp)) {
        val step = size.width / 17
        for (i in 0..16) {
            val h = size.height * (.09f + .33f * sin(i * 1.9f + time.value / 165f).let { it * it })
            val x = (i + .5f) * step
            drawLine(Palette.primary, Offset(x, center.y - h), Offset(x, center.y + h),
                2.dp.toPx(), StrokeCap.Round)
        }
    }
}
