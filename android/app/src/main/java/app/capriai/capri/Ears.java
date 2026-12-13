package app.capriai.capri;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.util.Log;
import java.io.File;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import org.json.JSONObject;
import org.vosk.Model;
import org.vosk.Recognizer;

/**
 * Say "Capri", hands free, while she floats over your other apps. The name is spotted on the phone itself (Vosk,
 * no internet, nothing recorded or sent). Once heard, the phone's speech recognition takes the one sentence that
 * follows and gives it to the chat. No words for 3 seconds and she drops it. Android shows a notification and its
 * microphone dot the whole time.
 */
public final class Ears extends Service {
    private static final String TAG = "CapriEars";
    private static final String CHANNEL = "capri_ears";
    private static final int NOTIFICATION_ID = 4712;
    private static final String ACTION_STOP = "app.capriai.capri.ears.STOP";
    private static final String PREFS = "capri-ears";
    private static final int RATE = 16000;
    private static final String ASSETS = "model-en";
    /** Nothing heard for this long and she drops it */
    private static final long SILENCE_MS = 3000L;

    static volatile boolean listening;
    static volatile boolean running;

    private final Handler main = new Handler(Looper.getMainLooper());
    private Thread thread;
    private volatile boolean alive;
    private SpeechRecognizer recognizer;
    private String partial = "";

    // ---------- the switch in SETTINGS ----------

    static boolean wanted(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("on", false);
    }

