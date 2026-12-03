package org.duofold.live

import android.animation.ValueAnimator
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.Button
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

/** Test bench for the glass shader: it runs the real DuoGlassShader on a screenshot, with a slider for the fold. */
class GlassLabActivity : Activity() {
 private lateinit var lab: GlassLabView
 private var animator: ValueAnimator? = null
 private lateinit var foldBar: SeekBar
 private val bars = ArrayList<SeekBar>()
 // Per-screen values: fold, Liquid Glass width %, blur %, intensity (strength) %, corner radius %. Index 0 = external, 1 = inner.
 private val cfg = arrayOf(intArrayOf(50, 100, 75, 50, 0), intArrayOf(100, 100, 75, 50, 0))
 private var current = 0

 override fun onCreate(savedInstanceState: Bundle?) {
  super.onCreate(savedInstanceState)
  lab = GlassLabView(this)
  val d = resources.displayMetrics.density
  fun dp(v: Int) = (v * d).toInt()
  // Same palette as the Duo Fold Live screens (DuoTheme).
  val surface = Color.parseColor("#151A24")
  val primary = Color.parseColor("#B4C8FF")
  val onPrimary = Color.parseColor("#14274B")
  val onSurface = Color.parseColor("#F1F3FA")
  val muted = Color.parseColor("#B5BFD1")
  val outline = Color.parseColor("#2E384A")
  val track = Color.parseColor("#252D3B")
  fun cardBackground(radius: Int) = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(Color.parseColor("#253C52"), Color.parseColor("#302B49"))).apply { cornerRadius = dp(radius).toFloat() }
  fun styled(b: Button, primaryButton: Boolean): Button {
   b.isAllCaps = false
   b.stateListAnimator = null
   b.textSize = 15f
   b.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
   b.minHeight = dp(52)
   b.setTextColor(if (primaryButton) onPrimary else onSurface)
   b.background = if (primaryButton) GradientDrawable().apply { setColor(primary); cornerRadius = dp(20).toFloat() } else cardBackground(20)
   return b
  }
  val root = LinearLayout(this).apply {
   orientation = LinearLayout.VERTICAL
   setBackgroundColor(surface)
   fitsSystemWindows = true
  }
  // The preview sits in a rounded card like the sections of the main screen.
  lab.outlineProvider = object : ViewOutlineProvider() {
   override fun getOutline(view: View, outline: Outline) { outline.setRoundRect(0, 0, view.width, view.height, dp(28).toFloat()) }
  }
  lab.clipToOutline = true
  lab.setBackgroundColor(Color.parseColor("#0B0E14"))
  root.addView(lab, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f).apply { setMargins(dp(16), dp(12), dp(16), dp(12)) })
  val panel = LinearLayout(this).apply {
   orientation = LinearLayout.VERTICAL
   setPadding(dp(20), dp(18), dp(20), dp(18))
   background = GradientDrawable().apply { setColor(surface); cornerRadius = dp(28).toFloat(); setStroke(dp(1), outline) }
  }
  val heading = TextView(this).apply {
   text = "Glass Lab"
   setTextColor(onSurface)
   textSize = 21f
   typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
  }
  panel.addView(heading)

  fun slider(label: String, max: Int, start: Int, minValue: Int = 0, onChange: (Int) -> Unit): SeekBar {
   val title = TextView(this)
   title.setTextColor(muted)
   title.textSize = 14f
   title.text = "$label: $start"
   title.setPadding(0, dp(12), 0, 0)
   val bar = SeekBar(this)
   bar.max = max
   bar.min = minValue
   bar.progress = start
   bar.progressTintList = ColorStateList.valueOf(primary)
   bar.thumbTintList = ColorStateList.valueOf(primary)
   bar.progressBackgroundTintList = ColorStateList.valueOf(track)
   bar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
    override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
     title.text = "$label: $progress"
     onChange(progress)
    }
    override fun onStartTrackingTouch(seekBar: SeekBar) {}
    override fun onStopTrackingTouch(seekBar: SeekBar) {}
   })
   panel.addView(title)
   panel.addView(bar)
   bars.add(bar)
   return bar
  }

  foldBar = slider("Fold (open/close)", 100, 50, 1) { lab.fold = it / 100f; lab.invalidate() }
  // Liquid Glass = width of the glass border (lg_bevel, 100% = default). On/off lives in the main screen.
  slider(getString(R.string.glass_lab_width), 200, 100, 50) { lab.bevel = widthBevel(it); lab.invalidate() }
  slider("Blur %", 300, 75) { lab.blur = it / 100f; lab.invalidate() }
  // Intensity = how strongly the border bends the picture (lg_strength, 50% = default).
  slider(getString(R.string.glass_lab_intensity), 100, 50) { lab.strength = intensityStrength(it); lab.invalidate() }
  // Rounds both the Liquid Glass corners and the corners of the moving window.
  slider(getString(R.string.glass_lab_corner), 100, 0) { lab.corner = it / 100f; lab.invalidate() }

  val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
  val innerSwitch = Switch(this).apply {
   text = "External / Inner"
   setTextColor(onSurface)
   textSize = 15f
   thumbTintList = ColorStateList(states, intArrayOf(primary, Color.parseColor("#778399")))
   trackTintList = ColorStateList(states, intArrayOf(Color.parseColor("#253858"), track))
   setPadding(0, dp(14), 0, dp(6))
   setOnCheckedChangeListener { _, checked ->
    for (i in cfg[current].indices) cfg[current][i] = bars[i].progress
    current = if (checked) 1 else 0
    lab.setScreen(checked)
    for (i in cfg[current].indices) bars[i].progress = cfg[current][i]
    lab.invalidate()
   }
  }
  panel.addView(innerSwitch)
  val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
  val play = styled(Button(this).apply { text = "Animate" }, false)
  play.setOnClickListener {
   if (animator?.isRunning == true) { animator?.cancel(); return@setOnClickListener }
   animator = ValueAnimator.ofInt(1, 100).apply {
    duration = 2500
    repeatCount = ValueAnimator.INFINITE
    repeatMode = ValueAnimator.REVERSE
    addUpdateListener { foldBar.progress = it.animatedValue as Int }
    start()
   }
  }
  val load = styled(Button(this).apply { text = "Load" }, false)
  load.setOnClickListener {
   startActivityForResult(Intent(Intent.ACTION_GET_CONTENT).setType("image/*"), 1)
  }
  row.addView(play, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(6) })
  row.addView(load, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = dp(6) })
  panel.addView(row)
  val apply = styled(Button(this).apply { text = "Apply to app" }, true)
  apply.setOnClickListener {
   val widthPct = bars[1].progress
   val blurPct = bars[2].progress
   val intensityPct = bars[3].progress
   // liquid_glass (on/off) is not touched here: it is the switch in the main screen.
   getSharedPreferences("standalone", 0).edit()
    .putFloat("blur_strength", blurPct / 100f)
    .putFloat("lg_bevel", widthBevel(widthPct))
    .putFloat("lg_strength", intensityStrength(intensityPct))
    .putFloat("lg_corner", bars[4].progress / 100f)
    .commit()
   StandaloneService.instance?.restart()
   Toast.makeText(this, getString(R.string.glass_lab_applied, widthPct, intensityPct, blurPct), Toast.LENGTH_LONG).show()
   startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
   finish()
  }
  panel.addView(apply, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10) })
  root.addView(panel, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { setMargins(dp(16), 0, dp(16), dp(12)) })
  setContentView(root)
 }

 @Deprecated("Deprecated in Java")
 override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
  super.onActivityResult(requestCode, resultCode, data)
  val uri = data?.data ?: return
  if (requestCode != 1 || resultCode != RESULT_OK) return
  try {
   contentResolver.openInputStream(uri)?.use { stream ->
    BitmapFactory.decodeStream(stream)?.let { lab.setSource(it) }
   }
  } catch (e: Exception) {
   // keep the previous picture
  }
 }

 override fun onDestroy() {
  animator?.cancel()
  super.onDestroy()
 }

 // Same limits the renderer applies (DuoGlass: strength 0..2, bevel 0.5..2).
 private fun intensityStrength(pct: Int) = (pct / 50f).coerceIn(0f, 2f)
 private fun widthBevel(pct: Int) = (pct / 100f).coerceIn(.5f, 2f)
}

