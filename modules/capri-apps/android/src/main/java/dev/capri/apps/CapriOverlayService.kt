package dev.capri.apps

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.random.Random

/**
 * Capri outside the app, behaving as on Capri Desktop: she stays at the height she was put, floating,
 * stands (9-16 s), walks (10-18 s) or sits (30 s); her eye shows while she listens or thinks and her
 * face in its frame while she talks. Dragged, she stays put for a while. Held, she's being petted;
 * held too long, she gets scared. A tap does nothing; touches can also be set to pass through her.
 */
class CapriOverlayService : Service() {
  companion object {
    private const val CHANNEL = "capri_overlay"
    private const val NOTIFICATION_ID = 4711
    private const val ACTION_STOP = "dev.capri.apps.overlay.STOP"
    private const val ACTION_TOUCH = "dev.capri.apps.overlay.TOUCH"
    private const val ACTION_WALK = "dev.capri.apps.overlay.WALK"
    private const val WALK = "walk"
    private const val SCALE = "scale"
    private const val PREFS = "capri_overlay"
    private const val THROUGH = "through"
    private const val POLL_MS = 3000L
    private const val NAG_EVERY_MS = 20 * 60 * 1000L
    private const val PET_AFTER_MS = 600L
    private const val SCARE_AFTER_MS = 2500L

    @Volatile var instance: CapriOverlayService? = null
      private set

    fun start(context: Context, lang: String, name: String, voice: Boolean, visible: Boolean, lines: String) {
      CapriReactions.setLines(lines)
      val intent = Intent(context, CapriOverlayService::class.java)
        .putExtra("lang", lang).putExtra("name", name).putExtra("voice", voice).putExtra("visible", visible)
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(intent) else context.startService(intent)
    }

    fun stop(context: Context) {
      context.stopService(Intent(context, CapriOverlayService::class.java))
    }

    fun isWalk(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(WALK, true)

    fun setWalk(context: Context, on: Boolean) {
      context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(WALK, on).apply()
      instance?.applyWalk()
    }

    fun getScale(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getFloat(SCALE, 1f)

    fun setScale(context: Context, scale: Float) {
      context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putFloat(SCALE, scale.coerceIn(0.5f, 1.6f)).apply()
      instance?.rebuild()
    }

    fun isTouchThrough(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(THROUGH, false)

    fun setTouchThrough(context: Context, on: Boolean) {
      context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(THROUGH, on).apply()
      instance?.applyTouch()
    }
  }

  private enum class Behaviour { STILL, WALKING, SITTING }

  private val main = Handler(Looper.getMainLooper())
  private lateinit var wm: WindowManager
  private var root: FrameLayout? = null
  private var sprite: ImageView? = null
  private var hand: ImageView? = null
  private var heart: TextView? = null
  private var spark: TextView? = null
  private var petStart = 0L
  private var petFx = false
  private var petVoiceSeen = false
  private var closeUp: CapriCloseUp? = null
  private var bubble: CapriBubble? = null
  /** The ✕ at the bottom while she's dragged: dropped on it, she closes */
  private var closeTarget: CapriCloseButton? = null
  private lateinit var closeParams: WindowManager.LayoutParams
  private lateinit var spriteParams: WindowManager.LayoutParams
  private lateinit var bubbleParams: WindowManager.LayoutParams
  private var overClose = false
  private val drawables = HashMap<String, Drawable>()
  private var mood = ""

  private var name = ""
  private var voice = true
  private var wantVisible = false

  /** Top-left of her square; the close-ups are placed around it */
  private var posX = 0f
  private var posY = 0f
  private var look = Look.BODY
  private var behaviour = Behaviour.STILL
  private var goingRight = false
  private var dragging = false
  private var petting = false
  private var scared = false
  /** No roaming until then: just dragged, a reaction playing... */
  private var restUntil = 0L
  private var lastTouched = SystemClock.uptimeMillis()
  private var lastTick = 0L

  /** What the app says she's doing when there's no voice playing: "rest", "think" or "talk" */
  private var told = "rest"
  private var toldText: String? = null

  // What's in front
  private var frontPkg = ""
  private var frontSince = 0L
  private var nextNagAt = 0L
  private var lastLineAt = 0L
  private val lastLineFor = HashMap<String, Long>()
  private var lastIdleLineAt = System.currentTimeMillis()

  private val audio by lazy { getSystemService(Context.AUDIO_SERVICE) as AudioManager }
  private fun dp(v: Float): Int = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, resources.displayMetrics).toInt()
  private var size = 0
  /** Room above and below her for floating */
  private var bob = 0

  private fun applyScale() {
    val scale = getScale(this)
    size = dp(150f * scale)
    bob = dp(7f * scale)
  }
  private val screenW get() = resources.displayMetrics.widthPixels
  private val screenH get() = resources.displayMetrics.heightPixels

  override fun onBind(intent: Intent?): IBinder? = null

  override fun onCreate() {
    super.onCreate()
    instance = this
    wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
    applyScale()
  }

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    if (intent?.action == ACTION_STOP) {
      stopSelf()
      return START_NOT_STICKY
    }
    if (intent?.action == ACTION_WALK) {
      setWalk(this, !isWalk(this))
      goForeground()
      return START_STICKY
    }
    if (intent?.action == ACTION_TOUCH) {
      setTouchThrough(this, !isTouchThrough(this))
      goForeground()
      return START_STICKY
    }
    goForeground()
    intent?.let {
      name = it.getStringExtra("name") ?: name
      voice = it.getBooleanExtra("voice", voice)
      wantVisible = it.getBooleanExtra("visible", wantVisible)
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
      stopSelf()
      return START_NOT_STICKY
    }
    if (root == null) {
      buildWindows()
      CapriVoice.onChange = { main.post { refresh() } }
      main.postDelayed(think, 4000)
      main.postDelayed(poll, POLL_MS)
    }
    applyVisibility()
    return START_STICKY
  }

  override fun onDestroy() {
    instance = null
    CapriVoice.onChange = null
    main.removeCallbacksAndMessages(null)
    removeWindows()
    super.onDestroy()
  }

  private fun removeWindows() {
    stopPetFx()
    closeUp?.release()
    for (view in listOf(root, bubble, closeTarget)) {
      try {
        view?.let { wm.removeView(it) }
      } catch (_: Exception) {
      }
    }
    root = null
    bubble = null
    closeTarget = null
    closeUp = null
  }

  /** A new size: the windows are made again, where she was */
  fun rebuild() {
    main.post {
      if (root == null) return@post
      val x = posX / screenW
      val y = posY / screenH
      removeWindows()
      applyScale()
      look = Look.BODY
      buildWindows()
      posX = (x * screenW).coerceIn(0f, (screenW - size).toFloat())
      posY = (y * screenH).coerceIn(0f, (screenH - size - 2 * bob).toFloat())
      applyVisibility()
      moveTo(posX, posY)
    }
  }

  /** Walking turned off: she stops where she is */
  fun applyWalk() {
    main.post {
      try { goForeground() } catch (_: Exception) {}
      if (!isWalk(this) && behaviour == Behaviour.WALKING) {
        behaviour = Behaviour.STILL
        setMood("standing")
      }
    }
  }

  // ---------- notification ----------

  private fun goForeground() {
    val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && nm.getNotificationChannel(CHANNEL) == null) {
      nm.createNotificationChannel(NotificationChannel(CHANNEL, CapriReactions.text("channel", "Floating Capri"), NotificationManager.IMPORTANCE_LOW))
    }
    val open = packageManager.getLaunchIntentForPackage(packageName)?.let {
      PendingIntent.getActivity(this, 0, it, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }
    fun action(code: Int, name: String, label: String): Notification.Action {
      val intent = PendingIntent.getService(this, code, Intent(this, CapriOverlayService::class.java).setAction(name), PendingIntent.FLAG_IMMUTABLE)
      return Notification.Action.Builder(android.graphics.drawable.Icon.createWithResource(this, applicationInfo.icon), label, intent).build()
    }
    val touchLabel = if (isTouchThrough(this)) CapriReactions.text("touchOn", "Unlock her") else CapriReactions.text("touchOff", "Lock her")
    val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) Notification.Builder(this, CHANNEL) else @Suppress("DEPRECATION") Notification.Builder(this)
    val notification = builder
      .setSmallIcon(applicationInfo.icon)
      .setContentTitle(CapriReactions.text("notifTitle", "Capri is on your screen"))
      .setContentText(CapriReactions.text("notifText", "Tap to open the app"))
      .setContentIntent(open)
      .setOngoing(true)
      .addAction(action(1, ACTION_STOP, CapriReactions.text("hide", "Hide")))
      .addAction(action(2, ACTION_TOUCH, touchLabel))
      .addAction(action(3, ACTION_WALK, if (isWalk(this)) CapriReactions.text("walkStop", "Stop walking") else CapriReactions.text("walkGo", "Let her walk")))
      .build()
    if (Build.VERSION.SDK_INT >= 34) startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
    else startForeground(NOTIFICATION_ID, notification)
  }

