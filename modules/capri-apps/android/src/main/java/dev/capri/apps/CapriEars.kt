package dev.capri.apps

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import java.io.File

/**
 * Say "Capri", hands free. The wake words are spotted on the phone itself (Vosk, no internet, nothing
 * recorded or sent). Once heard, the phone's speech recognition takes the one sentence that follows.
 * Android shows a notification and its microphone dot the whole time.
 */
class CapriEars : Service() {
  companion object {
    private const val TAG = "CapriEars"
    private const val CHANNEL = "capri_ears"
    private const val NOTIFICATION_ID = 4712
    private const val ACTION_STOP = "dev.capri.apps.ears.STOP"
    private const val RATE = 16000
    private const val ASSETS = "model-en"
    /** Nothing heard for this long and she drops it */
    private const val SILENCE_MS = 3000L

    /** Taking down the sentence after her name */
    @Volatile var listening = false
      private set
    @Volatile var partial = ""
      private set
    /** How loud you are right now, 0 to 100, for the level bars */
    @Volatile var level = 0
      private set
    @Volatile var running = false
      private set

    fun start(context: Context, locale: String): Boolean = try {
      val intent = Intent(context, CapriEars::class.java).putExtra("locale", locale)
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(intent) else context.startService(intent)
      true
    } catch (e: Exception) {
      Log.w(TAG, "could not start listening", e)
      false
    }

    fun stop(context: Context) {
      context.stopService(Intent(context, CapriEars::class.java))
    }
  }

  private val main = Handler(Looper.getMainLooper())
  private var locale = "en-US"
  private var thread: Thread? = null
  @Volatile private var alive = false
  private var recognizer: SpeechRecognizer? = null

