package app.capriai.capri;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.os.Handler;
import android.os.Looper;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONObject;

/**
 * Her real voice on Fish Audio. The phone asks Fish for the mp3 with the key saved in SETTINGS > Voice and plays it
 * here, in the app and not in the page, so she keeps talking while you are in another app. One line at a time:
 * a new line replaces the one that was playing.
 */
final class Voice {
    /** Capri's own voice on Fish Audio, the same default as Capri Desktop */
    static final String DEFAULT_VOICE = "f6f9169f53244cbfb3bd8ce69bf2db10";
    static final String DEFAULT_MODEL = "s2.1-pro-free";
    private static final String PREFS = "capri-voice";
    private static final ExecutorService POOL = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static MediaPlayer player;
    private static int turn;
    /** She is talking right now: the ears wait, so she doesn't hear herself */
    static volatile boolean speaking;

    interface Done {
        void run(boolean ok, String error);
    }

    private Voice() {
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static String info(Context context) {
        SharedPreferences p = prefs(context);
        try {
            JSONObject out = new JSONObject();
            out.put("on", p.getBoolean("on", true));
            out.put("hasKey", !p.getString("key", "").isEmpty());
            out.put("voice", p.getString("voice", ""));
            out.put("defaultVoice", DEFAULT_VOICE);
            return out.toString();
        } catch (Exception error) {
            return "{}";
        }
    }

    /** {on, key ("" keeps the saved key, "-" forgets it), voice} */
    static void set(Context context, String json) {
        try {
            JSONObject in = new JSONObject(json);
            SharedPreferences.Editor edit = prefs(context).edit();
            if (in.has("on")) {
                edit.putBoolean("on", in.optBoolean("on", true));
            }
            String key = in.optString("key", "");
            if (key.equals("-")) {
                edit.remove("key");
            } else if (!key.trim().isEmpty()) {
                edit.putString("key", key.trim().replaceFirst("(?i)^Bearer\\s+", ""));
            }
            if (in.has("voice")) {
                edit.putString("voice", in.optString("voice", "").trim());
            }
            edit.apply();
        } catch (Exception ignored) {
        }
    }

    static boolean ready(Context context) {
        SharedPreferences p = prefs(context);
        return p.getBoolean("on", true) && !p.getString("key", "").isEmpty();
    }

    static void stop() {
        turn++;
        speaking = false;
        MAIN.post(() -> {
            if (player != null) {
                try {
                    player.release();
                } catch (Exception ignored) {
                }
                player = null;
            }
        });
    }

    /** What a voice shouldn't read out: markdown, emojis, links; shouts like KYAAA are said as a word, not spelled */
    static String speakable(String text) {
        String t = text == null ? "" : text;
        t = t.replaceAll("https?://\\S+", " ");
        t = t.replaceAll("[*_`#>~|]+", " ");
        t = t.replaceAll("\\[([^\\]]*)\\]\\([^)]*\\)", "$1");
        t = t.replaceAll("[\\x{1F000}-\\x{1FAFF}\\x{2600}-\\x{27BF}\\x{FE0F}\\x{200D}]", " ");
        // All capitals are said as a word: "KYAAA" is "Kyaaa", not K-Y-A-A-A (short acronyms stay)
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\b[A-Z]{3,}\\b").matcher(t);
        StringBuffer out = new StringBuffer();
        while (m.find()) {
            String w = m.group();
            String low = w.toLowerCase(Locale.ROOT);
            String fixed = low.replaceAll("(.)\\1{3,}", "$1$1$1");
            boolean acronym = w.equals("PC") || w.equals("AI") || w.equals("USB") || w.equals("GPU") || w.equals("CPU") || w.equals("RAM") || w.equals("API") || w.equals("TV") || w.equals("OK");
            m.appendReplacement(out, acronym ? w : fixed.substring(0, 1).toUpperCase(Locale.ROOT) + fixed.substring(1));
        }
        m.appendTail(out);
        // Spelled-out stretches like K.Y.A.A.A or A-H-H-H
        t = out.toString().replaceAll("\\b(?:[A-Za-z][.\\-]){3,}[A-Za-z]\\b", "Kyaa");
        return t.replaceAll("\\s+", " ").trim();
    }

    /** Asks Fish and plays it. force plays even when the voice is switched off (the Test button) */
    static void speak(Context context, String text, boolean force, Done done) {
        final Context app = context.getApplicationContext();
        SharedPreferences p = prefs(app);
        final String key = p.getString("key", "");
        if (key.isEmpty() || (!force && !p.getBoolean("on", true))) {
            if (done != null) {
                done.run(false, key.isEmpty() ? "No Fish Audio key yet" : "Voice is off");
            }
            return;
        }
        final String line = speakable(text);
        if (line.isEmpty()) {
            if (done != null) {
                done.run(false, "Nothing to say");
            }
            return;
        }
        String chosen = p.getString("voice", "");
        final String voice = chosen.isEmpty() ? DEFAULT_VOICE : chosen;
        final int mine = ++turn;
        MAIN.post(() -> {
            if (player != null) {
                try {
                    player.release();
                } catch (Exception ignored) {
                }
                player = null;
            }
        });
        POOL.execute(() -> {
            try {
                File file = fetch(app, line, key, voice);
                if (mine != turn) {
                    return;
                }
                MAIN.post(() -> play(file, mine, done));
            } catch (Exception error) {
                String why = error.getMessage() == null ? "Fish Audio failed" : error.getMessage();
                if (done != null) {
                    MAIN.post(() -> done.run(false, why));
                }
            }
        });
    }

    private static File fetch(Context context, String line, String key, String voice) throws Exception {
        HttpURLConnection http = (HttpURLConnection) new URL("https://api.fish.audio/v1/tts").openConnection();
        try {
            http.setRequestMethod("POST");
            http.setConnectTimeout(12000);
            http.setReadTimeout(30000);
            http.setDoOutput(true);
            http.setRequestProperty("Authorization", "Bearer " + key);
            http.setRequestProperty("Content-Type", "application/json");
            http.setRequestProperty("model", DEFAULT_MODEL);
            JSONObject body = new JSONObject();
            body.put("text", line);
            body.put("format", "mp3");
            body.put("reference_id", voice);
            body.put("latency", "balanced");
            try (OutputStream out = http.getOutputStream()) {
                out.write(body.toString().getBytes("UTF-8"));
            }
            int code = http.getResponseCode();
            if (code / 100 != 2) {
                String hint = code == 401 || code == 403 ? " (check the key)" : code == 402 ? " (no credit)" : code == 429 ? " (too many requests)" : "";
                throw new Exception("Fish Audio HTTP " + code + hint);
            }
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (InputStream in = http.getInputStream()) {
                byte[] buffer = new byte[16384];
                int n;
                while ((n = in.read(buffer)) > 0) {
                    bytes.write(buffer, 0, n);
                }
            }
            File file = new File(context.getCacheDir(), "capri-voice-" + (System.nanoTime() % 1000000) + ".mp3");
            try (FileOutputStream out = new FileOutputStream(file)) {
                out.write(bytes.toByteArray());
            }
            return file;
        } finally {
            http.disconnect();
        }
    }

    private static void play(File file, int mine, Done done) {
        if (mine != turn) {
            file.delete();
            return;
        }
        try {
            MediaPlayer next = new MediaPlayer();
            next.setAudioAttributes(new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build());
            next.setDataSource(file.getAbsolutePath());
            next.setOnCompletionListener(mp -> {
                speaking = false;
                try {
                    mp.release();
                } catch (Exception ignored) {
                }
                if (player == mp) {
                    player = null;
                }
                file.delete();
            });
            next.setOnErrorListener((mp, what, extra) -> {
                speaking = false;
                file.delete();
                return false;
            });
            next.prepare();
            player = next;
            speaking = true;
            next.start();
            if (done != null) {
                done.run(true, "");
            }
        } catch (Exception error) {
            file.delete();
            if (done != null) {
                done.run(false, "Couldn't play the voice");
            }
        }
    }
}
