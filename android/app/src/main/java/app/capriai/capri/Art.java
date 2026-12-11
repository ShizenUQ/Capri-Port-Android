package app.capriai.capri;

import android.content.res.AssetManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import java.io.IOException;
import java.io.InputStream;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Her PC sprite strips (assets/sprites), cut into frames as they load. Some strips are over 22,000 pixels wide,
 * more than a phone can draw in one piece. Only the strips used lately stay in memory.
 */
final class Art {
    private static final int KEPT = 6;

    private final AssetManager assets;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Set<String> loading = new HashSet<>();
    private final Map<String, Bitmap[]> kept = new LinkedHashMap<String, Bitmap[]>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Bitmap[]> eldest) {
            return size() > KEPT;
        }
    };

    Art(AssetManager assets) {
        this.assets = assets;
    }

    /** The frame, or null while its strip is still loading. mirrorNeeded[0] says to flip it when drawing. */
    Bitmap frame(Pet.Clip clip, int cell, boolean left, boolean[] mirrorNeeded) {
        String name = clip.art;
        boolean flippedSet = left && exists(name + "_flipped");
        mirrorNeeded[0] = left && !flippedSet;
        String key = flippedSet ? name + "_flipped" : name;
        Bitmap[] frames = kept.get(key);
        if (frames == null) {
            load(key, clip.count == 0 ? 1 : cellsIn(clip));
            return null;
        }
        return frames[Math.max(0, cell) % frames.length];
    }

    /** How many cells the strip has: stand-in clips (glitch, grin...) borrow the idle strip. */
    private static int cellsIn(Pet.Clip clip) {
        if (clip.art.equals("idle")) {
            return Pet.IDLE.count;
        }
        if (clip.art.equals("perch_blink")) {
            return Pet.PERCH_BLINK.count;
        }
        return clip.count;
    }

    private final Map<String, Boolean> present = new java.util.HashMap<>();

    private boolean exists(String name) {
        Boolean known = present.get(name);
        if (known == null) {
            try (InputStream in = assets.open("pc/" + name + ".png")) {
                known = true;
            } catch (IOException e) {
                known = false;
            }
            present.put(name, known);
        }
        return known;
    }

    private void load(String key, int count) {
        if (!loading.add(key)) {
            return;
        }
        worker.execute(() -> {
            Bitmap[] frames = null;
            try (InputStream in = assets.open("pc/" + key + ".png")) {
                Bitmap strip = BitmapFactory.decodeStream(in);
                if (strip != null) {
                    int wide = strip.getWidth() / count;
                    frames = new Bitmap[count];
                    for (int i = 0; i < count; i++) {
                        frames[i] = Bitmap.createBitmap(strip, i * wide, 0, wide, strip.getHeight());
                    }
                    strip.recycle();
                }
            } catch (IOException | RuntimeException | OutOfMemoryError e) {
                Log.w("CapriArt", "Could not load " + key, e);
                frames = null;
            }
            Bitmap[] ready = frames;
            main.post(() -> {
                loading.remove(key);
                if (ready != null) {
                    kept.put(key, ready);
                }
            });
        });
    }

    void close() {
        worker.shutdownNow();
        kept.clear();
    }
}
