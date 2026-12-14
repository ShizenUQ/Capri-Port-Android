package dev.capri.apps

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.view.View

/**
 * The close mark, in the look of her speech box (Capri Desktop's .hud-chamfer-box): cut corners top-left and
 * bottom-right, cyan border, dark inside, and the ✕ drawn as two lines in the mono font's red. Near it, it
 * fills red.
 */
class CapriCloseButton(context: Context) : View(context) {
  private val d = resources.displayMetrics.density
  private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
  private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    style = Paint.Style.STROKE
    strokeWidth = 2 * d
    strokeJoin = Paint.Join.ROUND
    strokeCap = Paint.Cap.SQUARE
  }

  var near = false
    set(value) {
      if (field == value) return
      field = value
      invalidate()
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
    val h = height.toFloat()
    val inset = line.strokeWidth / 2
    val shape = chamfer(inset, inset, w - inset, h - inset, 9 * d)
    fill.style = Paint.Style.FILL
    fill.color = if (near) RED else DARK
    canvas.drawPath(shape, fill)
    line.color = if (near) RED else CYAN
    canvas.drawPath(shape, line)
    // The ✕
    line.color = if (near) DARK else RED
    val m = w * 0.32f
    canvas.drawLine(m, h * 0.32f, w - m, h * 0.68f, line)
    canvas.drawLine(w - m, h * 0.32f, m, h * 0.68f, line)
  }

  private companion object {
    const val CYAN = 0xFF00F0FF.toInt()
    const val RED = 0xFFFF003C.toInt()
    const val DARK = 0xFF080A12.toInt()
  }
}
