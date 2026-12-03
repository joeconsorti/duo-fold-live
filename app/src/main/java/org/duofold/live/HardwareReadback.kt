package org.duofold.live

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.Picture
import android.graphics.Rect

/** Reads a HARDWARE bitmap back at a reduced size.
 *
 * A full-size `hardware.copy(ARGB_8888)` runs on the app's single RenderThread (the same thread that
 * draws the fold animation) and, for a 2448x1848 capture, blocked it for ~115 ms in the
 * 2026-12-02 Perfetto trace (see docs/perfetto-duo-mode-jank-2026-12-02.md). Here the GPU first draws
 * the capture scaled down into a small HARDWARE bitmap, and only that small image is read back. */
internal object HardwareReadback {
 /** Returns a software ARGB_8888 copy of [hardware] scaled to [w]x[h]. Does not recycle [hardware]. */
 fun scaled(hardware: Bitmap, w: Int, h: Int): Bitmap {
  require(w > 0 && h > 0)
  if (w >= hardware.width && h >= hardware.height) {
   return hardware.copy(Bitmap.Config.ARGB_8888, false) ?: error("Hardware pixels unreadable")
  }
  val picture = Picture()
  val canvas = picture.beginRecording(w, h)
  try { canvas.drawBitmap(hardware, null, Rect(0, 0, w, h), Paint(Paint.FILTER_BITMAP_FLAG)) } finally { picture.endRecording() }
  val gpu = Bitmap.createBitmap(picture, w, h, Bitmap.Config.HARDWARE)
  try {
   return gpu.copy(Bitmap.Config.ARGB_8888, false) ?: error("Scaled hardware pixels unreadable")
  } finally { gpu.recycle() }
 }

 /** Size of [width]x[height] scaled by [scale], at least 1x1 (same rounding the callers use). */
 fun size(width: Int, height: Int, scale: Float) =
  Pair((width * scale).toInt().coerceAtLeast(1), (height * scale).toInt().coerceAtLeast(1))
}
