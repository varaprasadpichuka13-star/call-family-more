@file:OptIn(androidx.compose.ui.text.ExperimentalTextApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)
package com.ammaclose.app.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import androidx.core.graphics.PathParser
import com.ammaclose.app.R
import kotlinx.coroutines.delay
import org.json.JSONObject

object Palette {
    val background = Color(0xFFFCFCFC)
    val surface = Color(0xFFF5F5F5)
    val raised = Color.White
    val primary = Color(0xFF2A2C33)
    val onPrimary = Color.White
    val text = Color(0xFF1F1F1F)
    val secondary = Color(0xFF3D3D3D)
    val muted = Color(0xFF666666)
    val border = Color(0xFFE6E6E6)
    val subtle = Color(0xFFF0F0F0)
    val accent = Color(0xFFC4733D)
    val link = Color(0xFF3333CC)
    val danger = Color(0xFFA21913)
}
val gutter = 20.dp
val target = 48.dp
val fieldShape = RoundedCornerShape(12.dp)
val modalShape = RoundedCornerShape(20.dp)
val full = Modifier.fillMaxWidth()
val center = Alignment.CenterVertically
fun gap(units: Int) = Arrangement.spacedBy((4 * units).dp)
private fun family(id: Int) = FontFamily(
    Font(id, FontWeight.Normal, variationSettings = FontVariation.Settings(FontVariation.weight(400))),
    Font(id, FontWeight.Medium, variationSettings = FontVariation.Settings(FontVariation.weight(500)))
)
val sans = family(R.font.dmsans)
val display = family(R.font.lora)
val telugu = family(R.font.notosanstelugu)
fun type(size: Int, line: Int, medium: Boolean = false, face: FontFamily = sans) =
    TextStyle(fontFamily = face, fontSize = size.sp, lineHeight = line.sp,
        fontWeight = if (medium) FontWeight.Medium else FontWeight.Normal)
