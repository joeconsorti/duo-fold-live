package org.duofold.live

import android.graphics.Color as AndroidColor
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

internal fun ComponentActivity.enableDuoEdgeToEdge() {
    val transparent = SystemBarStyle.dark(AndroidColor.TRANSPARENT)
    enableEdgeToEdge(statusBarStyle = transparent, navigationBarStyle = transparent)
}

/** The two-panel signature from the original Duo Fold Live header. */
@Composable
internal fun DuoFoldMark(modifier: Modifier = Modifier.size(44.dp)) {
    val outline = Color(0xffb4c8ff)
    val fill = remember { Brush.linearGradient(listOf(Color(0xffa7dfd1), Color(0xffb4c8ff))) }
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val corner = CornerRadius(w * .08f)
        val panel = Size(w * .4f, h * .76f)
        drawRoundRect(outline, Offset(w * .05f, h * .12f), panel, corner, style = Stroke(w / 22f))
        drawRoundRect(fill, Offset(w * .55f, h * .12f), panel, corner)
    }
}

@Composable
internal fun DuoHomeHeader(content: @Composable ColumnScope.() -> Unit) {
    val background = remember { Brush.linearGradient(listOf(Color(0xff263d5b), Color(0xff252139))) }
    Column(
        Modifier.fillMaxWidth().background(background, RoundedCornerShape(32.dp)).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            Modifier.fillMaxWidth().padding(bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            DuoFoldMark()
            Text("MADE FOR THE FOLD", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
        }
        Text(
            "Duo Fold Live",
            modifier = Modifier.semantics { heading() },
            style = MaterialTheme.typography.headlineLarge,
            color = MaterialTheme.colorScheme.onSurface
        )
        Text("Make every fold feel fluid.", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        content()
    }
}