  // ---------- windows ----------

  private fun overlayType(): Int =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
    else @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE

  private fun window(w: Int, h: Int, flags: Int) = WindowManager.LayoutParams(
    w, h, overlayType(), WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or flags, PixelFormat.TRANSLUCENT
  ).apply { gravity = Gravity.TOP or Gravity.START }

  @SuppressLint("ClickableViewAccessibility")
  private fun buildWindows() {
    val image = ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
    val pat = ImageView(this).apply { visibility = View.GONE }
    val up = CapriCloseUp(this)
    val frame = FrameLayout(this).apply {
      addView(image, FrameLayout.LayoutParams(size, size, Gravity.CENTER))
      addView(up, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
      // The hand goes on top of her frame
      addView(pat, FrameLayout.LayoutParams(size / 2, size / 2, Gravity.TOP or Gravity.END))
    }
    // The desktop's petting marks: a pink ♥ on the left and a cyan ✦ on the right
    val h = TextView(this).apply {
      text = "♥"; setTextColor(0xFFF472B6.toInt()); textSize = 16f * getScale(this@CapriOverlayService); visibility = View.GONE
    }
    val sp = TextView(this).apply {
      text = "✦"; setTextColor(0xFF22D3EE.toInt()); textSize = 14f * getScale(this@CapriOverlayService); visibility = View.GONE
    }
    frame.addView(h, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.START).apply { leftMargin = dp(24f); topMargin = dp(8f) })
    frame.addView(sp, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.END).apply { rightMargin = dp(24f); topMargin = dp(16f) })
    heart = h
    spark = sp
    // Up in the air, not on the bottom edge
    posX = (screenW - size - dp(12f)).toFloat()
    posY = screenH * 0.3f
    spriteParams = window(size, size + 2 * bob, WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED)
    spriteParams.x = posX.toInt()
    spriteParams.y = posY.toInt()
    frame.setOnTouchListener(touch)
    wm.addView(frame, spriteParams)