val appTypography = Typography(
    headlineMedium = type(28,36,true,display).copy(letterSpacing=(-0.56).sp),
    headlineSmall = type(24,32,true,display),
    titleLarge = type(20,28,true,display),
    titleMedium = type(16,24,true),
    bodyLarge = type(16,24),
    bodyMedium = type(14,20),
    labelLarge = type(15,22,true),
    labelSmall = type(12,18,true)
)
private val LocalIcons = staticCompositionLocalOf<JSONObject> { error("Missing theme") }
@Composable fun AmmaTheme(content: @Composable () -> Unit) {
    val resources = LocalContext.current.resources
    val icons = remember { JSONObject(resources.openRawResource(R.raw.icons).bufferedReader().use { it.readText() }) }
    CompositionLocalProvider(LocalIcons provides icons, LocalContentColor provides Palette.text) {
        MaterialTheme(colorScheme = lightColorScheme(primary = Palette.primary, onPrimary = Palette.onPrimary,
            background = Palette.background, onBackground = Palette.text, surface = Palette.raised,
            surfaceContainerHigh = Palette.raised, onSurface = Palette.text, onSurfaceVariant = Palette.secondary,
            surfaceTint = Color.Transparent, outline = Palette.border, error = Palette.danger),
            shapes = Shapes(extraLarge = modalShape), typography = appTypography, content = content)
    }
}
@Composable fun Glyph(name: String, tint: Color = LocalContentColor.current, side: Dp = 24.dp) {
    val icons = LocalIcons.current
    val path = remember(name) { PathParser.createPathFromPathData(icons.getString(name))!!.asComposePath() }
    Canvas(Modifier.size(side)) {
        scale(size.width / 24f, pivot = Offset.Zero) {
            drawPath(path, tint, style = Stroke(if (name == "more") 3f else 1.75f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}
@Composable fun Heading(text: String, action: @Composable () -> Unit = {}) {
    Row(full.heightIn(min = target), verticalAlignment = center) {
        Text(text, Modifier.weight(1f).semantics { heading() }, style = appTypography.headlineMedium)
        action()
    }
}
@Composable fun Note(text: String) = Text(text, style = appTypography.bodyMedium, color = Palette.muted)
@Composable fun Copy(text: String) = Text(text, style = appTypography.bodyLarge, color = Palette.secondary)
@Composable fun Action(text: String, onClick: () -> Unit, modifier: Modifier = full, secondary: Boolean = false,
                       enabled: Boolean = true, icon: String? = null) {
    Button(onClick, modifier.heightIn(min = target), enabled, shape = CircleShape,
        colors = ButtonDefaults.buttonColors(if (secondary) Palette.surface else Palette.primary,
            if (secondary) Palette.text else Palette.onPrimary, Palette.subtle, Palette.muted),
        contentPadding = PaddingValues(12.dp,8.dp)) {
        if (icon != null) { Glyph(icon, side = 20.dp); Spacer(Modifier.width(8.dp)) }
        Text(text, textAlign = TextAlign.Center)
    }
}
@Composable fun Link(label: String, click: () -> Unit) {
    TextButton(click, Modifier.heightIn(min = target), colors = ButtonDefaults.textButtonColors(contentColor = Palette.link)) { Text(label) }
}
@Composable fun Round(icon: String, label: String, click: () -> Unit, dark: Boolean = false, size: Dp = target) {
    Box(Modifier.size(size).clip(CircleShape).background(if (dark) Palette.primary else Palette.surface)
        .clickable(role = Role.Button, onClick = click).semantics { contentDescription = label }, Alignment.Center) {
        Glyph(icon, if (dark) Color.White else Palette.text, if (size > target) 32.dp else 24.dp)
    }
}
@Composable fun PairActions(content: @Composable RowScope.() -> Unit) {
    Row(full, horizontalArrangement = gap(3), content = content)
}
@Composable fun TextEntry(value: String, onChange: (String) -> Unit, label: String, minLines: Int = 1) {
    Column(verticalArrangement = gap(1)) {
        Note(label)
        var focused by remember { mutableStateOf(false) }
        androidx.compose.foundation.text.BasicTextField(value, onChange,
            full.onFocusChanged { focused = it.isFocused }.semantics { contentDescription = label }.background(Palette.raised,fieldShape)
                .border(1.dp, if (focused) Palette.link else Palette.border,fieldShape)
                .heightIn(min = target).padding(12.dp),
            textStyle = type(16,24,face = if (value.any { it in '\u0C00'..'\u0C7F' }) telugu else sans).copy(color = Palette.text),
            singleLine = minLines == 1, minLines = minLines, cursorBrush = SolidColor(Palette.link))
    }
}
@Composable fun Item(icon: String, label: String, detail: String = "", danger: Boolean = false,
                     checked: Boolean? = null, selected: Boolean? = null, click: () -> Unit) {
    val touch = when {
        checked != null -> full.toggleable(checked,role = Role.Switch) { click() }
        selected != null -> full.semantics { this.selected = selected }.clickable(role = Role.RadioButton,onClick = click)
        else -> full.clickable(role = Role.Button, onClick = click)
    }
    val color = if (danger) Palette.danger else Palette.text
    Row(touch.heightIn(min = 60.dp).padding(vertical = 8.dp), gap(3),center) {
        if (icon.isNotEmpty()) Glyph(icon, color)
        Column(Modifier.weight(1f)) {
            Text(label, color = color, style = type(16,24,true,if (label == "తెలుగు") telugu else sans))
            if (detail.isNotEmpty()) Note(detail)
        }
        when {
            checked != null -> Box(Modifier.size(44.dp,26.dp).background(if (checked) Palette.primary else Palette.muted,CircleShape).padding(3.dp),
                if (checked) Alignment.CenterEnd else Alignment.CenterStart) { Box(Modifier.size(20.dp).background(Color.White,CircleShape)) }
            selected == true -> Glyph("check",Palette.link)
            selected == null && !danger -> Glyph("next",Palette.muted,20.dp)
        }
    }
    HorizontalDivider(color = Palette.subtle)
}
@Composable fun Sheet(title: String, close: () -> Unit, body: @Composable ColumnScope.() -> Unit) {
    ModalBottomSheet(onDismissRequest = close, containerColor = Palette.raised, shape = RoundedCornerShape(topStart=20.dp,topEnd=20.dp),
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(full.verticalScroll(rememberScrollState()).padding(horizontal = gutter).padding(bottom = 24.dp), gap(3)) {
            Text(title, style = appTypography.titleLarge)
            body()
        }
    }
}
@Composable fun Wave(live: Boolean = false, peak: () -> Int = { 0 }, width: Dp = 176.dp) {
    var samples by remember(live) { mutableStateOf(List(37) { 0f }) }
    LaunchedEffect(live) {
        while (live) {
            samples = samples.drop(1) + kotlin.math.sqrt(peak().coerceIn(0,32767)/32767f)
            delay(65)
        }
    }
    Canvas(Modifier.width(width).height(48.dp)) {
        samples.forEachIndexed { i, value ->
            val x = (i + 0.5f) * size.width / samples.size
            val level = if (live) value else (1f - kotlin.math.abs(i-18)/19f) * (0.22f + (i*7%13)/16f)
            val h = size.height * (0.045f + level * 0.4f)
            drawLine(if (live) Palette.accent else Palette.primary, Offset(x,size.height/2-h),Offset(x,size.height/2+h),2.dp.toPx(), StrokeCap.Round)
        }
    }
}
@Composable fun Recording(peak: () -> Int, cancel: () -> Unit, finish: () -> Unit) {
    Column(full, gap(2), Alignment.CenterHorizontally) {
        Note("Recording")
        Row(Modifier.widthIn(max = 280.dp).fillMaxWidth(), Arrangement.SpaceBetween,center) {
            Round("cancel","Cancel recording",cancel)
            Box(Modifier.weight(1f), Alignment.Center) { Wave(true,peak,140.dp) }
            Round("check","Finish recording",finish,true)
        }
    }
}