  override fun onBind(intent: Intent?): IBinder? = null

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    if (intent == null || intent.action == ACTION_STOP) {
      stopSelf()
      return START_NOT_STICKY
    }
    locale = intent.getStringExtra("locale") ?: locale
    try {
      goForeground()
    } catch (e: Exception) {
      // Android refuses the microphone to an app that isn't on screen
      Log.w(TAG, "no microphone from the background", e)
      stopSelf()
      return START_NOT_STICKY
    }
    running = true
    if (thread == null && !listening) listenForName()
    return START_NOT_STICKY
  }

  override fun onDestroy() {
    running = false
    stopSpotting()
    recognizer?.destroy()
    recognizer = null
    listening = false
    CapriOverlayService.instance?.refresh()
    main.removeCallbacksAndMessages(null)
    super.onDestroy()
  }

  private fun goForeground() {
    val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && nm.getNotificationChannel(CHANNEL) == null) {
      nm.createNotificationChannel(NotificationChannel(CHANNEL, "Capri", NotificationManager.IMPORTANCE_LOW))
    }
    val stop = PendingIntent.getService(this, 3, Intent(this, CapriEars::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE)
    val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) Notification.Builder(this, CHANNEL) else @Suppress("DEPRECATION") Notification.Builder(this)
    val notification = builder
      .setSmallIcon(applicationInfo.icon)
      .setContentTitle("Capri")
      .setContentText(CapriReactions.text("earsText", "Listening for her name"))
      .setOngoing(true)
      .addAction(Notification.Action.Builder(android.graphics.drawable.Icon.createWithResource(this, applicationInfo.icon), CapriReactions.text("earsStop", "Stop listening"), stop).build())
      .build()
    if (Build.VERSION.SDK_INT >= 30) startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
    else startForeground(NOTIFICATION_ID, notification)
  }

  /** The speech model ships inside the app and is unpacked once */
  private fun model(): String {
    val target = File(filesDir, ASSETS)
    val done = File(target, ".unpacked")
    if (done.exists()) return target.path
    fun copy(path: String, to: File) {
      val inside = assets.list(path) ?: emptyArray()
      if (inside.isEmpty()) {
        assets.open(path).use { input -> to.outputStream().use { input.copyTo(it) } }
      } else {
        to.mkdirs()
        for (name in inside) copy("$path/$name", File(to, name))
      }
    }
    target.deleteRecursively()
    copy(ASSETS, target)
    done.createNewFile()
    return target.path
  }

  private fun stopSpotting() {
    alive = false
    thread?.join(1500)
    thread = null
  }

  @SuppressLint("MissingPermission")
  private fun listenForName() {
    alive = true
    thread = Thread {
      var record: AudioRecord? = null
      var model: Model? = null
      var spotter: Recognizer? = null
      var heard = false
      try {
        model = Model(model())
        spotter = Recognizer(model, RATE.toFloat(), "[\"capri\", \"[unk]\"]")
        val least = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        record = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(least, RATE))
        record.startRecording()
        val buffer = ShortArray(RATE / 5)
        var quietUntil = 0L
        while (alive) {
          val read = record.read(buffer, 0, buffer.size)
          if (read <= 0) {
            Thread.sleep(200)
            continue
          }
          // Not while she's talking: she'd hear herself
          if (CapriVoice.speaking) quietUntil = SystemClock.uptimeMillis() + 700
          if (SystemClock.uptimeMillis() < quietUntil) {
            spotter.reset()
            continue
          }
          val said = if (spotter.acceptWaveForm(buffer, read)) JSONObject(spotter.result).optString("text")
          else JSONObject(spotter.partialResult).optString("partial")
          if (said.contains("capri")) {
            heard = true
            break
          }
        }
      } catch (e: Throwable) {
        Log.e(TAG, "listening for her name failed", e)
        main.post { stopSelf() }
      } finally {
        try {
          record?.stop()
        } catch (_: Exception) {
        }
        record?.release()
        spotter?.close()
        model?.close()
      }
      if (heard && alive) main.post { takeDown() }
    }.also { it.start() }
  }

  private fun takeDown() {
    thread = null
    if (!running || !SpeechRecognizer.isRecognitionAvailable(this)) {
      Log.w(TAG, "this phone has no speech recognition")
      if (running) listenForName()
      return
    }
    listening = true
    partial = ""
    level = 0
    CapriVoice.stop()
    CapriOverlayService.instance?.refresh()
    val ears = SpeechRecognizer.createSpeechRecognizer(this)
    recognizer = ears
    fun finish(text: String?) {
      if (recognizer !== ears) return
      recognizer = null
      main.post { ears.destroy() }
      listening = false
      partial = ""
      if (!text.isNullOrBlank()) CapriAppsModule.emitWake(text)
      CapriOverlayService.instance?.refresh()
      // The mic needs a moment to be free again
      main.postDelayed({ if (running && thread == null && !listening) listenForName() }, 600)
    }
    val startedAt = SystemClock.uptimeMillis()
    var lastChange = startedAt
    var lastSeen = ""
    // What she has so far: an error or a timeout after you spoke must not throw your words away
    fun best(results: Bundle?): String? =
      results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.takeIf { it.isNotBlank() } ?: partial.takeIf { it.isNotBlank() }
    ears.setRecognitionListener(object : RecognitionListener {
      override fun onPartialResults(results: Bundle?) {
        val now = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull() ?: return
        partial = now
        if (now != lastSeen) {
          lastSeen = now
          lastChange = SystemClock.uptimeMillis()
          CapriOverlayService.instance?.refresh()
        }
      }
      override fun onResults(results: Bundle?) = finish(best(results))
      override fun onError(error: Int) = finish(best(null))
      override fun onReadyForSpeech(params: Bundle?) {
        // The 3 seconds start when she is really listening
        lastChange = SystemClock.uptimeMillis()
      }
      override fun onBeginningOfSpeech() {
        lastChange = SystemClock.uptimeMillis()
      }
      override fun onRmsChanged(rmsdB: Float) {
        // About -2 (quiet) to 10 (loud) on most phones
        level = (((rmsdB + 2f) / 12f) * 100f).toInt().coerceIn(0, 100)
      }
      override fun onBufferReceived(buffer: ByteArray?) {}
      override fun onEndOfSpeech() {}
      override fun onEvent(eventType: Int, params: Bundle?) {}
    })
    ears.startListening(
      Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
        .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        .putExtra(RecognizerIntent.EXTRA_LANGUAGE, locale)
        .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1500L)
        .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1200L)
        .putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, packageName)
    )
    // The watch: 3 seconds of nothing heard and she drops it; words and then quiet, she answers with what she has
    val watch = object : Runnable {
      override fun run() {
        if (recognizer !== ears) return
        val now = SystemClock.uptimeMillis()
        val quiet = now - lastChange
        when {
          partial.isBlank() && quiet >= SILENCE_MS -> finish(null)
          partial.isNotBlank() && quiet >= SILENCE_MS -> finish(partial)
          now - startedAt >= 20_000 -> finish(partial.takeIf { it.isNotBlank() })
          else -> main.postDelayed(this, 250)
        }
      }
    }
    main.postDelayed(watch, 250)
  }
}
