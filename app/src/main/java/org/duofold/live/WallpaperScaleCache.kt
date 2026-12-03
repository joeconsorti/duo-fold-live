package org.duofold.live

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect

/** The user's wallpaper crop, already scaled to the composed capture size, kept between folds.
 *
 * HomeFrames/WorkspaceFrames used to scale the full-resolution wallpaper photo in software on every
 * fold, on the critical path before the first animation frame (build step 64-92 ms in the
 * 2026-12-02 timeline; 27-32 ms with a cache hit). The result only changes when the wallpaper
 * bitmap, its crop or the target size change, so it is computed once and reused; drawing it at 1:1
 * gives the same pixels. Two entries: the cover and the inner panel need different sizes and a
 * fold alternates between them (a single entry missed every other capture).
 *
 * Not thread-safe by design: each capture worker owns its own instance (single-thread executors). */
internal class WallpaperScaleCache {
 private class Entry(val key: String, val bitmap: Bitmap)
 private val entries = ArrayDeque<Entry>() // most recently used first, at most MAX
 var lastHit = false; private set

 fun get(wallpaper: Bitmap, crop: Rect, w: Int, h: Int): Bitmap {
  val k = "${System.identityHashCode(wallpaper)}:${wallpaper.generationId}:${crop.flattenToString()}:${w}x$h"
  val found = entries.firstOrNull { it.key == k && !it.bitmap.isRecycled }
  if (found != null) {
   entries.remove(found); entries.addFirst(found)
   lastHit = true; return found.bitmap
  }
  lastHit = false
  val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
  Canvas(out).drawBitmap(wallpaper, crop, Rect(0, 0, w, h), Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
  entries.addFirst(Entry(k, out))
  // Evicted entries are private to this worker and never handed out beyond a single draw call.
  while (entries.size > MAX) entries.removeLast().bitmap.recycle()
  return out
 }

 private companion object { const val MAX = 2 }
}
