package org.duofold.live

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.min

@Composable
internal fun SetupScreen(
    route: SetupRoute,
    repair: Boolean,
    title: String,
    description: String,
    notice: String,
    action: String,
    secondary: String?,
    enabled: Boolean,
    onAction: () -> Unit,
    onSecondary: () -> Unit,
    options: @Composable () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val background = remember {
        Brush.verticalGradient(listOf(Color(0xff182638), Color(0xff101824), Color(0xff0b0e14)))
    }
    BoxWithConstraints(
        Modifier.fillMaxSize().background(background).safeDrawingPadding(),
        contentAlignment = Alignment.Center
    ) {
        val wide = maxWidth >= 660.dp && maxHeight >= 320.dp
        val compact = maxHeight < 520.dp || LocalDensity.current.fontScale > 1.4f
        val groupActions = wide || compact
        val illustrationHeight = if (maxHeight > 670.dp) 160.dp else 112.dp
        val gap = if (compact) 12.dp else 24.dp
        Column(
            Modifier.widthIn(max = if (wide) 900.dp else 536.dp).fillMaxSize()
                .padding(horizontal = if (wide) 36.dp else 24.dp, vertical = if (compact) 12.dp else 20.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                DuoFoldMark(Modifier.size(32.dp))
                Text("Duo Fold Live", style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold, color = colors.onBackground)
                Spacer(Modifier.weight(1f))
                Text(if (repair) "Repair" else "Setup", style = MaterialTheme.typography.labelLarge, color = colors.onSurfaceVariant)
            }
            Spacer(Modifier.height(gap))
            Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(if (wide) 36.dp else 0.dp),
                verticalAlignment = Alignment.CenterVertically) {
                if (wide) FoldIllustration(Modifier.weight(.9f).fillMaxHeight().heightIn(max = 350.dp))
                Column(Modifier.weight(1f).fillMaxHeight()) {
                    val scroll = rememberScrollState()
                    Column(
                        Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll),
                        verticalArrangement = Arrangement.spacedBy(12.dp, if (wide) Alignment.CenterVertically else Alignment.Top)
                    ) {
                        StepProgress(route)
                        if (!wide && !compact) {
                            FoldIllustration(Modifier.fillMaxWidth().height(illustrationHeight))
                        }
                        Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineLarge,
                            color = colors.onBackground)
                        Text(description, style = MaterialTheme.typography.bodyLarge, color = colors.onSurfaceVariant)
                        options()
                        if (notice.isNotEmpty()) Text(notice, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                            style = MaterialTheme.typography.bodyMedium, color = colors.tertiary)
                        if (groupActions) Box(Modifier.padding(top = if (wide) 8.dp else 0.dp)) {
                            SetupActions(action, secondary, enabled, onAction, onSecondary)
                        }
                    }
                    if (!groupActions) {
                        Spacer(Modifier.height(12.dp))
                        SetupActions(action, secondary, enabled, onAction, onSecondary)
                    }
                }
            }
        }
    }
}

@Composable
private fun StepProgress(route: SetupRoute) {
    val colors = MaterialTheme.colorScheme
    val total = SetupRoute.entries.size
    val index = route.ordinal + 1
    val style = MaterialTheme.typography.labelMedium
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(route.section, style = style, color = colors.secondary)
            Text("Step $index of $total", style = style, color = colors.onSurfaceVariant)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            repeat(total) { i ->
                Spacer(Modifier.weight(1f).height(3.dp)
                    .background(if (i < index) colors.secondary else colors.outlineVariant, RoundedCornerShape(2.dp)))
            }
        }
    }
}

@Composable
private fun SetupActions(action: String, secondary: String?, enabled: Boolean, onAction: () -> Unit, onSecondary: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Button(
            onClick = onAction, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp),
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(containerColor = colors.secondary, contentColor = colors.onSecondary)
        ) { Text(action, fontWeight = FontWeight.SemiBold, fontSize = 16.sp) }
        if (secondary != null) TextButton(onClick = onSecondary, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(secondary, color = colors.primary)
        }
    }
}

/** A single landscape runs across both faces of the open display. All artwork is static. */
@Composable
private fun FoldIllustration(modifier: Modifier) {
    Spacer(modifier.drawWithCache {
        val scale = min(size.width / 260f, size.height / 140f)
        val x = (size.width - 260f * scale) * .5f
        val y = (size.height - 140f * scale) * .5f
        val left = Path().apply {
            moveTo(28f, 27f)
            quadraticTo(28f, 21f, 35f, 22f)
            lineTo(124f, 35f)
            lineTo(124f, 123f)
            lineTo(34f, 104f)
            quadraticTo(28f, 103f, 28f, 97f)
            close()
        }
        val right = Path().apply {
            moveTo(129f, 35f)
            lineTo(225f, 15f)
            quadraticTo(232f, 13f, 232f, 21f)
            lineTo(232f, 95f)
            quadraticTo(232f, 101f, 226f, 103f)
            lineTo(129f, 123f)
            close()
        }
        val near = Path().apply {
            moveTo(20f, 86f)
            cubicTo(56f, 42f, 82f, 54f, 126f, 91f)
            cubicTo(158f, 116f, 176f, 65f, 248f, 57f)
            lineTo(248f, 153f); lineTo(20f, 153f); close()
        }
        val far = Path().apply {
            moveTo(20f, 66f)
            cubicTo(60f, 34f, 91f, 39f, 125f, 72f)
            cubicTo(156f, 99f, 188f, 49f, 248f, 42f)
            lineTo(248f, 153f); lineTo(20f, 153f); close()
        }
        val leftSky = Brush.linearGradient(listOf(Color(0xff49597c), Color(0xff1d3247)), Offset(32f, 26f), Offset(114f, 110f))
        val rightSky = Brush.linearGradient(listOf(Color(0xff586b82), Color(0xff284254)), Offset(214f, 14f), Offset(140f, 114f))
        val ridge = Brush.horizontalGradient(listOf(Color(0xffb4c8ff), Color(0xff87a7c7), Color(0xffb3e5d7)), 26f, 235f)
        val foreground = Brush.verticalGradient(listOf(Color(0xff597d94), Color(0xff213748)), 56f, 125f)
        onDrawBehind {
            withTransform({ translate(x, y); scale(scale, scale, Offset.Zero) }) {
                drawPath(left, leftSky); drawPath(right, rightSky)
                for (face in listOf(left, right)) clipPath(face) {
                    drawPath(far, ridge)
                    drawPath(near, foreground)
                }
                drawPath(left, Color(0xff8da1be), style = Stroke(1.5f))
                drawPath(right, Color(0xffa9c9ce), style = Stroke(1.5f))
                drawLine(Color(0xff69879a), Offset(126.5f, 36f), Offset(126.5f, 122f), strokeWidth = 1.2f)
            }
        }
    })
}