    static void want(Context context, boolean on) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("on", on).apply();
        if (!on) {
            stop(context);
        }
    }

    static boolean allowed(Context context) {
        return context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
    }

    static boolean start(Context context) {
        if (!wanted(context) || !allowed(context)) {
            return false;
        }
        try {
            context.startForegroundService(new Intent(context, Ears.class));
            return true;
        } catch (RuntimeException error) {
            Log.w(TAG, "could not start listening", error);
            return false;
        }
    }

    static void stop(Context context) {
        context.stopService(new Intent(context, Ears.class));
    }

    // ---------- the service ----------

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            want(this, false);
            stopSelf();
            return START_NOT_STICKY;
        }
        try {
            goForeground();
        } catch (RuntimeException error) {
            // Android refuses the microphone to an app that isn't allowed it right now
            Log.w(TAG, "no microphone from the background", error);
            stopSelf();
            return START_NOT_STICKY;
        }
        running = true;
        if (thread == null && !listening) {
            listenForName();
        }
        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        running = false;
        stopSpotting();
        if (recognizer != null) {
            recognizer.destroy();
            recognizer = null;
        }
        if (listening) {
            listening = false;
            BubbleService.waiting(false);
        }
        main.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    private void goForeground() {
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Capri listening", NotificationManager.IMPORTANCE_LOW));
        }
        PendingIntent stop = PendingIntent.getService(this, 3, new Intent(this, Ears.class).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE);
        Notification notification = new Notification.Builder(this, CHANNEL)
            .setSmallIcon(getApplicationInfo().icon)
            .setContentTitle("Capri")
            .setContentText("Listening for her name")
            .setOngoing(true)
            .addAction(new Notification.Action.Builder(android.graphics.drawable.Icon.createWithResource(this, getApplicationInfo().icon), "Stop listening", stop).build())
            .build();
        if (Build.VERSION.SDK_INT >= 30) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE);
        } else {
            startForeground(NOTIFICATION_ID, notification);
        }
    }

    /** The speech model ships inside the app and is unpacked once */
    private String model() throws Exception {
        File target = new File(getFilesDir(), ASSETS);
        File done = new File(target, ".unpacked");
        if (done.exists()) {
            return target.getPath();
        }
        deleteAll(target);
        copy(ASSETS, target);
        done.createNewFile();
        return target.getPath();
    }

    private void copy(String path, File to) throws Exception {
        String[] inside = getAssets().list(path);
        if (inside == null || inside.length == 0) {
            try (InputStream in = getAssets().open(path); OutputStream out = new java.io.FileOutputStream(to)) {
                byte[] buffer = new byte[65536];
                int n;
                while ((n = in.read(buffer)) > 0) {
                    out.write(buffer, 0, n);
                }
            }
        } else {
            to.mkdirs();
            for (String name : inside) {
                copy(path + "/" + name, new File(to, name));
            }
        }
    }

    private static void deleteAll(File file) {
        File[] kids = file.listFiles();
        if (kids != null) {
            for (File kid : kids) {
                deleteAll(kid);
            }
        }
        file.delete();
    }

    private void stopSpotting() {
        alive = false;
        if (thread != null) {
            try {
                thread.join(1500);
            } catch (InterruptedException ignored) {
            }
            thread = null;
        }
    }

    @android.annotation.SuppressLint("MissingPermission")
    private void listenForName() {
        alive = true;
        thread = new Thread(() -> {
            AudioRecord record = null;
            Model model = null;
            Recognizer spotter = null;
            boolean heard = false;
            try {
                model = new Model(model());
                spotter = new Recognizer(model, RATE, "[\"capri\", \"[unk]\"]");
                int least = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
                record = new AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, Math.max(least, RATE));
                record.startRecording();
                short[] buffer = new short[RATE / 5];
                long quietUntil = 0;
                while (alive) {
                    int read = record.read(buffer, 0, buffer.length);
                    if (read <= 0) {
                        Thread.sleep(200);
                        continue;
                    }
                    // Not while she's talking: she'd hear herself
                    if (Voice.speaking) {
                        quietUntil = SystemClock.uptimeMillis() + 700;
                    }
                    if (SystemClock.uptimeMillis() < quietUntil) {
                        spotter.reset();
                        continue;
                    }
                    String said = spotter.acceptWaveForm(buffer, read)
                        ? new JSONObject(spotter.getResult()).optString("text")
                        : new JSONObject(spotter.getPartialResult()).optString("partial");
                    if (said.contains("capri")) {
                        heard = true;
                        break;
                    }
                }
            } catch (Throwable error) {
                Log.e(TAG, "listening for her name failed", error);
                main.post(this::stopSelf);
            } finally {
                try {
                    if (record != null) {
                        record.stop();
                    }
                } catch (Exception ignored) {
                }
                if (record != null) {
                    record.release();
                }
                if (spotter != null) {
                    spotter.close();
                }
                if (model != null) {
                    model.close();
                }
            }
            if (heard && alive) {
                main.post(this::takeDown);
            }
        });
        thread.start();
    }

    private void takeDown() {
        thread = null;
        if (!running || !SpeechRecognizer.isRecognitionAvailable(this)) {
            Log.w(TAG, "this phone has no speech recognition");
            if (running) {
                listenForName();
            }
            return;
        }
        listening = true;
        partial = "";
        Voice.stop();
        // Her eye shows while she listens
        BubbleService.waiting(true);
        final SpeechRecognizer ears = SpeechRecognizer.createSpeechRecognizer(this);
        recognizer = ears;
        final long startedAt = SystemClock.uptimeMillis();
        final long[] lastChange = {startedAt};
        final String[] lastSeen = {""};

        final java.util.function.Consumer<String> finish = text -> {
            if (recognizer != ears) {
                return;
            }
            recognizer = null;
            main.post(ears::destroy);
            listening = false;
            partial = "";
            if (text != null && !text.trim().isEmpty()) {
                // The page answers and shows its own eye while it thinks
                MainActivity.heard(text.trim());
            } else {
                BubbleService.waiting(false);
            }
            // The mic needs a moment to be free again
            main.postDelayed(() -> {
                if (running && thread == null && !listening) {
                    listenForName();
                }
            }, 600);
        };

        ears.setRecognitionListener(new RecognitionListener() {
            private String best(Bundle results) {
                if (results != null) {
                    ArrayList<String> list = results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                    if (list != null && !list.isEmpty() && !list.get(0).trim().isEmpty()) {
                        return list.get(0);
                    }
                }
                return partial.trim().isEmpty() ? null : partial;
            }

            @Override
            public void onPartialResults(Bundle results) {
                ArrayList<String> list = results == null ? null : results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                if (list == null || list.isEmpty()) {
                    return;
                }
                partial = list.get(0);
                if (!partial.equals(lastSeen[0])) {
                    lastSeen[0] = partial;
                    lastChange[0] = SystemClock.uptimeMillis();
                }
            }

            @Override
            public void onResults(Bundle results) {
                finish.accept(best(results));
            }

            @Override
            public void onError(int error) {
                // An error after you spoke must not throw your words away
                finish.accept(best(null));
            }

            @Override
            public void onReadyForSpeech(Bundle params) {
                lastChange[0] = SystemClock.uptimeMillis();
            }

            @Override
            public void onBeginningOfSpeech() {
                lastChange[0] = SystemClock.uptimeMillis();
            }

            @Override
            public void onRmsChanged(float rmsdB) {
            }

            @Override
            public void onBufferReceived(byte[] buffer) {
            }

            @Override
            public void onEndOfSpeech() {
            }

            @Override
            public void onEvent(int eventType, Bundle params) {
            }
        });
        ears.startListening(new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-US")
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1500L)
            .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1200L)
            .putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, getPackageName()));

        // The watch: 3 seconds of nothing heard and she drops it; words and then quiet, she answers with what she has
        Runnable watch = new Runnable() {
            @Override
            public void run() {
                if (recognizer != ears) {
                    return;
                }
                long now = SystemClock.uptimeMillis();
                long quiet = now - lastChange[0];
                if (partial.trim().isEmpty() && quiet >= SILENCE_MS) {
                    finish.accept(null);
                } else if (!partial.trim().isEmpty() && quiet >= SILENCE_MS) {
                    finish.accept(partial);
                } else if (now - startedAt >= 20000) {
                    finish.accept(partial.trim().isEmpty() ? null : partial);
                } else {
                    main.postDelayed(this, 250);
                }
            }
        };
        main.postDelayed(watch, 250);
    }
}
