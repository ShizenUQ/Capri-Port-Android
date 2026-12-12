package dev.capri.apps

import android.app.Activity
import android.app.AppOpsManager
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.app.SearchManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import expo.modules.kotlin.Promise
import android.os.Process
import android.provider.AlarmClock
import android.provider.Settings
import android.provider.MediaStore
import expo.modules.kotlin.exception.Exceptions
import expo.modules.kotlin.modules.Module
import expo.modules.kotlin.modules.ModuleDefinition

/**
 * What the phone side of Capri needs from Android that Expo doesn't give: the apps that can be opened
 * (so "open Duolingo" works for any installed app, not only a fixed list) and the clock app's timer
 * and alarm. Package visibility comes from the MAIN/LAUNCHER query the config plugin adds.
 */
class CapriAppsModule : Module() {
  private val context: Context
    get() = appContext.reactContext ?: throw Exceptions.ReactContextLost()

  override fun definition() = ModuleDefinition {
    Name("CapriApps")

    /** A line the floating Capri says: the app speaks it with her real voice */
    Events("onOverlayLine", "onVoiceDone", "onWake", "onReact", "onEyes", "onEyesState")

    OnCreate {
      instance = this@CapriAppsModule
      CapriVoice.onDone = { id -> emit("onVoiceDone", mapOf("id" to id)) }
    }
    OnDestroy { if (instance === this@CapriAppsModule) instance = null }

    /** Every app with an icon in the launcher: its name as the user sees it, and its package */
    AsyncFunction("listLaunchableApps") {
      val pm = context.packageManager
      val query = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
      val seen = HashSet<String>()
      pm.queryIntentActivities(query, 0).mapNotNull { info ->
        val pkg = info.activityInfo?.packageName ?: return@mapNotNull null
        if (pkg == context.packageName || !seen.add(pkg)) return@mapNotNull null
        mapOf("label" to info.loadLabel(pm).toString(), "packageName" to pkg)
      }
    }

    /** Opens an installed app by package: false when it isn't there */
    Function("openApp") { packageName: String ->
      val intent = context.packageManager.getLaunchIntentForPackage(packageName) ?: return@Function false
      intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      try {
        context.startActivity(intent)
        true
      } catch (e: ActivityNotFoundException) {
        false
      }
    }

    Function("isInstalled") { packageName: String ->
      try {
        context.packageManager.getPackageInfo(packageName, 0)
        true
      } catch (e: PackageManager.NameNotFoundException) {
        false
      }
    }

    /** A countdown in the phone's clock app, started without asking */
    Function("setTimer") { seconds: Int, label: String? ->
      val intent = Intent(AlarmClock.ACTION_SET_TIMER)
        .putExtra(AlarmClock.EXTRA_LENGTH, seconds)
        .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      if (!label.isNullOrBlank()) intent.putExtra(AlarmClock.EXTRA_MESSAGE, label)
      startOrFalse(intent)
    }

    /** An alarm in the phone's clock app at hour:minutes (24 h) */
    Function("setAlarm") { hour: Int, minutes: Int, label: String? ->
      val intent = Intent(AlarmClock.ACTION_SET_ALARM)
        .putExtra(AlarmClock.EXTRA_HOUR, hour)
        .putExtra(AlarmClock.EXTRA_MINUTES, minutes)
        .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      if (!label.isNullOrBlank()) intent.putExtra(AlarmClock.EXTRA_MESSAGE, label)
      startOrFalse(intent)
    }

    /** "Play X": the music app finds it and starts playing, no search screen in between */
    Function("playFromSearch") { query: String, packageName: String ->
      val intent = Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH)
        .setPackage(packageName)
        .putExtra(MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/*")
        .putExtra(SearchManager.QUERY, query)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      if (intent.resolveActivity(context.packageManager) == null) return@Function false
      startOrFalse(intent)
    }

    // ---------- Capri floating over other apps (CapriOverlayService) ----------

    /** "Display over other apps", granted by the user in settings */
    Function("canDrawOverlays") {
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) Settings.canDrawOverlays(context) else true
    }

    /** Usage access: lets her know which app is in front (only its name) */
    Function("hasUsageAccess") { hasUsageAccess(context) }

    Function("openOverlaySettings") {
      startOrFalse(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    Function("openUsageSettings") {
      startOrFalse(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** Starts her service (hidden while the app is open) or updates how she talks */
    Function("startOverlay") { lang: String, name: String, voice: Boolean, visible: Boolean, lines: String ->
      val running = CapriOverlayService.instance
      if (running != null) {
        running.configure(lang, name, voice, lines)
        running.setVisible(visible)
        return@Function true
      }
      try {
        CapriOverlayService.start(context, lang, name, voice, visible, lines)
        true
      } catch (e: Exception) {
        // Android may refuse to start it from the background: it starts the next time the app opens
        false
      }
    }

    Function("stopOverlay") { CapriOverlayService.stop(context) }

    /** The app came to the front (hide her) or was left (show her) */
    Function("setOverlayVisible") { visible: Boolean ->
      CapriOverlayService.instance?.setVisible(visible) != null
    }

    Function("overlaySay") { line: String -> CapriOverlayService.instance?.say(line) }

    /** "rest", "think" or "talk": what her voice is doing, for the floating Capri */
    Function("overlayState") { state: String, text: String?, maxMs: Int ->
      CapriOverlayService.instance?.setVoiceState(state, text, maxMs)
    }

    // ---------- her voice (CapriVoice) ----------

    Function("voiceBegin") { id: Int, prompt: String? ->
      CapriVoice.begin(id, prompt)
    }
    Function("voiceAdd") { id: Int, uri: String, text: String -> CapriVoice.add(id, uri, text) }
    Function("voiceEnd") { id: Int -> CapriVoice.end(id) }
    Function("voiceStop") { CapriVoice.stop() }

    // ---------- touch and "Hey Capri" ----------

    Function("isTouchThrough") { CapriOverlayService.isTouchThrough(context) }
    Function("setTouchThrough") { on: Boolean -> CapriOverlayService.setTouchThrough(context, on) }
    Function("isWalk") { CapriOverlayService.isWalk(context) }
    Function("setWalk") { on: Boolean -> CapriOverlayService.setWalk(context, on) }
    Function("getOverlaySize") { CapriOverlayService.getScale(context).toDouble() }
    Function("setOverlaySize") { scale: Double -> CapriOverlayService.setScale(context, scale.toFloat()) }
    Function("startEars") { locale: String -> CapriEars.start(context, locale) }
    Function("stopEars") { CapriEars.stop(context) }

    // ---------- her eyes (CapriEyes) ----------

    /** Asks Android for the screen capture (the user approves it) and starts it. True when approved */
    AsyncFunction("requestCapture") { title: String, text: String, pause: String, stop: String, promise: Promise ->
      val activity = appContext.currentActivity
      if (activity == null || CapriEyes.running) {
        promise.resolve(CapriEyes.running)
        return@AsyncFunction
      }
      pendingCapture = promise
      captureStrings = arrayOf(title, text, pause, stop)
      val manager = activity.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
      // Android 14 lets the user share one app only: ask for the whole screen
      val intent = if (Build.VERSION.SDK_INT >= 34) {
        manager.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
      } else {
        manager.createScreenCaptureIntent()
      }
      activity.startActivityForResult(intent, REQ_CAPTURE)
    }

    OnActivityResult { _, payload ->
      if (payload.requestCode != REQ_CAPTURE) return@OnActivityResult
      val promise = pendingCapture
      pendingCapture = null
      val data = payload.data
      if (payload.resultCode == Activity.RESULT_OK && data != null) {
        val s = captureStrings
        promise?.resolve(CapriEyes.start(context, payload.resultCode, data, s[0], s[1], s[2], s[3]))
      } else {
        promise?.resolve(false)
      }
    }

    Function("stopEyes") { CapriEyes.stop(context) }
    Function("eyesRunning") { CapriEyes.running }
    Function("eyesPaused") { CapriEyes.paused }
    Function("eyesWatch") { everySec: Int, heartbeatSec: Int -> CapriEyes.watch(everySec, heartbeatSec) }
    Function("eyesUnwatch") { CapriEyes.unwatch() }
    Function("eyesSkip") { list: List<String> -> CapriEyes.skip = list }

    /** A small picture of the screen as base64 JPEG, or null (not running, paused or a private app is in front) */
    AsyncFunction("eyesGrab") { maxSide: Int, quality: Int, promise: Promise ->
      Thread { promise.resolve(CapriEyes.grab(maxSide, quality)) }.start()
    }

    /** The app in front: its name, its package and whether it is private (never captured) */
    Function("frontApp") {
      val pkg = CapriEyes.front(context)
      mapOf("pkg" to pkg, "label" to if (pkg.isEmpty()) "" else CapriEyes.label(context, pkg), "private" to CapriEyes.isPrivate(pkg))
    }

    /** A wait that still ends while the app is in the background (JavaScript timers stop there) */
    AsyncFunction("sleep") { ms: Int, promise: Promise ->
      Handler(Looper.getMainLooper()).postDelayed({ promise.resolve(null) }, ms.toLong())
    }
  }

  companion object {
    @Volatile var instance: CapriAppsModule? = null

    private fun emit(event: String, body: Map<String, Any>) {
      try {
        instance?.sendEvent(event, body)
      } catch (_: Exception) {
      }
    }

    @Volatile private var pendingCapture: Promise? = null
    @Volatile private var captureStrings = arrayOf("", "", "", "")
    private const val REQ_CAPTURE = 7411

    fun emitEyes(app: String, pkg: String, diff: Float, due: Boolean) =
      emit("onEyes", mapOf("app" to app, "pkg" to pkg, "diff" to diff.toDouble(), "due" to due))

    fun emitEyesState() = emit("onEyesState", mapOf("running" to CapriEyes.running, "paused" to CapriEyes.paused))

    /** What was said after "Hey Capri" */
    fun emitWake(text: String) = emit("onWake", mapOf("text" to text))

    /** An app opened, a long session or a quiet while: the app decides if she says anything. False when it isn't there */
    fun emitReact(event: String, app: String, kind: String, minutes: Int, fallback: String): Boolean {
      val module = instance ?: return false
      return try {
        module.sendEvent("onReact", mapOf("event" to event, "app" to app, "kind" to kind, "minutes" to minutes, "fallback" to fallback))
        true
      } catch (_: Exception) {
        false
      }
    }

    /** False when the app isn't there to speak it */
    fun emitOverlayLine(line: String): Boolean {
      val module = instance ?: return false
      return try {
        module.sendEvent("onOverlayLine", mapOf("text" to line))
        true
      } catch (_: Exception) {
        false
      }
    }

    fun hasUsageAccess(context: Context): Boolean {
      val ops = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
      val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
      } else {
        @Suppress("DEPRECATION")
        ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
      }
      return mode == AppOpsManager.MODE_ALLOWED
    }
  }

  private fun startOrFalse(intent: Intent): Boolean =
    try {
      context.startActivity(intent)
      true
    } catch (e: ActivityNotFoundException) {
      false
    } catch (e: SecurityException) {
      false
    }
}
