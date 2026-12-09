package org.duofold.live

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.view.Surface

/** The angle-dependent darkening component of glass, over the panel's native content. */
internal fun drawFoldShade(canvas: Canvas, paint: Paint, width: Int, height: Int,
                           inner: Boolean, rotation: Int, progress: Float, intensity: Float): Boolean {
    if (!progress.isFinite() || !intensity.isFinite() ||
        (255 * DuoShadeCurve.alpha(progress, 1f, intensity)).toInt() == 0) return false
    val vertical = rotation == Surface.ROTATION_90 || rotation == Surface.ROTATION_270
    val reversed = rotation == Surface.ROTATION_90 || rotation == Surface.ROTATION_180
    val colors = IntArray(65) { index ->
        val axis = if (reversed) 1f - index / 64f else index / 64f
        val edge = if (inner) 1f - 2f * axis else axis
        Color.argb((255 * DuoShadeCurve.alpha(progress, edge, intensity)).toInt(), 0, 0, 0)
    }
    paint.shader = LinearGradient(0f, 0f, if (vertical) 0f else width.toFloat(),
        if (vertical) height.toFloat() else 0f, colors, null, Shader.TileMode.CLAMP)
    canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
    return true
}
