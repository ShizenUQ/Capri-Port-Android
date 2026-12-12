package dev.capri.apps

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.util.Base64
import android.util.DisplayMetrics
import android.util.Log
import java.io.ByteArrayOutputStream

/**
 * Her eyes: one screen capture the user approved, kept open while the notification shows. A small copy of
 * the latest frame is all that is kept. Nothing is sent anywhere from here: the app asks for a picture
 * when it needs one (when the user speaks to her, or in watch mode), and pictures are refused while a
 * private app is in front (banks, wallets, password managers, plus whatever the user adds).
 */
class CapriEyes : Service() {
  companion object {
    private const val TAG = "CapriEyes"
    private const val CHANNEL = "capri_eyes"
    private const val NOTIFICATION_ID = 4713
    private const val ACTION_STOP = "dev.capri.apps.eyes.STOP"
    private const val ACTION_PAUSE = "dev.capri.apps.eyes.PAUSE"
    private const val MAX_SIDE = 960

    /** Packages that are never captured: any package containing one of these words */
    private val PRIVATE = listOf(
      "bank", "wallet", "gcash", "paymaya", "maya", "paypal", "authenticator", "password", "bitwarden", "keepass",
      "lastpass", "1password", "dashlane", "vault", "crypto", "binance", "coinbase", "bdo", "bpi", "unionbank",
      "landbank", "metrobank", "otp", "securitycenter", "packageinstaller", "permissioncontroller"
    )

    @Volatile var instance: CapriEyes? = null
    @Volatile var running = false
      private set
    @Volatile var paused = false
      private set
    @Volatile var skip: List<String> = emptyList()

    fun start(context: Context, resultCode: Int, data: Intent, title: String, text: String, pause: String, stop: String): Boolean = try {
      val intent = Intent(context, CapriEyes::class.java)
        .putExtra("code", resultCode)
        .putExtra("data", data)
        .putExtra("title", title)
        .putExtra("text", text)
        .putExtra("pause", pause)
        .putExtra("stop", stop)
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(intent) else context.startService(intent)
      true
    } catch (e: Exception) {
      Log.w(TAG, "could not start the capture", e)
      false
    }

    fun stop(context: Context) {
      context.stopService(Intent(context, CapriEyes::class.java))
    }

    fun isPrivate(pkg: String): Boolean {
      val p = pkg.lowercase()
      return p.isEmpty() || PRIVATE.any { p.contains(it) } || skip.any { it.isNotBlank() && p.contains(it.lowercase()) }
    }

    /** The app in front: tracked by the floating Capri, else the most recently used one */
    fun front(context: Context): String {
      val tracked = CapriOverlayService.instance?.frontPackage().orEmpty()
      if (tracked.isNotEmpty()) return tracked
      return try {
        val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val now = System.currentTimeMillis()
        usm.queryUsageStats(UsageStatsManager.INTERVAL_BEST, now - 3_600_000L, now)
          ?.filter { it.packageName != context.packageName }
          ?.maxByOrNull { it.lastTimeUsed }?.packageName.orEmpty()
      } catch (_: Exception) {
        ""
      }
    }

    fun label(context: Context, pkg: String): String = try {
      val pm = context.packageManager
      pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    } catch (_: Exception) {
      pkg
    }

    /** The latest picture as a small JPEG in base64, or null (nothing yet, paused, or a private app in front) */
    fun grab(maxSide: Int, quality: Int): String? = instance?.grabNow(maxSide, quality)

    fun watch(everySec: Int, heartbeatSec: Int) {
      instance?.startWatch(everySec, heartbeatSec)
    }

    fun unwatch() {
      instance?.stopWatch()
    }
  }

  private val main = Handler(Looper.getMainLooper())
  private var worker: HandlerThread? = null
  private var work: Handler? = null
  private var projection: MediaProjection? = null
  private var display: VirtualDisplay? = null
  private var reader: ImageReader? = null
  private var latest: Image? = null
  private val lock = Any()
  private var width = 0
  private var height = 0
  private var strings = arrayOf("", "", "", "")

  // watching
  private var everyMs = 0L
  private var heartbeatMs = 25_000L
  private var lastDue = 0L
  private var previous: IntArray? = null
  private val watchTick = object : Runnable {
    override fun run() {
      if (everyMs <= 0) return
      try {
        tick()
      } catch (e: Exception) {
        Log.w(TAG, "watch step failed", e)
      }
      work?.postDelayed(this, everyMs)
    }
  }

