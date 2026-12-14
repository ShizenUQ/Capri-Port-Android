package dev.capri.apps

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.SurfaceTexture
import android.media.AudioAttributes
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.media.SoundPool
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Gravity
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import kotlin.math.tan

enum class Look { BODY, EYE, FACE, SCARED }

/**
 * Her close-ups, from Capri Desktop (github.com/nunezValen/CapriDesktop, MIT): the eye video and her
 * talking face inside their frames, the scared clip, and the switch between looks (avatar_change.wav plus the
 * razor-slice glitch of cyberpunk.css).
 */
class CapriCloseUp(context: Context) : FrameLayout(context), TextureView.SurfaceTextureListener {
  private val main = Handler(Looper.getMainLooper())
  private val videoBox = FrameLayout(context)
  private val video = TextureView(context)
  private val art = ArtView(context)
  private var surface: Surface? = null
  private var player: MediaPlayer? = null
  private var look = Look.BODY
  private var switching = false
  private val frames = HashMap<Look, Bitmap?>()
  /** Frames of the talking clip: mouth closed, open and wide (picked by how loud her voice is) */
  private val mouths = HashMap<Int, Bitmap?>()
  private var mouth = 0

  private fun mouthArt(level: Int): Bitmap? = mouths.getOrPut(level) {
    try {
      context.assets.open("talk/mouth$level.jpg").use { BitmapFactory.decodeStream(it) }
    } catch (_: Exception) {
      null
    }
  }

  fun mouth(level: Int) {
    if (level == mouth) return
    mouth = level
    if (look == Look.FACE && !switching) art.face(mouthArt(level), frameArt(Look.FACE))
  }

  private val sounds: SoundPool = SoundPool.Builder().setMaxStreams(4)
    .setAudioAttributes(
      AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
    ).build()
  private var switchSound = 0
  private var chirpSound = 0

