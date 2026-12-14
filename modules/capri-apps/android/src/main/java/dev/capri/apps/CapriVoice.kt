package dev.capri.apps

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.util.concurrent.Executors
import kotlin.math.sqrt

/**
 * Plays her voice natively, sentence by sentence, so it keeps going while the app is in the background.
 * Each sentence's loudness is measured first (RMS of every 20 ms of the audio): that drives her mouth,
 * and how far the speech box has typed, so both follow the voice itself.
 */
object CapriVoice {
  private const val STEP_MS = 20
  private const val TAG = "CapriVoice"

  private class Part(val path: String, val text: String) {
    /** Loudness per 20 ms, 0..1 of the sentence's loud parts */
    var loud: FloatArray? = null
    /** How many 20 ms steps with sound there were up to each one */
    var voiced: IntArray = IntArray(0)
    var measured = false
  }

  private val main = Handler(Looper.getMainLooper())
  private val worker = Executors.newSingleThreadExecutor()
  private val queue = ArrayDeque<Part>()
  private var player: MediaPlayer? = null
  private var current: Part? = null
  private var session = 0
  private var ended = true

  /** A reply is being made or played */
  var busy = false
    private set
  /** Sound is coming out right now */
  var speaking = false
    private set
  var prompt: String? = null
    private set
  var onDone: ((Int) -> Unit)? = null
  var onChange: (() -> Unit)? = null

  fun begin(id: Int, said: String?) = main.post {
    reset()
    session = id
    prompt = said
    busy = true
    ended = false
    onChange?.invoke()
  }

  fun add(id: Int, path: String, text: String) = main.post {
    if (id != session || !busy) return@post
    val part = Part(path.removePrefix("file://"), text)
    queue.addLast(part)
    worker.execute {
      measure(part)
      main.post {
        part.measured = true
        next()
      }
    }
  }

  /** No more sentences are coming */
  fun end(id: Int) = main.post {
    if (id != session) return@post
    ended = true
    next()
  }

  fun stop() = main.post {
    if (!busy) return@post
    finish()
  }

  private fun reset() {
    player?.release()
    player = null
    current = null
    queue.clear()
    speaking = false
  }

  private fun finish() {
    val id = session
    reset()
    busy = false
    ended = true
    prompt = null
    onChange?.invoke()
    onDone?.invoke(id)
  }

  private fun next() {
    if (!busy || current != null) return
    val part = queue.firstOrNull()
    if (part == null) {
      if (ended) finish()
      return
    }
    if (!part.measured) return
    queue.removeFirst()
    current = part
    val media = MediaPlayer()
    player = media
    try {
      media.setAudioAttributes(
        AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
      )
      media.setDataSource(part.path)
      media.setOnPreparedListener {
        speaking = true
        it.start()
        onChange?.invoke()
      }
      media.setOnCompletionListener { done(it) }
      media.setOnErrorListener { it, _, _ ->
        done(it)
        true
      }
      media.prepareAsync()
    } catch (e: Exception) {
      Log.w(TAG, "could not play a sentence", e)
      done(media)
    }
  }

  private fun done(media: MediaPlayer) {
    if (media !== player) return
    media.release()
    player = null
    current = null
    speaking = false
    onChange?.invoke()
    next()
  }

  private fun position(): Int = try {
    player?.currentPosition ?: 0
  } catch (_: Exception) {
    0
  }

  /** 0 closed, 1 open, 2 wide */
  fun mouth(): Int {
    if (!speaking) return 0
    val loud = current?.loud ?: return ((position() / 110) % 3)
    val v = loud.getOrElse(position() / STEP_MS) { 0f }
    return if (v < 0.14f) 0 else if (v < 0.52f) 1 else 2
  }

  /** The sentence being said, typed as far as the voice has got */
  fun shown(): String {
    val part = current ?: return ""
    if (!speaking) return ""
    val text = part.text
    val total = part.voiced.lastOrNull() ?: 0
    val share = if (total > 0) {
      part.voiced[(position() / STEP_MS).coerceIn(0, part.voiced.size - 1)].toFloat() / total
    } else {
      val length = try {
        player?.duration ?: 0
      } catch (_: Exception) {
        0
      }
      if (length > 0) position().toFloat() / length else 1f
    }
    var count = (text.length * share).toInt().coerceIn(1.coerceAtMost(text.length), text.length)
    while (count < text.length && !text[count].isWhitespace()) count++
    return text.substring(0, count)
  }

  private fun measure(part: Part) {
    val extractor = MediaExtractor()
    var codec: MediaCodec? = null
    try {
      extractor.setDataSource(part.path)
      val track = (0 until extractor.trackCount).first {
        extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
      }
      val format = extractor.getTrackFormat(track)
      extractor.selectTrack(track)
      codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
      codec.configure(format, null, null, 0)
      codec.start()
      var rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
      var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
      var floats = false
      val levels = ArrayList<Float>()
      var sum = 0.0
      var count = 0
      val info = MediaCodec.BufferInfo()
      var inputDone = false
      var stuck = 0
      while (stuck < 200) {
        if (!inputDone) {
          val slot = codec.dequeueInputBuffer(5000)
          if (slot >= 0) {
            val size = extractor.readSampleData(codec.getInputBuffer(slot)!!, 0)
            if (size < 0) {
              codec.queueInputBuffer(slot, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
              inputDone = true
            } else {
              codec.queueInputBuffer(slot, 0, size, extractor.sampleTime, 0)
              extractor.advance()
            }
          }
        }
        val out = codec.dequeueOutputBuffer(info, 5000)
        if (out == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
          val now = codec.outputFormat
          rate = now.getInteger(MediaFormat.KEY_SAMPLE_RATE)
          channels = now.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
          floats = now.containsKey(MediaFormat.KEY_PCM_ENCODING) && now.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
        } else if (out >= 0) {
          stuck = 0
          val buffer = codec.getOutputBuffer(out)!!
          buffer.position(info.offset)
          buffer.limit(info.offset + info.size)
          val window = (rate * channels * STEP_MS / 1000).coerceAtLeast(1)
          val data = buffer.order(java.nio.ByteOrder.nativeOrder())
          while (data.remaining() >= (if (floats) 4 else 2)) {
            val s = if (floats) data.float.toDouble() else data.short / 32768.0
            sum += s * s
            if (++count >= window) {
              levels.add(sqrt(sum / count).toFloat())
              sum = 0.0
              count = 0
            }
          }
          codec.releaseOutputBuffer(out, false)
          if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
        } else {
          stuck++
        }
      }
      if (levels.isEmpty()) return
      // Relative to the sentence's loud parts (95th percentile), so a quiet voice moves her mouth too
      val sorted = levels.sorted()
      val top = sorted[((sorted.size - 1) * 0.95f).toInt()].coerceAtLeast(0.01f)
      val loud = FloatArray(levels.size) { (levels[it] / top).coerceAtMost(1f) }
      var running = 0
      part.voiced = IntArray(loud.size) {
        if (loud[it] > 0.1f) running++
        running
      }
      part.loud = loud
    } catch (e: Exception) {
      Log.w(TAG, "could not measure a sentence", e)
    } finally {
      try {
        codec?.release()
      } catch (_: Exception) {
      }
      extractor.release()
    }
  }
}