  override fun onBind(intent: Intent?): IBinder? = null

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    if (intent == null) {
      stopSelf()
      return START_NOT_STICKY
    }
    when (intent.action) {
      ACTION_STOP -> {
        stopSelf()
        return START_NOT_STICKY
      }
      ACTION_PAUSE -> {
        if (!running) {
          stopSelf()
          return START_NOT_STICKY
        }
        paused = !paused
        notify(buildNotification())
        CapriAppsModule.emitEyesState()
        return START_NOT_STICKY
      }
    }
    if (projection != null) return START_NOT_STICKY
    strings = arrayOf(
      intent.getStringExtra("title") ?: "Capri",
      intent.getStringExtra("text") ?: "",
      intent.getStringExtra("pause") ?: "Pause",
      intent.getStringExtra("stop") ?: "Stop"
    )
    val code = intent.getIntExtra("code", 0)
    @Suppress("DEPRECATION")
    val data = intent.getParcelableExtra<Intent>("data")
    if (data == null) {
      stopSelf()
      return START_NOT_STICKY
    }
    try {
      // Android wants the notification up before the capture is created
      val note = buildNotification()
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        startForeground(NOTIFICATION_ID, note, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
      } else {
        startForeground(NOTIFICATION_ID, note)
      }
      worker = HandlerThread("capri-eyes").also { it.start() }
      work = Handler(worker!!.looper)
      val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
      val p = manager.getMediaProjection(code, data)
      if (p == null) {
        stopSelf()
        return START_NOT_STICKY
      }
      projection = p
      // Android 14 wants this before the display is made; it also tells us when the user stops sharing
      p.registerCallback(object : MediaProjection.Callback() {
        override fun onStop() {
          main.post { stopSelf() }
        }
      }, main)
      val size = screenSize()
      width = size.first
      height = size.second
      val r = newReader(width, height)
      reader = r
      display = p.createVirtualDisplay("capri-eyes", width, height, screenDpi(), DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, r.surface, null, work)
      running = true
      paused = false
      instance = this
      CapriAppsModule.emitEyesState()
    } catch (e: Exception) {
      Log.w(TAG, "capture failed to start", e)
      stopSelf()
    }
    return START_NOT_STICKY
  }

  private fun screenDpi(): Int = resources.displayMetrics.densityDpi

  /** The screen in pixels, shrunk so its long side is MAX_SIDE */
  private fun screenSize(): Pair<Int, Int> {
    val dm = getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
    val m = DisplayMetrics()
    @Suppress("DEPRECATION")
    dm.getDisplay(0).getRealMetrics(m)
    val scale = MAX_SIDE.toFloat() / maxOf(m.widthPixels, m.heightPixels)
    return Pair(maxOf(2, (m.widthPixels * scale).toInt() and 1.inv()), maxOf(2, (m.heightPixels * scale).toInt() and 1.inv()))
  }

  private fun newReader(w: Int, h: Int): ImageReader {
    val r = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 3)
    // Only the newest frame is kept; the rest are let go at once
    r.setOnImageAvailableListener({ src ->
      try {
        val image = src.acquireLatestImage() ?: return@setOnImageAvailableListener
        synchronized(lock) {
          latest?.close()
          latest = image
        }
      } catch (_: Exception) {
      }
    }, work)
    return r
  }

  /** The phone was turned: a new size for the picture */
  private fun ensureSize() {
    val size = screenSize()
    if (size.first == width && size.second == height) return
    val d = display ?: return
    synchronized(lock) {
      latest?.close()
      latest = null
      val old = reader
      width = size.first
      height = size.second
      val r = newReader(width, height)
      reader = r
      d.resize(width, height, screenDpi())
      d.surface = r.surface
      old?.close()
      previous = null
    }
  }

  private fun toBitmap(image: Image): Bitmap {
    val plane = image.planes[0]
    val padded = plane.rowStride / plane.pixelStride
    val bmp = Bitmap.createBitmap(padded, image.height, Bitmap.Config.ARGB_8888)
    plane.buffer.rewind()
    bmp.copyPixelsFromBuffer(plane.buffer)
    return if (padded == image.width) bmp else Bitmap.createBitmap(bmp, 0, 0, image.width, image.height).also { bmp.recycle() }
  }

  fun grabNow(maxSide: Int, quality: Int): String? {
    if (!running || paused) return null
    if (isPrivate(front(this))) return null
    return try {
      ensureSize()
      val bmp = synchronized(lock) { latest?.let { toBitmap(it) } } ?: return null
      val scale = minOf(1f, maxSide.toFloat() / maxOf(bmp.width, bmp.height))
      val out = if (scale < 1f) Bitmap.createScaledBitmap(bmp, (bmp.width * scale).toInt(), (bmp.height * scale).toInt(), true) else bmp
      val bytes = ByteArrayOutputStream()
      out.compress(Bitmap.CompressFormat.JPEG, quality.coerceIn(30, 95), bytes)
      if (out !== bmp) out.recycle()
      bmp.recycle()
      Base64.encodeToString(bytes.toByteArray(), Base64.NO_WRAP)
    } catch (e: Exception) {
      Log.w(TAG, "could not take the picture", e)
      null
    }
  }

  // ---------- watching: a cheap look every few seconds, the app decides what is worth a real one ----------

  fun startWatch(everySec: Int, heartbeatSec: Int) {
    stopWatch()
    everyMs = everySec.coerceIn(2, 60) * 1000L
    heartbeatMs = heartbeatSec.coerceIn(10, 300) * 1000L
    lastDue = SystemClock.uptimeMillis()
    work?.postDelayed(watchTick, everyMs)
  }

  fun stopWatch() {
    everyMs = 0
    work?.removeCallbacks(watchTick)
    previous = null
  }

  /** How much the screen changed since the last look (0 to 1), from 48 x 27 sample points */
  private fun tick() {
    if (!running || paused) return
    val pkg = front(this)
    if (pkg == packageName || isPrivate(pkg)) {
      previous = null
      return
    }
    ensureSize()
    val sample = IntArray(48 * 27)
    val ok = synchronized(lock) {
      val image = latest ?: return@synchronized false
      val plane = image.planes[0]
      val buf = plane.buffer
      for (j in 0 until 27) for (i in 0 until 48) {
        val x = (i * (image.width - 1)) / 47
        val y = (j * (image.height - 1)) / 26
        val at = y * plane.rowStride + x * plane.pixelStride
        val r = buf.get(at).toInt() and 0xFF
        val g = buf.get(at + 1).toInt() and 0xFF
        val b = buf.get(at + 2).toInt() and 0xFF
        sample[j * 48 + i] = (r * 3 + g * 6 + b) / 10
      }
      true
    }
    if (!ok) return
    val before = previous
    previous = sample
    var diff = 0f
    if (before != null) {
      var total = 0L
      for (n in sample.indices) total += Math.abs(sample[n] - before[n])
      diff = total / (sample.size * 255f)
    }
    val now = SystemClock.uptimeMillis()
    val due = now - lastDue >= heartbeatMs
    if (due) lastDue = now
    if (diff > 0.02f || due) CapriAppsModule.emitEyes(label(this, pkg), pkg, diff, due)
  }

  // ---------- notification ----------

  private fun buildNotification(): Notification {
    val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      manager.createNotificationChannel(NotificationChannel(CHANNEL, strings[0], NotificationManager.IMPORTANCE_LOW))
    }
    val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    val stop = PendingIntent.getService(this, 1, Intent(this, CapriEyes::class.java).setAction(ACTION_STOP), flags)
    val pause = PendingIntent.getService(this, 2, Intent(this, CapriEyes::class.java).setAction(ACTION_PAUSE), flags)
    val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) Notification.Builder(this, CHANNEL) else Notification.Builder(this)
    return builder
      .setSmallIcon(applicationInfo.icon)
      .setContentTitle(strings[0])
      .setContentText(strings[1])
      .setOngoing(true)
      .addAction(Notification.Action.Builder(null, if (paused) "▶ ${strings[2]}" else "⏸ ${strings[2]}", pause).build())
      .addAction(Notification.Action.Builder(null, strings[3], stop).build())
      .build()
  }

  private fun notify(n: Notification) {
    (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).notify(NOTIFICATION_ID, n)
  }

  override fun onDestroy() {
    stopWatch()
    running = false
    paused = false
    instance = null
    try {
      display?.release()
      projection?.stop()
    } catch (_: Exception) {
    }
    synchronized(lock) {
      latest?.close()
      latest = null
    }
    reader?.close()
    worker?.quitSafely()
    display = null
    projection = null
    reader = null
    CapriAppsModule.emitEyesState()
    super.onDestroy()
  }
}