  init {
    try {
      context.assets.openFd("talk/avatar_change.wav").use { switchSound = sounds.load(it, 1) }
      // Capri Desktop's petting chirp (playPetChirpSound): a short rising tone, 540 to 840 Hz
      context.assets.openFd("talk/pet_chirp.wav").use { chirpSound = sounds.load(it, 1) }
    } catch (e: Exception) {
      Log.w(TAG, "no switch sound", e)
    }
    val round = 16f * resources.displayMetrics.density
    videoBox.clipToOutline = true
    videoBox.outlineProvider = object : ViewOutlineProvider() {
      override fun getOutline(view: View, outline: Outline) = outline.setRoundRect(0, 0, view.width, view.height, round)
    }
    video.isOpaque = false
    video.surfaceTextureListener = this
    videoBox.addView(video, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    videoBox.visibility = View.INVISIBLE
    addView(videoBox, LayoutParams(0, 0, Gravity.CENTER))
    addView(art, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    visibility = View.GONE
  }

  private fun frameArt(which: Look): Bitmap? = if (which == Look.SCARED) null else frames.getOrPut(which) {
    try {
      context.assets.open(if (which == Look.FACE) "talk/frame_face.png" else "talk/frame_eye.png").use { BitmapFactory.decodeStream(it) }
    } catch (e: Exception) {
      null
    }
  }

  private fun clip(which: Look) = if (which == Look.SCARED) "talk/scared.mp4" else "talk/eye.mp4"

  private fun inner(width: Int, height: Int) = RectF(width * 0.06f, height * 0.06f, width * 0.94f, height * 0.94f)

  /** The close-up as one still picture inside its frame, for the glitch to cut */
  fun still(which: Look, width: Int, height: Int): Bitmap {
    val out = Bitmap.createBitmap(width.coerceAtLeast(1), height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
    val canvas = Canvas(out)
    val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    if (which == Look.FACE) {
      mouthArt(0)?.let { canvas.drawBitmap(it, null, inner(width, height), paint) }
    } else {
      val reader = MediaMetadataRetriever()
      try {
        context.assets.openFd(clip(which)).use { file ->
          reader.setDataSource(file.fileDescriptor, file.startOffset, file.length)
          reader.getFrameAtTime(0)?.let { canvas.drawBitmap(it, null, inner(width, height), paint) }
        }
      } catch (e: Exception) {
        Log.w(TAG, "no still for the close-up", e)
      } finally {
        try {
          reader.release()
        } catch (_: Exception) {
        }
      }
    }
    frameArt(which)?.let { canvas.drawBitmap(it, null, RectF(0f, 0f, width.toFloat(), height.toFloat()), paint) }
    return out
  }

  /** Her stuttering burst of switch sounds (playMultiGlitchSound) */
  private fun burst() {
    for (i in 0 until 5) main.postDelayed({ sounds.play(switchSound, 0.65f, 0.65f, 1, 0, 0.9f + Math.random().toFloat() * 0.25f) }, i * 180L)
  }

  /** The soft chirp when she's petted */
  fun chirp() {
    sounds.play(chirpSound, 1f, 1f, 1, 0, 1f)
  }

  /** One switch sound */
  fun glitch() {
    sounds.play(switchSound, 0.65f, 0.65f, 1, 0, 1f)
  }

  /** The sound, the glitch in four 90 ms steps, then the new look */
  fun switchTo(next: Look, picture: Bitmap, done: () -> Unit) {
    main.removeCallbacksAndMessages(null)
    stopVideo()
    look = next
    switching = true
    visibility = View.VISIBLE
    if (next == Look.SCARED) burst() else sounds.play(switchSound, 0.55f, 0.55f, 1, 0, 1f)
    for (step in 0 until 4) main.postDelayed({ art.show(picture, step) }, step * 90L)
    main.postDelayed({
      switching = false
      if (next == Look.BODY) {
        visibility = View.GONE
        art.show(null, -1)
      } else if (next == Look.FACE) {
        art.face(mouthArt(mouth), frameArt(Look.FACE))
      } else {
        art.show(picture, -1)
        startVideo()
      }
      done()
    }, 360L)
  }

  fun clear() {
    main.removeCallbacksAndMessages(null)
    stopVideo()
    switching = false
    look = Look.BODY
    art.show(null, -1)
    visibility = View.GONE
  }

  fun release() {
    clear()
    sounds.release()
  }

  private fun startVideo() {
    videoBox.layoutParams = LayoutParams((width * 0.88f).toInt(), (height * 0.88f).toInt(), Gravity.CENTER)
    videoBox.visibility = View.VISIBLE
    if (surface != null) play()
  }

  private fun play() {
    player?.release()
    val next = MediaPlayer()
    player = next
    val showing = look
    try {
      context.assets.openFd(clip(showing)).use { next.setDataSource(it.fileDescriptor, it.startOffset, it.length) }
      next.setSurface(surface)
      next.isLooping = true
      next.setVolume(0f, 0f)
      next.setOnInfoListener { _, what, _ ->
        // The video is on screen: only the frame stays on top of it
        if (what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START && !switching && look == showing) art.face(null, frameArt(showing))
        false
      }
      next.setOnPreparedListener { it.start() }
      next.prepareAsync()
    } catch (e: Exception) {
      // The still picture stays up
      Log.w(TAG, "could not play the close-up", e)
    }
  }

  private fun stopVideo() {
    player?.release()
    player = null
    videoBox.visibility = View.INVISIBLE
  }

  override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
    surface = Surface(texture)
    if ((look == Look.EYE || look == Look.SCARED) && !switching) play()
  }

  override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) {}

  override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
    player?.release()
    player = null
    surface?.release()
    surface = null
    return true
  }

  override fun onSurfaceTextureUpdated(texture: SurfaceTexture) {}

  /** A still picture, or one step of the razor-slice glitch cut from it */
  private class ArtView(context: Context) : View(context) {
    private var picture: Bitmap? = null
    private var step = -1

    private var inside: Bitmap? = null
    private var border: Bitmap? = null
    private var clearInside = false

    fun show(next: Bitmap?, at: Int) {
      picture = next
      step = at
      inside = null
      border = null
      invalidate()
    }

    fun face(next: Bitmap?, frame: Bitmap?) {
      picture = null
      inside = next
      border = frame
      step = -1
      invalidate()
    }

