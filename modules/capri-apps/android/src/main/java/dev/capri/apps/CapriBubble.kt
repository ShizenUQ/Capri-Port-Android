package dev.capri.apps

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.os.SystemClock
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.view.View

/**
 * Capri Desktop's speech box (SpeechBubble.tsx and .hud-chamfer-box): cyan border with the top-left and
 * bottom-right corners cut, dark inside, red line on the left, "> you:" in grey, "> capri:" in yellow,
 * a blinking cyan caret and the little tail. Compact sizes (11px text, 10px padding), the soft cyan glow
 * (shadow 0 0 14px) and the red line's glow are the desktop's; the box is as wide as its words need.
 * While she listens it is the desktop's recording box: a pulsing dot, "[RECORDING // LISTENING...]", the
 * six level bars and the "> you:" strip with the words as they come.
 */
class CapriBubble(context: Context) : View(context) {
  private val d = resources.displayMetrics.density
  private val mono: Typeface = try {
    Typeface.createFromAsset(context.assets, "talk/mono.ttf")
  } catch (_: Exception) {
    Typeface.MONOSPACE
  }
  private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
  private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    style = Paint.Style.STROKE
    strokeWidth = 2 * d
    strokeJoin = Paint.Join.ROUND
    color = CYAN
  }

  private var you: String? = null
  private var tag: String? = null
  private var body = ""
  private var tailUp = false
  private var layouts: List<Pair<StaticLayout, Float>> = emptyList()
  private var listening = false
  private var heard = ""
  private var level = 0
  private var heardLayout: StaticLayout? = null
  private var heardTop = 0f
  private var headerY = 0f

  private fun paint(sp: Float, color: Int, bold: Boolean = false) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
    typeface = mono
    textSize = sp * resources.displayMetrics.scaledDensity
    this.color = color
    isFakeBoldText = bold
  }

  private val youPaint = paint(8.5f, 0xFF8F9BB3.toInt())
  private val namePaint = paint(9.5f, 0xFFFCEE0A.toInt(), true)
  private val tagPaint = paint(8f, CYAN)
  private val bodyPaint = paint(9.5f, 0xFFF8FAFC.toInt())
  private val headPaint = paint(8.5f, CYAN, true)
  private val heardPaint = paint(9.5f, 0xFFFFFFFF.toInt())
  private val heardYou = paint(9.5f, 0xFFFCEE0A.toInt(), true)

  /** The widest the box may be, in pixels: set from her size so it suits the phone. 0 = no limit */
  var limit = 0
  private val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeJoin = Paint.Join.ROUND }
  private val bars = floatArrayOf(0.6f, 1.1f, 1.5f, 0.9f, 1.3f, 0.7f)
  private val GLOW = 7 * d

  /** Fades in 4px up, like the desktop's animate-fade-in */
  fun appear() {
    animate().cancel()
    alpha = 0f
    translationY = 4 * d
    animate().alpha(1f).translationY(0f).setDuration(220).start()
  }

  /** The recording box. True when the words changed (it then needs measuring again) */
  fun setListening(on: Boolean, words: String, loudness: Int): Boolean {
    level = loudness
    if (on == listening && words == heard) { invalidate(); return false }
    listening = on
    heard = words
    requestLayout()
    invalidate()
    return true
  }

  /** True when what it shows changed (it then needs measuring again) */
  fun set(you: String?, tag: String?, body: String): Boolean {
    if (listening) { listening = false; heard = ""; requestLayout() }
    if (you == this.you && tag == this.tag && body == this.body) return false
    this.you = you
    this.tag = tag
    this.body = body
    requestLayout()
    invalidate()
    return true
  }

  fun tail(up: Boolean) {
    if (tailUp == up) return
    tailUp = up
    invalidate()
  }

  private fun layout(text: CharSequence, paint: TextPaint, width: Int, lines: Int): StaticLayout {
    var shown = text
    var made = StaticLayout.Builder.obtain(shown, 0, shown.length, paint, width).setAlignment(Layout.Alignment.ALIGN_NORMAL).build()
    // Long text: the last lines stay, the ones just said
    if (made.lineCount > lines) {
      shown = text.subSequence(made.getLineStart(made.lineCount - lines), text.length)
      made = StaticLayout.Builder.obtain(shown, 0, shown.length, paint, width).setAlignment(Layout.Alignment.ALIGN_NORMAL).build()
    }
    return made
  }

  override fun onMeasure(widthSpec: Int, heightSpec: Int) {
    val screenMax = (resources.displayMetrics.widthPixels - 8 * d - 2 * GLOW).toInt()
    val maxW = (if (limit > 0) limit else (200 * d).toInt()).coerceAtMost(screenMax)
    val padL = (19 * d).toInt()      // border, red line and a little air
    val padR = (10 * d).toInt()
    val maxInner = maxW - padL - padR
    val rows = ArrayList<Pair<StaticLayout, Float>>()
    var y = 6 * d
    var widest = 0f
    heardLayout = null
    if (listening) {
      headerY = y
      y += 13 * d
      val said = if (heard.isNotBlank()) "\u201C$heard\u201D" else "..."
      val text = "> you: $said"
      heardLayout = layout(text, heardPaint, maxInner - (12 * d).toInt(), 3)
      heardTop = y
      widest = maxOf(widest, 150 * d)
      y += heardLayout!!.height + 8 * d
      for (i in 0 until heardLayout!!.lineCount) widest = maxOf(widest, heardLayout!!.getLineWidth(i) + 12 * d)
    } else {
      fun add(text: String, p: TextPaint, lines: Int) {
        val l = layout(text, p, maxInner, lines)
        rows.add(l to y)
        for (i in 0 until l.lineCount) widest = maxOf(widest, l.getLineWidth(i))
        y += l.height + 1 * d
      }
      you?.let { add("> you: $it", youPaint, 1) }
      add("> capri:" + (tag?.let { "  [$it]" } ?: ""), namePaint, 1)
      if (body.isNotEmpty()) add("$body \u258C", bodyPaint, 7)
    }
    layouts = rows
    val inner = (widest + 6 * d).toInt().coerceIn((90 * d).toInt(), maxInner)
    val w = inner + padL + padR
    setMeasuredDimension((w + 2 * GLOW).toInt(), (y + 5 * d + TAIL * d + 2 * GLOW).toInt())
  }

  private fun chamfer(l: Float, t: Float, r: Float, b: Float, cut: Float) = Path().apply {
    moveTo(l + cut, t)
    lineTo(r, t)
    lineTo(r, b - cut)
    lineTo(r - cut, b)
    lineTo(l, b)
    lineTo(l, t + cut)
    close()
  }

  override fun onDraw(canvas: Canvas) {
    val g = GLOW
    val l = g
    val w = width - g
    val top = g + if (tailUp) TAIL * d else 0f
    val bottom = height - g - if (tailUp) 0f else TAIL * d

    // The soft cyan glow around the border
    val outline = chamfer(l, top, w, bottom, 18 * d)
    for (i in 3 downTo 1) {
      glow.color = (0x0F * (4 - i) shl 24) or 0x0000F0FF
      glow.strokeWidth = 2 * i * d
      canvas.drawPath(outline, glow)
    }
    fill.color = CYAN
    canvas.drawPath(outline, fill)
    fill.color = 0xF2080A12.toInt()
    canvas.drawPath(chamfer(l + 2 * d, top + 2 * d, w - 2 * d, bottom - 2 * d, 16 * d), fill)

    // The red line on the left, with its soft red glow
    val redX = l + 9 * d
    fill.color = 0x33FF003C
    canvas.drawRect(redX - 3 * d, top + 8 * d, redX + 3 * d, bottom - 8 * d, fill)
    fill.color = 0xFFFF003C.toInt()
    canvas.drawRect(redX, top + 8 * d, redX + 3 * d, bottom - 8 * d, fill)

    // The tail: down near the right, or up near the left when the box is under her
    val x = if (tailUp) l + 64 * d else w - 96 * d - 20 * d
    val base = if (tailUp) top + d else bottom - d
    val tip = if (tailUp) top - 9 * d else bottom + 9 * d
    val tail = Path().apply {
      moveTo(x + d, base)
      lineTo(x + 6 * d, tip)
      lineTo(x + 18 * d, base)
    }
    fill.color = 0xFF080A12.toInt()
    canvas.drawPath(tail, fill)
    canvas.drawPath(tail, line)

    val now = SystemClock.uptimeMillis()
    val textX = l + 19 * d
    val caretOn = (now / 450) % 2 == 0L

    if (listening) {
      val rowTop = top + headerY
      // The dot pings, like animate-ping
      val ping = (now % 1000) / 1000f
      fill.color = 0xFFFF0055.toInt()
      canvas.drawCircle(textX + 4 * d, rowTop + 7 * d, 3 * d, fill)
      fill.color = (((1f - ping) * 120).toInt() shl 24) or 0x00FF0055
      canvas.drawCircle(textX + 4 * d, rowTop + 7 * d, 3 * d + 5 * d * ping, fill)
      canvas.save()
      canvas.translate(textX + 14 * d, rowTop)
      StaticLayout.Builder.obtain("[RECORDING // LISTENING...]", 0, 27, headPaint, (w - textX - 14 * d).toInt()).build().draw(canvas)
      canvas.restore()
      // The six level bars, right
      val barsRight = w - 10 * d
      for ((i, f) in bars.withIndex()) {
        val h = maxOf(2f, minOf(10f, level / 100f * 10f * f)) * d
        fill.color = CYAN
        val bx = barsRight - (bars.size - i) * 4 * d
        canvas.drawRect(bx, rowTop + 11 * d - h, bx + 2.5f * d, rowTop + 11 * d, fill)
      }
      // The "> you:" strip
      heardLayout?.let { hl ->
        val boxL = textX - 2 * d
        val boxT = top + heardTop - 3 * d
        val boxR = w - 12 * d
        val boxB = top + heardTop + hl.height + 4 * d
        fill.color = 0xBF000000.toInt()
        canvas.drawRoundRect(boxL, boxT, boxR, boxB, 3 * d, 3 * d, fill)
        glow.color = 0x9922D3EE.toInt()
        glow.strokeWidth = d
        canvas.drawRoundRect(boxL, boxT, boxR, boxB, 3 * d, 3 * d, glow)
        canvas.save()
        canvas.translate(boxL + 6 * d, top + heardTop)
        hl.draw(canvas)
        // "> you:" in yellow over the white text it was drawn with
        val lead = StaticLayout.Builder.obtain("> you:", 0, 6, heardYou, 400).build()
        fill.color = 0xFF000000.toInt()
        canvas.drawRect(0f, 0f, lead.getLineWidth(0) + d, lead.height.toFloat(), fill)
        lead.draw(canvas)
        // The caret after the last word
        val at = hl.text.length
        val lineAt = hl.lineCount - 1
        val cx = hl.getLineRight(lineAt) + 3 * d
        if (caretOn) {
          fill.color = CYAN
          canvas.drawRect(cx, hl.getLineTop(lineAt) + 2 * d, cx + 5 * d, hl.getLineBottom(lineAt) - 2 * d, fill)
        }
        canvas.restore()
      }
      return
    }

    bodyPaint.color = 0xFFF8FAFC.toInt()
    for ((i, row) in layouts.withIndex()) {
      canvas.save()
      canvas.translate(textX, top + row.second)
      row.first.draw(canvas)
      // The caret is the last character of the text: painted cyan, or hidden while it blinks
      if (body.isNotEmpty() && i == layouts.size - 1) {
        val text = row.first.text
        val at = text.length - 1
        val lineAt = row.first.getLineForOffset(at)
        val cx = row.first.getPrimaryHorizontal(at)
        fill.color = 0xFF080A12.toInt()
        canvas.drawRect(cx, row.first.getLineTop(lineAt).toFloat(), cx + 9 * d, row.first.getLineBottom(lineAt).toFloat(), fill)
        if (caretOn) {
          fill.color = CYAN
          canvas.drawRect(cx, row.first.getLineTop(lineAt) + 2 * d, cx + 6 * d, row.first.getLineBottom(lineAt) - 2 * d, fill)
        }
      }
      canvas.restore()
    }
  }

  private companion object {
    const val CYAN = 0xFF00F0FF.toInt()
    const val TAIL = 10
  }
}