    val text = CapriBubble(this).apply { visibility = View.GONE }
    bubbleParams = window(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE)
    // Android lets touches through a window on top of other apps only if it's slightly see-through
    bubbleParams.alpha = 0.8f
    wm.addView(text, bubbleParams)

    val closeSize = dp(44f)
    val close = CapriCloseButton(this).apply { visibility = View.GONE }
    closeParams = window(closeSize, closeSize, WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE)
    closeParams.x = screenW / 2 - closeSize / 2
    closeParams.y = screenH - closeSize - dp(96f)
    wm.addView(close, closeParams)

    root = frame
    sprite = image
    hand = pat
    closeUp = up
    bubble = text
    closeTarget = close
    setMood("standing")
    applyTouch()
  }

  fun applyTouch() {
    main.post {
      val frame = root ?: return@post
      val through = isTouchThrough(this)
      spriteParams.flags = if (through) spriteParams.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
      else spriteParams.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
      spriteParams.alpha = if (through) 0.8f else 1f
      update(frame, spriteParams)
    }
  }

  private fun update(view: View, params: WindowManager.LayoutParams) {
    try {
      wm.updateViewLayout(view, params)
    } catch (_: Exception) {
    }
  }

  private fun drawable(name: String): Drawable? {
    drawables[name]?.let { return it }
    val path = if (name == "pat") "capri/pat.gif" else "capri/$name.webp"
    val d: Drawable? = try {
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        ImageDecoder.decodeDrawable(ImageDecoder.createSource(assets, path))
      } else {
        assets.open(path).use { BitmapDrawable(resources, BitmapFactory.decodeStream(it)) }
      }
    } catch (_: Exception) {
      null
    }
    if (d != null) drawables[name] = d
    return d
  }

  private fun play(view: ImageView, d: Drawable) {
    (view.drawable as? AnimatedImageDrawable)?.stop()
    view.setImageDrawable(d)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) (d as? AnimatedImageDrawable)?.apply {
      repeatCount = AnimatedImageDrawable.REPEAT_INFINITE
      start()
    }
  }

  private fun setMood(next: String) {
    if (next == mood) return
    val d = drawable(next) ?: return
    mood = next
    val image = sprite ?: return
    play(image, d)
    // The front sitting art is a wide picture: shown bigger so she isn't tiny
    val grow = if (next == "idle_front") 1.45f else 1f
    image.scaleY = grow
    image.scaleX = grow * if (goingRight && next == "walking") -1f else 1f
  }

  /** The window is her square, or the frame of the close-up standing where she stands */
  private fun placeWindow() {
    val frame = root ?: return
    val w = if (look == Look.EYE || look == Look.SCARED) (size * 1.6f).toInt().coerceAtMost(screenW) else size
    val h = when (look) {
      Look.BODY -> size + 2 * bob
      // The portrait frame's own shape (1122 x 1402) and the wide one's (16 : 9)
      Look.FACE -> (w * 1402f / 1122f).toInt()
      else -> (w * 9f / 16f).toInt()
    }
    spriteParams.width = w
    spriteParams.height = h
    spriteParams.x = (posX.toInt() + size / 2 - w / 2).coerceIn(0, (screenW - w).coerceAtLeast(0))
    spriteParams.y = (posY.toInt() + size / 2 + bob - h / 2).coerceIn(0, (screenH - h).coerceAtLeast(0))
    update(frame, spriteParams)
    placeBubble()
  }

  private fun moveTo(x: Float, y: Float) {
    posX = x.coerceIn(0f, (screenW - size).toFloat())
    posY = y.coerceIn(0f, (screenH - size - 2 * bob).toFloat())
    placeWindow()
  }

  private fun placeBubble() {
    val text = bubble ?: return
    if (text.visibility != View.VISIBLE) return
    text.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
    val w = text.measuredWidth
    val h = text.measuredHeight
    val above = spriteParams.y - h
    val under = above < dp(24f)
    text.tail(under)
    val x = (spriteParams.x + spriteParams.width / 2 - w / 2).coerceIn(0, (screenW - w).coerceAtLeast(0))
    val y = if (under) spriteParams.y + spriteParams.height else above
    if (x == bubbleParams.x && y == bubbleParams.y) return
    bubbleParams.x = x
    bubbleParams.y = y
    update(text, bubbleParams)
  }

  // ---------- what she's doing right now ----------

  private fun wanted(): Look = when {
    !wantVisible || dragging -> Look.BODY
    petting -> Look.FACE
    scared -> Look.SCARED
    CapriEars.listening -> Look.EYE
    CapriVoice.speaking -> Look.FACE
    told == "talk" -> Look.FACE
    // Between two sentences of the same reply her face stays up
    CapriVoice.busy -> if (look == Look.FACE) Look.FACE else Look.EYE
    told == "think" -> Look.EYE
    else -> Look.BODY
  }

  private val active get() = scared || petting || CapriEars.listening || CapriVoice.busy || told != "rest"

  /** Brings the look, the box and the ticking in line with what's going on */
  fun refresh() {
    if (root == null) return
    val next = wanted()
    if (next != look) switchLook(next)
    showBubble()
    main.removeCallbacks(tick)
    if (wantVisible) main.post(tick)
  }

  private fun switchLook(next: Look) {
    val up = closeUp ?: return
    val image = sprite ?: return
    look = next
    if (!petting) hand?.visibility = View.GONE
    if (next == Look.BODY) setMood("standing")
    placeWindow()
    if (!wantVisible) {
      up.clear()
      image.visibility = View.VISIBLE
      return
    }
    image.visibility = View.INVISIBLE
    val picture = if (next == Look.BODY) bodyPicture() else up.still(next, spriteParams.width, spriteParams.height)
    up.switchTo(next, picture) {
      if (next == Look.BODY) image.visibility = View.VISIBLE
    }
  }

  /** Her body as one picture (the clip's first frame), for the glitch to cut when she comes back */
  private fun bodyPicture(): Bitmap {
    val out = Bitmap.createBitmap(size, size + 2 * bob, Bitmap.Config.ARGB_8888)
    try {
      assets.open("capri/standing.webp").use { stream ->
        BitmapFactory.decodeStream(stream)?.let { Canvas(out).drawBitmap(it, null, Rect(0, bob, size, size + bob), null) }
      }
    } catch (_: Exception) {
    }
    return out
  }

  private fun dots() = ".".repeat(((SystemClock.uptimeMillis() / 350) % 3).toInt() + 1)

  private fun showBubble() {
    val text = bubble ?: return
    var you: String? = null
    var tag: String? = null
    var body: String? = null
    when {
      !wantVisible || dragging -> {}
      CapriEars.listening -> {
        tag = "RECORDING // LISTENING..."
        body = "> you: ${CapriEars.partial}"
      }
      CapriVoice.speaking -> {
        you = CapriVoice.prompt
        body = CapriVoice.shown()
      }
      toldText != null && told != "rest" -> body = toldText
      CapriVoice.busy || told == "think" -> {
        you = CapriVoice.prompt
        tag = "PROCESSING..."
        body = "thinking" + dots()
      }
    }
    val show = body != null
    var changed = false
    if (show) changed = text.set(you, tag, body ?: "")
    if (show != (text.visibility == View.VISIBLE)) {
      text.visibility = if (show) View.VISIBLE else View.GONE
      changed = true
    }
    if (show) {
      if (changed) placeBubble()
      text.invalidate()
    }
  }

  /** The app's side of it, when no voice file is playing. maxMs: she goes back to normal by then */
  fun setVoiceState(state: String, text: String?, maxMs: Int) {
    main.post {
      main.removeCallbacks(calmDown)
      told = state
      toldText = if (state == "rest") null else text?.takeIf { it.isNotBlank() }
      if (state != "rest") main.postDelayed(calmDown, maxMs.toLong())
      if (toldText != null) lastLineAt = System.currentTimeMillis()
      refresh()
    }
  }

  private val calmDown = Runnable {
    told = "rest"
    toldText = null
    refresh()
  }

  // ---------- the animation tick: walking, floating, mouth, typing ----------

  private val tick: Runnable = object : Runnable {
    override fun run() {
      if (root == null || !wantVisible) return
      val now = SystemClock.uptimeMillis()
      val passed = (now - lastTick).coerceIn(0L, 100L)
      lastTick = now
      if (wanted() != look) switchLook(wanted())
      if (active) {
        showBubble()
        // The phone's own voice has no file to measure: her mouth just cycles
        closeUp?.mouth(if (CapriVoice.speaking) CapriVoice.mouth() else if (told == "talk" && toldText == null) ((now / 130) % 3).toInt() else 0)
      } else {
        walk(passed)
        float(now)
      }
      main.postDelayed(this, if (active || behaviour == Behaviour.WALKING) 33L else 66L)
    }
  }

  private fun float(now: Long) {
    val image = sprite ?: return
    val period = when (mood) {
      "standing" -> 3.0
      "idle", "idle_front" -> 3.5
      "happy" -> 2.2
      else -> 0.0
    }
    image.translationY = if (period > 0 && !dragging) (sin(now / 1000.0 / period * 2 * PI) * bob).toFloat() else 0f
  }

  private fun walk(passed: Long) {
    if (behaviour != Behaviour.WALKING || dragging || petting || SystemClock.uptimeMillis() < restUntil) return
    setMood("walking")
    // 2.2 px every 40 ms on the desktop, along the height she's at
    var x = posX + (if (goingRight) 1 else -1) * dp(55f) * passed / 1000f
    if (x >= screenW - size - dp(8f) && goingRight) turn(false)
    else if (x <= dp(8f) && !goingRight) turn(true)
    x = x.coerceIn(0f, (screenW - size).toFloat())
    moveTo(x, posY)
  }

  private fun turn(right: Boolean) {
    goingRight = right
    // The sprites look left: mirrored when she goes right
    sprite?.let { it.scaleX = if (right) -abs(it.scaleX) else abs(it.scaleX) }
  }

  /** RoamingManager's cycle: what comes next and for how long */
  private val think: Runnable = object : Runnable {
    override fun run() {
      if (root == null) return
      var wait = 4000L
      if (wantVisible && !active && !dragging && !petting && SystemClock.uptimeMillis() >= restUntil) {
        val walks = isWalk(this@CapriOverlayService)
        val choices = when (behaviour) {
          Behaviour.WALKING -> listOf(Behaviour.STILL, Behaviour.STILL, Behaviour.SITTING)
          Behaviour.STILL -> if (walks) listOf(Behaviour.WALKING, Behaviour.WALKING, Behaviour.SITTING) else listOf(Behaviour.SITTING, Behaviour.STILL)
          Behaviour.SITTING -> if (walks) listOf(Behaviour.WALKING) else listOf(Behaviour.STILL)
        }
        wait = become(choices.random())
      }
      main.postDelayed(this, wait)
    }
  }

  private fun become(next: Behaviour): Long {
    behaviour = next
    // Left alone for a long while: a nap
    if (next == Behaviour.STILL && SystemClock.uptimeMillis() - lastTouched > 5 * 60_000L && Random.nextInt(4) == 0) {
      setMood("sleep")
      lastTouched = SystemClock.uptimeMillis()
      return 25_000L
    }
    return when (next) {
      Behaviour.WALKING -> {
        if (Random.nextBoolean()) goingRight = !goingRight
        setMood("walking")
        turn(goingRight)
        10_000L + Random.nextLong(8000)
      }
      Behaviour.STILL -> {
        val happy = Random.nextInt(100) < if (audio.isMusicActive) 35 else 8
        setMood(if (!happy && Random.nextInt(8) == 0) "curious" else "standing")
        // Her happy clip is a full-screen spinning face that looked like a glitch in her small square: she talks instead
        if (happy) say(CapriReactions.idle())
        9000L + Random.nextLong(7000)
      }
      Behaviour.SITTING -> {
        setMood(if (Random.nextBoolean()) "idle_front" else "idle")
        if (System.currentTimeMillis() - lastLineAt > 60_000L) say(CapriReactions.sit(name))
        30_000L
      }
    }
  }

  private fun applyVisibility() {
    root?.visibility = if (wantVisible) View.VISIBLE else View.GONE
    if (!wantVisible) {
      bubble?.visibility = View.GONE
      main.removeCallbacks(tick)
    }
    refresh()
  }

  fun setVisible(visible: Boolean) {
    main.post {
      if (wantVisible == visible) return@post
      wantVisible = visible
      applyVisibility()
      // Out of the app: she says hi now and then
      if (visible && Random.nextInt(3) == 0) main.postDelayed({ say(CapriReactions.hello(name)) }, 900)
    }
  }

  fun configure(lang: String, name: String, voice: Boolean, lines: String) {
    CapriReactions.setLines(lines)
    main.post {
      this.name = name
      this.voice = voice
    }
  }

  // ---------- drag, petting ----------

  private val pet = Runnable {
    petting = true
    behaviour = Behaviour.STILL
    main.removeCallbacks(calmDown)
    told = "rest"
    toldText = null
    setMood("standing")
    // A small buzz so you know the pet started
    root?.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
    // The desktop shows her talking face while she's petted, with the hand on top of the frame
    CapriVoice.stop()
    drawable("pat")?.let { d ->
      hand?.let {
        play(it, d)
        it.visibility = View.VISIBLE
      }
    }
    refresh()
    petStart = SystemClock.uptimeMillis()
    startPetFx()
    say(CapriReactions.pet())
    main.postDelayed(scare, SCARE_AFTER_MS)
  }

  /** Chirp, ♥ and ✦, and the squish: as on the desktop */
  private fun startPetFx() {
    petFx = true
    closeUp?.chirp()
    heart?.apply {
      visibility = View.VISIBLE
      animate().cancel()
      alpha = 1f
      fun pulse() { if (petFx) animate().alpha(if (alpha > 0.6f) 0.4f else 1f).setDuration(500).withEndAction { pulse() }.start() }
      pulse()
    }
    spark?.apply {
      visibility = View.VISIBLE
      animate().cancel()
      scaleX = 1f; scaleY = 1f; alpha = 1f
      fun ping() { if (petFx) { scaleX = 1f; scaleY = 1f; alpha = 0.9f; animate().scaleX(1.8f).scaleY(1.8f).alpha(0f).setDuration(1000).withEndAction { ping() }.start() } }
      ping()
    }
    // The squish, 0.38 s a loop, pivot at her feet
    root?.let { frame ->
      val body = closeUp ?: return@let
      body.pivotX = body.width / 2f
      body.pivotY = body.height.toFloat()
      val squish = android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 380
        repeatCount = android.animation.ValueAnimator.INFINITE
        addUpdateListener { a ->
          val t = a.animatedFraction
          // 0, 25%: down and squashed tilting left, 50%: almost still, 75%: down tilting right, 100%: none
          val (dy, sx, sy, rot) = when {
            t < 0.25f -> { val k = t / 0.25f; floatArrayOf(8f * k, 1f + 0.06f * k, 1f - 0.08f * k, -2.5f * k) }
            t < 0.5f -> { val k = (t - 0.25f) / 0.25f; floatArrayOf(8f - 7f * k, 1.06f - 0.08f * k, 0.92f + 0.10f * k, -2.5f * (1f - k)) }
            t < 0.75f -> { val k = (t - 0.5f) / 0.25f; floatArrayOf(1f + 7f * k, 0.98f + 0.07f * k, 1.02f - 0.09f * k, 2.5f * k) }
            else -> { val k = (t - 0.75f) / 0.25f; floatArrayOf(8f * (1f - k), 1.05f - 0.05f * k, 0.93f + 0.07f * k, 2.5f * (1f - k)) }
          }
          body.translationY = dp(dy).toFloat()
          body.scaleX = sx; body.scaleY = sy; body.rotation = rot
        }
      }
      squishAnim = squish
      squish.start()
    }
  }

  private var squishAnim: android.animation.ValueAnimator? = null

  private fun stopPetFx() {
    petFx = false
    squishAnim?.cancel()
    squishAnim = null
    closeUp?.let { it.translationY = 0f; it.scaleX = 1f; it.scaleY = 1f; it.rotation = 0f }
    heart?.apply { animate().cancel(); visibility = View.GONE }
    spark?.apply { animate().cancel(); visibility = View.GONE }
  }

  private val scare = Runnable { scareStep() }

  private fun scareStep() {
    // Her first words come first: the scare waits until she has finished them (or a hard limit)
    if (petting) {
      val waited = SystemClock.uptimeMillis() - petStart
      if (CapriVoice.busy) petVoiceSeen = true
      val unfinished = told != "rest" || CapriVoice.busy || (voice && !petVoiceSeen && waited < 4500L)
      if (unfinished && waited < 7000L) {
        main.postDelayed(scare, 250L)
        return
      }
    }
    petVoiceSeen = false
    stopPetFx()
    petting = false
    scared = true
    hand?.visibility = View.GONE
    // Cuts off what she was saying while petted
    CapriVoice.stop()
    say(CapriReactions.scared(name))
    refresh()
    val scareAt = SystemClock.uptimeMillis()
    main.postDelayed(object : Runnable {
      override fun run() {
        // The relief line waits too, so the scared line isn't cut off
        if ((CapriVoice.busy || told != "rest") && SystemClock.uptimeMillis() - scareAt < 9000L) {
          main.postDelayed(this, 250L)
          return
        }
        scared = false
        restUntil = SystemClock.uptimeMillis() + 4000
        refresh()
        // "Phew... never grab me like that again"
        say(CapriReactions.relief(name))
      }
    }, 4500)
  }

  private fun letGo() {
    main.removeCallbacks(pet)
    main.removeCallbacks(scare)
    petVoiceSeen = false
    stopPetFx()
    petting = false
    hand?.visibility = View.GONE
  }

  // Lazy: ViewConfiguration needs the service's context, which exists only once it's created
  private val touch by lazy {
    object : View.OnTouchListener {
      private var downX = 0f
      private var downY = 0f
      private var startX = 0f
      private var startY = 0f
      private val slop = ViewConfiguration.get(this@CapriOverlayService).scaledTouchSlop * 3

      @SuppressLint("ClickableViewAccessibility")
      override fun onTouch(v: View, e: MotionEvent): Boolean {
        when (e.actionMasked) {
          MotionEvent.ACTION_DOWN -> {
            downX = e.rawX
            downY = e.rawY
            startX = posX
            startY = posY
            dragging = false
            lastTouched = SystemClock.uptimeMillis()
            restUntil = lastTouched + 10_000
            // Held still on her: petted (unless she's mid-scare or listening)
            if (!scared && !CapriEars.listening) main.postDelayed(pet, PET_AFTER_MS)
          }
          MotionEvent.ACTION_MOVE -> {
            val dx = e.rawX - downX
            val dy = e.rawY - downY
            if (!dragging && (abs(dx) > slop || abs(dy) > slop)) {
              letGo()
              dragging = true
              behaviour = Behaviour.STILL
              refresh()
              setMood("curious")
              sprite?.translationY = 0f
              showClose(true)
            }
            if (dragging) {
              moveTo(startX + dx, startY + dy)
              updateCloseHover(e.rawX, e.rawY)
            }
          }
          MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
            // Let go before the scare: the desktop's text-only pout
            val pouts = petting && !scared && !dragging
            letGo()
            if (pouts) {
              CapriVoice.stop()
              setVoiceState("talk", CapriReactions.text("pout", "Don't mess up my cyberware, choomba!"), 2500)
            }
            // Put somewhere: she stays there a while
            restUntil = SystemClock.uptimeMillis() + 10_000
            if (behaviour == Behaviour.WALKING) {
              behaviour = Behaviour.STILL
              setMood("standing")
            }
            if (dragging) {
              dragging = false
              val close = overClose
              showClose(false)
              if (close) {
                // Dropped on the ✕: her red "target terminated" eye, then she's gone until the app is opened and left again
                setMood("closed")
                sprite?.translationY = 0f
                closeUp?.glitch()
                main.postDelayed({ stopSelf() }, 1600L)
                return true
              }
              setMood("standing")
              refresh()
              say(CapriReactions.drop(name))
            }
          }
        }
        return true
      }
    }
  }

  private fun showClose(show: Boolean) {
    val close = closeTarget ?: return
    overClose = false
    close.scaleX = 1f
    close.scaleY = 1f
    close.near = false
    close.visibility = if (show) View.VISIBLE else View.GONE
  }

  /** Near the ✕ it grows and fills: let go there and she closes */
  /** The app in front, as last seen */
  fun frontPackage(): String = frontPkg

  private fun updateCloseHover(fingerX: Float, fingerY: Float) {
    val close = closeTarget ?: return
    val cx = posX + size / 2f
    val cy = posY + size / 2f
    val tx = closeParams.x + closeParams.width / 2f
    val ty = closeParams.y + closeParams.height / 2f
    // Either her or your finger over the ✕ counts
    val byHer = Math.hypot((cx - tx).toDouble(), (cy - ty).toDouble())
    val byFinger = Math.hypot((fingerX - tx).toDouble(), (fingerY - ty).toDouble())
    val near = minOf(byHer, byFinger) < dp(130f)
    if (near == overClose) return
    overClose = near
    if (near) close.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
    close.animate().scaleX(if (near) 1.3f else 1f).scaleY(if (near) 1.3f else 1f).setDuration(120).start()
    close.near = near
  }

  // ---------- her own remarks ----------

  fun say(line: String) {
    if (line.isBlank()) return
    main.post {
      if (!wantVisible || root == null || CapriVoice.busy || CapriEars.listening) return@post
      lastLineAt = System.currentTimeMillis()
      val ms = (2500L + line.length * 60L).coerceAtMost(9000L)
      // With her voice on, the app makes the audio; the voice player then drives her face and the box
      val spoken = voice && CapriAppsModule.emitOverlayLine(line)
      if (!spoken) setVoiceState("talk", line, ms.toInt())
    }
  }

  // ---------- which app is in front ----------

  private val poll: Runnable = object : Runnable {
    override fun run() {
      if (root == null) return
      try {
        checkFrontApp()
      } catch (_: Exception) {
      }
      main.postDelayed(this, POLL_MS)
    }
  }

  private fun checkFrontApp() {
    if (!CapriAppsModule.hasUsageAccess(this)) return
    val usm = getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
    val now = System.currentTimeMillis()
    val events = usm.queryEvents(now - 15_000, now)
    val ev = UsageEvents.Event()
    var latest: String? = null
    while (events.hasNextEvent()) {
      events.getNextEvent(ev)
      @Suppress("DEPRECATION")
      if (ev.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND) latest = ev.packageName
    }
    val pkg = latest
    if (pkg != null && pkg != frontPkg) {
      frontPkg = pkg
      frontSince = now
      nextNagAt = now + NAG_EVERY_MS
      if (pkg != packageName) onAppOpened(pkg, now)
    }
    // A long time on the same scroll, video or game app
    if (wantVisible && frontPkg.isNotEmpty() && frontPkg != packageName && now >= nextNagAt) {
      val app = CapriReactions.classify(packageManager, frontPkg)
      nextNagAt = now + NAG_EVERY_MS
      if (app != null && app.kind != CapriReactions.Kind.CHAT && app.kind != CapriReactions.Kind.MUSIC && app.kind != CapriReactions.Kind.OTHER) {
        val minutes = ((now - frontSince) / 60000L).toInt()
        react("long", app, minutes, CapriReactions.longTime(app, minutes, name))
      }
    }
    // Quiet for a long while: something small, rarely
    if (wantVisible && now - lastLineAt > 8 * 60_000L && now - lastIdleLineAt > 8 * 60_000L && Random.nextInt(4) == 0) {
      lastIdleLineAt = now
      react("idle", null, 0, CapriReactions.idle())
    }
  }

  private fun onAppOpened(pkg: String, now: Long) {
    if (!wantVisible) return
    val app = CapriReactions.classify(packageManager, pkg) ?: return
    // Not every time: once per app every 10 minutes, and never two lines back to back
    if (now - (lastLineFor[pkg] ?: 0L) < 10 * 60_000L || now - lastLineAt < 45_000L) return
    lastLineFor[pkg] = now
    main.postDelayed({ react("open", app, 0, CapriReactions.onOpen(app, name)) }, 1200)
  }

  /**
   * Something she could comment on. The app decides if it's worth it and writes the line (so it isn't a script);
   * if the app can't be reached she says the ready-made one.
   */
  private fun react(event: String, app: CapriReactions.App?, minutes: Int, fallback: String) {
    if (!wantVisible || fallback.isBlank()) return
    if (!CapriAppsModule.emitReact(event, app?.name ?: "", app?.kind?.key ?: "", minutes, fallback)) say(fallback)
  }
}
