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
 * a blinking cyan caret and the little tail.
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

  private fun paint(sp: Float, color: Int, bold: Boolean = false) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
    typeface = mono
    textSize = sp * resources.displayMetrics.scaledDensity
    this.color = color
    isFakeBoldText = bold
  }

  private val youPaint = paint(11f, 0xFF8F9BB3.toInt())
  private val namePaint = paint(12f, 0xFFFCEE0A.toInt(), true)
  private val tagPaint = paint(10f, CYAN)
  private val bodyPaint = paint(12f, 0xFFF8FAFC.toInt())

  /** True when what it shows changed (it then needs measuring again) */
  fun set(you: String?, tag: String?, body: String): Boolean {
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
    val width = (250 * d).toInt().coerceAtMost((resources.displayMetrics.widthPixels - 8 * d).toInt())
    val inner = width - (38 * d).toInt()
    val rows = ArrayList<Pair<StaticLayout, Float>>()
    var y = 10 * d
    fun add(text: String, p: TextPaint, lines: Int) {
      val l = layout(text, p, inner, lines)
      rows.add(l to y)
      y += l.height + 2 * d
    }
    you?.let { add("> you: $it", youPaint, 1) }
    add("> capri:" + (tag?.let { "  [$it]" } ?: ""), namePaint, 1)
    if (body.isNotEmpty()) add("$body ▌", bodyPaint, 7)
    layouts = rows
    setMeasuredDimension(width, (y + 8 * d + TAIL * d).toInt())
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
    val w = width.toFloat()
    val top = if (tailUp) TAIL * d else 0f
    val bottom = height - if (tailUp) 0f else TAIL * d
    fill.color = CYAN
    canvas.drawPath(chamfer(0f, top, w, bottom, 18 * d), fill)
    fill.color = 0xF2080A12.toInt()
    canvas.drawPath(chamfer(2 * d, top + 2 * d, w - 2 * d, bottom - 2 * d, 16 * d), fill)

    // The red line on the left
    fill.color = 0xFFFF003C.toInt()
    canvas.drawRect(16 * d, top + 8 * d, 19 * d, bottom - 8 * d, fill)

    // The tail: down near the right, or up near the left when the box is under her
    val x = if (tailUp) 64 * d else w - 96 * d - 20 * d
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

    val caretOn = (SystemClock.uptimeMillis() / 450) % 2 == 0L
    bodyPaint.color = 0xFFF8FAFC.toInt()
    for ((i, row) in layouts.withIndex()) {
      canvas.save()
      canvas.translate(26 * d, top + row.second)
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