    override fun onDraw(canvas: Canvas) {
      if (picture == null) {
        val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        inside?.let {
          val box = RectF(width * 0.06f, height * 0.06f, width * 0.94f, height * 0.94f)
          val round = 16f * resources.displayMetrics.density
          canvas.save()
          canvas.clipPath(android.graphics.Path().apply { addRoundRect(box, round, round, android.graphics.Path.Direction.CW) })
          canvas.drawBitmap(it, null, box, paint)
          canvas.restore()
        }
        border?.let { canvas.drawBitmap(it, null, Rect(0, 0, width, height), paint) }
        return
      }
      val bitmap = picture ?: return
      if (step < 0) {
        canvas.drawBitmap(bitmap, null, Rect(0, 0, width, height), Paint(Paint.FILTER_BITMAP_FLAG))
        return
      }
      val unit = width / 320f
      slices(canvas, bitmap, BANDS_A[step], MOVE_A[step] * unit, SKEW_A[step], 0, 1f)
      slices(canvas, bitmap, BANDS_RED[step], (MOVE_RED[step] + SHADOW_RED[step]) * unit, SKEW_RED[step], 0xFFFF003C.toInt(), FADE[step])
      slices(canvas, bitmap, BANDS_GREEN[step], -(MOVE_RED[step] + SHADOW_RED[step]) * unit, -SKEW_RED[step], 0xFF00FF55.toInt(), FADE[step])
      slices(canvas, bitmap, BANDS_B[step], -MOVE_A[step] * unit, -SKEW_A[step], 0, 1f)
    }

    private fun slices(canvas: Canvas, bitmap: Bitmap, bands: Array<IntArray>, move: Float, skew: Float, colour: Int, alpha: Float) {
      val paint = Paint(Paint.FILTER_BITMAP_FLAG)
      if (colour != 0) {
        paint.colorFilter = PorterDuffColorFilter(colour, PorterDuff.Mode.SRC_IN)
        paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.SCREEN)
      }
      paint.alpha = (255 * alpha).toInt()
      val w = width.toFloat()
      val h = height.toFloat()
      for (band in bands) {
        canvas.save()
        canvas.translate(move + w / 2, h / 2)
        canvas.skew(tan(Math.toRadians(skew.toDouble())).toFloat(), 0f)
        canvas.translate(-w / 2, -h / 2)
        canvas.clipRect(0f, h * band[0] / 100f, w, h * band[1] / 100f)
        canvas.drawBitmap(bitmap, null, Rect(0, 0, width, height), paint)
        canvas.restore()
      }
    }
  }

  private companion object {
    const val TAG = "CapriCloseUp"

    // cyberpunk.css razor-slice-a/b and razor-silhouette-red/green, one row per keyframe: top and bottom percents
    fun b(vararg v: Int): Array<IntArray> = Array(v.size / 2) { intArrayOf(v[it * 2], v[it * 2 + 1]) }
    val BANDS_A = arrayOf(b(0, 28, 54, 78), b(14, 42, 68, 100), b(0, 22, 48, 72), b(18, 36, 62, 84))
    val BANDS_B = arrayOf(b(28, 54, 78, 100), b(0, 14, 42, 68), b(22, 48, 72, 100), b(0, 18, 36, 62, 84, 100))
    val BANDS_RED = arrayOf(b(4, 26, 50, 76), b(22, 50, 70, 96), b(0, 20, 44, 68), b(12, 34, 60, 82))
    val BANDS_GREEN = arrayOf(b(26, 52, 74, 100), b(0, 22, 46, 70), b(18, 46, 68, 100), b(32, 58, 78, 96))
    val MOVE_A = floatArrayOf(-26f, 28f, -16f, 8f)
    val SKEW_A = floatArrayOf(-7f, 8f, -4f, 2f)
    val MOVE_RED = floatArrayOf(-34f, 36f, -22f, 12f)
    val SKEW_RED = floatArrayOf(-9f, 10f, -6f, 3f)
    val SHADOW_RED = floatArrayOf(-12f, 14f, -10f, 5f)
    val FADE = floatArrayOf(0.95f, 0.9f, 0.85f, 0.6f)
  }
}