class GlassLabView(context: Context) : View(context) {
 var inner = false
 var fold = 0.5f
 var liquid = 1f
 var bevel = 1f
 var strength = 1f
 var corner = 0f
 var blur = 0.75f
 var glass = 0.5f
 private var source: Bitmap = demoPicture(false)

 /** Switches between the external and the inner screen: picture and animation parameters. */
 fun setScreen(innerScreen: Boolean) {
  inner = innerScreen
  setSource(demoPicture(innerScreen))
 }
 private var shader: RuntimeShader? = null
 private var base: Bitmap? = null
 private var preparedWidth = 0
 private var preparedHeight = 0
 private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

 fun setSource(bitmap: Bitmap) {
  source = bitmap
  shader = null
  invalidate()
 }

 override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
  shader = null
 }

 /** Crops the picture to the view, then builds the same mip chain the app uses. */
 private fun prepare(w: Int, h: Int) {
  val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
  val canvas = Canvas(out)
  val scale = maxOf(w / source.width.toFloat(), h / source.height.toFloat())
  val dw = source.width * scale
  val dh = source.height * scale
  canvas.drawBitmap(source, null, RectF((w - dw) / 2f, (h - dh) / 2f, (w + dw) / 2f, (h + dh) / 2f), Paint(Paint.FILTER_BITMAP_FLAG))
  val sh = RuntimeShader(DuoGlassShader.source)
  sh.setInputShader("content", BitmapShader(out, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { setFilterMode(BitmapShader.FILTER_MODE_LINEAR) })
  var level = out
  for (i in 1..7) {
   level = Bitmap.createScaledBitmap(level, maxOf(1, level.width / 2), maxOf(1, level.height / 2), true)
   val map = BitmapShader(level, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
   map.setFilterMode(BitmapShader.FILTER_MODE_LINEAR)
   map.setLocalMatrix(Matrix().apply { setScale(out.width.toFloat() / level.width, out.height.toFloat() / level.height) })
   sh.setInputShader("mip$i", map)
  }
  shader = sh
  base = out
  preparedWidth = w
  preparedHeight = h
 }

 override fun onDraw(canvas: Canvas) {
  if (width <= 0 || height <= 0) return
  // Fit the whole screenshot inside the view (keeps its aspect ratio, no cropping).
  val fit = minOf(width / source.width.toFloat(), height / source.height.toFloat())
  val w = maxOf(1, (source.width * fit).toInt())
  val h = maxOf(1, (source.height * fit).toInt())
  canvas.translate((width - w) / 2f, (height - h) / 2f)
  if (shader == null || preparedWidth != w || preparedHeight != h) prepare(w, h)
  val sh = shader ?: return
  // Same values the app uses for the cover and for the inner screen.
  sh.setFloatUniform("lightBlur", 0f)
  sh.setFloatUniform("aaStrength", 0.35f)
  sh.setFloatUniform("blurStrength", blur)
  sh.setFloatUniform("earlyStretch", if (inner) 0.9f else 2.7f)
  sh.setFloatUniform("endStretch", if (inner) 0.6f else 1.25f)
  sh.setFloatUniform("verticalCompression", if (inner) 0.4f else 0.9f)
  sh.setFloatUniform("liquid", liquid)
  sh.setFloatUniform("lgBevel", bevel)
  sh.setFloatUniform("lgStrength", strength)
  sh.setFloatUniform("lgCorner", corner)
  sh.setFloatUniform("startupEasing", 1f)
  sh.setFloatUniform("windowReveal", 1f)
  sh.setFloatUniform("fillCoverHinge", 0f)
  sh.setFloatUniform("appPreview", 0f)
  sh.setFloatUniform("reflectedCover", 0f)
  sh.setFloatUniform("seamOffset", 0.07f)
  sh.setFloatUniform("opaqueContent", 0f)
  sh.setFloatUniform("texSize", w.toFloat(), h.toFloat())
  sh.setFloatUniform("origin", 0f, 0f)
  sh.setFloatUniform("sampleScale", 1f, 1f)
  sh.setFloatUniform("motionOffset", 0f, 0f)
  sh.setFloatUniform("sampleOffset", 0f, 0f)
  sh.setFloatUniform("extent", w.toFloat(), h.toFloat())
  sh.setFloatUniform("progress", fold)
  sh.setFloatUniform("intensity", glass)
  val radians = if (inner) fold * (Math.PI.toFloat() / 2f) else Math.PI.toFloat() - fold * 90f * (Math.PI.toFloat() / 180f)
  sh.setFloatUniform("foldRadians", radians)
  sh.setFloatUniform("inner", if (inner) 1f else 0f)
  sh.setFloatUniform("fallback", 0f)
  sh.setFloatUniform("horizontal", 0f)
  sh.setFloatUniform("reverse", 0f)
  // The half that stays still is not drawn by the shader: show it flat and sharp underneath.
  base?.let { b ->
   canvas.save()
   canvas.clipRect(w / 2f, 0f, w.toFloat(), h.toFloat())
   canvas.drawBitmap(b, 0f, 0f, null)
   canvas.restore()
  }
  paint.shader = sh
  canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), paint)
 }

 /** A stylised home screen: portrait for the external screen, landscape for the inner one. */
 private fun demoPicture(innerScreen: Boolean): Bitmap {
  val w = if (innerScreen) 2400 else 1080
  val h = if (innerScreen) 1800 else 2400
  val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
  val c = Canvas(bmp)
  val p = Paint(Paint.ANTI_ALIAS_FLAG)
  p.shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), intArrayOf(Color.rgb(70, 190, 190), Color.rgb(230, 90, 70), Color.rgb(90, 60, 170)), null, Shader.TileMode.CLAMP)
  c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
  p.shader = null
  val colors = intArrayOf(Color.rgb(40, 40, 46), Color.rgb(250, 250, 250), Color.rgb(60, 200, 90), Color.rgb(240, 200, 40), Color.rgb(60, 110, 240), Color.rgb(230, 60, 60))
  val label = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = if (innerScreen) 44f else 34f; textAlign = Paint.Align.CENTER }
  val cols = if (innerScreen) 7 else 4
  val rows = if (innerScreen) 4 else 6
  val cellW = w / cols.toFloat()
  val cellH = (h - (if (innerScreen) 300f else 400f)) / rows
  val half = minOf(cellW, cellH) * 0.33f
  var n = 0
  for (row in 0 until rows) {
   for (col in 0 until cols) {
    val cx = cellW * (col + 0.5f)
    val cy = 180f + cellH * (row + 0.5f)
    p.color = colors[n % colors.size]
    c.drawRoundRect(RectF(cx - half, cy - half, cx + half, cy + half), half * 0.5f, half * 0.5f, p)
    c.drawText("App ${n + 1}", cx, cy + half + 50f, label)
    n++
   }
  }
  return bmp
 }
}
