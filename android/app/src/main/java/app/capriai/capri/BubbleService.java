package app.capriai.capri;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.content.res.AssetFileDescriptor;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.SurfaceTexture;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.MediaMetadataRetriever;
import android.media.MediaPlayer;
import android.media.SoundPool;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.util.Log;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewOutlineProvider;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.WindowMetrics;
import android.widget.FrameLayout;
import android.widget.TextView;
import java.io.IOException;
import java.io.InputStream;
import java.util.Random;

/** Floating Capri: Pet decides what she does, HerView draws it, this puts it on the screen. */
public final class BubbleService extends Service {
    private static final String TAG = "CapriBubble";
    private static final String CHANNEL = "bubble";
    private static final String HIDE = "app.capriai.capri.HIDE";
    private static final String SIT = "app.capriai.capri.SIT";
    private static final int NOTE = 1;
    private static final long TICK = 33;
    private static final long WORDS_FOR = 7000;
    private static final long WAIT_LONGEST = 90000;

    /** Her three looks: her whole body, her eye while a reply is on its way, her face while she talks. */
    private static final int BODY = 0, EYE = 1, FACE = 2;

    private static BubbleService live;
    private static boolean waiting;

    private final Handler main = new Handler(Looper.getMainLooper());
    private WindowManager windows;
    private FrameLayout her;
    private FrameLayout videoBox;
    private TextureView video;
    private HerView view;
    private WindowManager.LayoutParams herSpot;
    private TextView words;
    private WindowManager.LayoutParams wordsSpot;
    private TextView bin;
    private WindowManager.LayoutParams binSpot;

    private Pet pet;
    private Art art;
    private Bitmap lastFrame;
    private int size;

    private int look = BODY;
    private boolean speaking;
    private boolean switching;
    private MediaPlayer player;
    private Surface surface;
    private Bitmap portraitBorder;
    private Bitmap eyeBorder;
    private SoundPool sounds;
    private int switchSound;
    private AudioManager audio;
    private double musicCheckedAt;
    private int musicSeen;
    private boolean ticking;
    private BroadcastReceiver screenWatch;

    private final Runnable tick = this::tick;
    private final Runnable quiet = this::quiet;
    private final Runnable giveUp = () -> waiting(false);

    static void show(Context context) {
        if (!Settings.canDrawOverlays(context)) {
            return;
        }
        try {
            context.startForegroundService(new Intent(context, BubbleService.class));
        } catch (RuntimeException e) {
            Log.w(TAG, "Could not float Capri", e);
        }
    }

    static void hide(Context context) {
        if (live != null) {
            context.stopService(new Intent(context, BubbleService.class));
        }
    }

    static boolean floating() {
        return live != null;
    }

    static void say(String text) {
        if (live != null) {
            live.speak(text);
        }
    }

    /** A reply is on its way (or no longer is). Remembered, so she shows it if she floats a moment later. */
    static void waiting(boolean on) {
        waiting = on;
        if (live != null && live.her != null) {
            live.main.removeCallbacks(live.giveUp);
            if (on) {
                live.main.postDelayed(live.giveUp, WAIT_LONGEST);
            }
            live.pickLook();
        }
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        live = this;
        windows = getSystemService(WindowManager.class);
        audio = getSystemService(AudioManager.class);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? null : intent.getAction();
        if (SIT.equals(action)) {
            SharedPreferences prefs = getSharedPreferences("capri", MODE_PRIVATE);
            boolean sit = prefs.getBoolean("no-sitting", false);
            prefs.edit().putBoolean("no-sitting", !sit).apply();
            if (pet != null) {
                pet.setSitting(sit, now());
            }
        }
        startAsForeground();
        if (HIDE.equals(action)) {
            getSharedPreferences("capri", MODE_PRIVATE).edit().putBoolean("bubble", false).apply();
            if (pet == null) {
                stopSelf();
            } else {
                goAway();
            }
            return START_NOT_STICKY;
        }
        if (her == null) {
            if (!Settings.canDrawOverlays(this)) {
                stopSelf();
                return START_NOT_STICKY;
            }
            appear();
        }
        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        main.removeCallbacksAndMessages(null);
        ticking = false;
        stopVideo();
        if (screenWatch != null) {
            unregisterReceiver(screenWatch);
            screenWatch = null;
        }
        if (sounds != null) {
            sounds.release();
        }
        remove(her);
        remove(words);
        remove(bin);
        her = null;
        words = null;
        bin = null;
        pet = null;
        if (art != null) {
            art.close();
        }
        if (live == this) {
            live = null;
        }
        super.onDestroy();
    }

    @Override
    public void onConfigurationChanged(Configuration config) {
        super.onConfigurationChanged(config);
        if (pet != null) {
            Rect screen = screen();
            pet.resize(size, screen.width(), screen.height(), screen.height() - navigation());
        }
    }

    private void remove(View gone) {
        if (gone != null && gone.isAttachedToWindow()) {
            try {
                windows.removeView(gone);
            } catch (RuntimeException e) {
                Log.w(TAG, "Could not remove a bubble window", e);
            }
        }
    }

    private void startAsForeground() {
        NotificationManager notes = getSystemService(NotificationManager.class);
        if (notes.getNotificationChannel(CHANNEL) == null) {
            NotificationChannel channel = new NotificationChannel(CHANNEL, "Capri on your screen",
                    NotificationManager.IMPORTANCE_LOW);
            channel.setDescription("Shows while Capri floats over your other apps.");
            channel.setShowBadge(false);
            notes.createNotificationChannel(channel);
        }
        PendingIntent open = PendingIntent.getActivity(this, 0, openIntent(),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        boolean sitting = !getSharedPreferences("capri", MODE_PRIVATE).getBoolean("no-sitting", false);
        Notification note = new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_bubble)
                .setContentTitle("Capri is on your screen")
                .setContentText("Tap her to chat. Drag her onto the X to put her away.")
                .setContentIntent(open)
                .setOngoing(true)
                .addAction(new Notification.Action.Builder(null, "Put her away", action(1, HIDE)).build())
                .addAction(new Notification.Action.Builder(null,
                        sitting ? "Sit on windows: on" : "Sit on windows: off", action(2, SIT)).build())
                .build();
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTE, note, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(NOTE, note);
        }
    }

    private PendingIntent action(int code, String name) {
        return PendingIntent.getService(this, code, new Intent(this, BubbleService.class).setAction(name),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private Intent openIntent() {
        return new Intent(this, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
    }

    private int dp(float units) {
        return Math.round(units * getResources().getDisplayMetrics().density);
    }

    private static double now() {
        return SystemClock.uptimeMillis() / 1000.0;
    }

    private WindowManager.LayoutParams spot(int width, int height, boolean touchable) {
        int flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED;
        if (!touchable) {
            flags |= WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
        }
        WindowManager.LayoutParams params = new WindowManager.LayoutParams(width, height,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, flags, PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.TOP | Gravity.START;
        if (Build.VERSION.SDK_INT >= 30) {
            params.setFitInsetsTypes(0);
        }
        return params;
    }

    private Rect screen() {
        if (Build.VERSION.SDK_INT >= 30) {
            return windows.getMaximumWindowMetrics().getBounds();
        }
        DisplayMetrics metrics = new DisplayMetrics();
        windows.getDefaultDisplay().getRealMetrics(metrics);
        return new Rect(0, 0, metrics.widthPixels, metrics.heightPixels);
    }

    /** The height of the navigation bar: her "taskbar" starts above it. */
    private int navigation() {
        if (Build.VERSION.SDK_INT >= 30) {
            WindowMetrics metrics = windows.getMaximumWindowMetrics();
            Insets insets = metrics.getWindowInsets().getInsetsIgnoringVisibility(WindowInsets.Type.navigationBars());
            return insets.bottom;
        }
        DisplayMetrics shown = new DisplayMetrics();
        windows.getDefaultDisplay().getMetrics(shown);
        return Math.max(0, screen().height() - shown.heightPixels);
    }

    private Bitmap asset(String name) {
        try (InputStream in = getAssets().open(name)) {
            return BitmapFactory.decodeStream(in);
        } catch (IOException e) {
            Log.w(TAG, "Missing " + name, e);
            return null;
        }
    }

    private void appear() {
        Rect screen = screen();
        size = Math.min(dp(150), screen.width() / 2);
        art = new Art(getAssets());
        pet = new Pet(new Random(), size, screen.width(), screen.height(), screen.height() - navigation(), now());
        pet.sitting = !getSharedPreferences("capri", MODE_PRIVATE).getBoolean("no-sitting", false);
        portraitBorder = asset("talk/capri_frame.png");
        eyeBorder = asset("talk/capri_frame_horizontal.png");

        sounds = new SoundPool.Builder().setMaxStreams(1)
                .setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                .build();
        try (AssetFileDescriptor file = getAssets().openFd("talk/avatar_change.wav")) {
            switchSound = sounds.load(file, 1);
        } catch (IOException e) {
            Log.w(TAG, "No switch sound", e);
        }

        her = new FrameLayout(this);
        videoBox = new FrameLayout(this);
        videoBox.setClipToOutline(true);
        videoBox.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View box, Outline outline) {
                outline.setRoundRect(0, 0, box.getWidth(), box.getHeight(), dp(16));
            }
        });
        video = new TextureView(this);
        video.setOpaque(false);
        video.setSurfaceTextureListener(new Screen());
        videoBox.addView(video, new FrameLayout.LayoutParams(-1, -1));
        videoBox.setVisibility(View.GONE);
        her.addView(videoBox, new FrameLayout.LayoutParams(0, 0, Gravity.CENTER));
        view = new HerView(this);
        her.addView(view, new FrameLayout.LayoutParams(-1, -1));
        her.setContentDescription("Capri. Tap to chat with her.");
        her.setOnTouchListener(new Drag());

        herSpot = spot(bodyWidth(), bodyHeight(), true);
        // Tells her about touches elsewhere, so she knows you're there, as the PC watches keys and mouse.
        herSpot.flags |= WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH;
        placeBody();
        windows.addView(her, herSpot);
        // A visible overlay lets Android 14 start the microphone service from here.
        Ears.start(this);

        bin = new TextView(this);
        bin.setText("✕");
        bin.setTextSize(26);
        bin.setTextColor(Color.WHITE);
        bin.setGravity(Gravity.CENTER);
        GradientDrawable ring = new GradientDrawable();
        ring.setShape(GradientDrawable.OVAL);
        ring.setColor(0xCC121519);
        ring.setStroke(dp(2), 0xFFFF5470);
        bin.setBackground(ring);
        bin.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        binSpot = spot(dp(64), dp(64), false);

        words = new TextView(this);
        words.setTextColor(Color.WHITE);
        words.setTextSize(14);
        words.setMaxWidth(dp(220));
        words.setMaxLines(5);
        words.setEllipsize(android.text.TextUtils.TruncateAt.END);
        words.setPadding(dp(12), dp(8), dp(12), dp(8));
        GradientDrawable box = new GradientDrawable();
        box.setColor(0xF0121519);
        box.setCornerRadius(dp(14));
        box.setStroke(dp(1), 0xFF9EF2DF);
        words.setBackground(box);
        words.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        wordsSpot = spot(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT, false);

        screenWatch = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                if (Intent.ACTION_SCREEN_OFF.equals(intent.getAction())) {
                    ticking = false;
                    main.removeCallbacks(tick);
                    if (player != null) {
                        player.pause();
                    }
                } else {
                    if (player != null) {
                        player.start();
                    }
                    pet.input(now());
                    startTicking();
                }
            }
        };
        IntentFilter filter = new IntentFilter(Intent.ACTION_SCREEN_OFF);
        filter.addAction(Intent.ACTION_SCREEN_ON);
        registerReceiver(screenWatch, filter);

        startTicking();
        if (waiting) {
            waiting(true);
        }
    }

    private void startTicking() {
        if (!ticking) {
            ticking = true;
            main.post(tick);
        }
    }

    private void tick() {
        if (!ticking || pet == null) {
            return;
        }
        double now = now();
        listenForMusic(now);
        Pet.Frame frame = pet.advance(now);
        if (pet.gone) {
            stopSelf();
            return;
        }
        if (look == BODY && !switching) {
            boolean[] mirror = new boolean[1];
            Bitmap bitmap = art.frame(frame.art, frame.cell, frame.mirrored, mirror);
            if (bitmap != null) {
                lastFrame = bitmap;
                view.body(frame, bitmap, mirror[0], size, pet.notes, now);
            }
            if (placeBody()) {
                update();
            }
        }
        main.postDelayed(tick, TICK);
    }

    /** Music is checked every 2 seconds, as on the PC. Two in a row, so a notification's ding isn't a song. */
    private void listenForMusic(double now) {
        if (now - musicCheckedAt < 2) {
            return;
        }
        musicCheckedAt = now;
        musicSeen = audio.isMusicActive() ? musicSeen + 1 : 0;
        pet.music = musicSeen >= 2;
    }

    private int bodyWidth() {
        return Math.round(size * (1 + 2 * HerView.PAD_X));
    }

    private int bodyHeight() {
        return Math.round(size * (1 + HerView.PAD_TOP + HerView.PAD_BOTTOM));
    }

    /** True when her window has to move or change size. */
    private boolean placeBody() {
        int x = (int) Math.round(pet.x - size * HerView.PAD_X);
        int y = (int) Math.round(pet.y - size * HerView.PAD_TOP);
        if (x == herSpot.x && y == herSpot.y && herSpot.width == bodyWidth() && herSpot.height == bodyHeight()) {
            return false;
        }
        herSpot.x = x;
        herSpot.y = y;
        herSpot.width = bodyWidth();
        herSpot.height = bodyHeight();
        return true;
    }

    private void placeCloseUp(int which) {
        Rect screen = screen();
        int width = which == FACE ? Math.round(size * 0.96f) : Math.min(screen.width(), Math.round(size * 1.6f));
        int height = which == FACE ? Math.round(width * 1402f / 1122f) : Math.round(width * 9f / 16f);
        int centreX = (int) Math.round(pet.x + size / 2.0);
        int bottom = (int) Math.round(pet.y + size);
        herSpot.width = width;
        herSpot.height = height;
        herSpot.x = Math.max(0, Math.min(centreX - width / 2, screen.width() - width));
        herSpot.y = Math.max(0, Math.min(bottom - height, screen.height() - navigation() - height));
    }

    private void update() {
        if (her != null && her.isAttachedToWindow()) {
            windows.updateViewLayout(her, herSpot);
            if (words != null && words.isAttachedToWindow()) {
                placeWords();
            }
        }
    }

    // ---- Switching between her body, her eye and her face ----

    private void pickLook() {
        int wanted = pet == null || pet.dragging ? BODY : speaking ? FACE : waiting ? EYE : BODY;
        if (wanted != look) {
            switchTo(wanted);
        }
    }

    private String clipFor(int which) {
        return which == FACE ? "talk/Capri2_Trim.mp4" : "talk/ojos2.mp4";
    }

    /** The close-up as one still picture: the video's first frame inside its border. The glitch is cut from this. */
    private Bitmap closeUp(int which, int width, int height) {
        Bitmap out = Bitmap.createBitmap(Math.max(1, width), Math.max(1, height), Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(out);
        Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
        MediaMetadataRetriever reader = new MediaMetadataRetriever();
        try (AssetFileDescriptor file = getAssets().openFd(clipFor(which))) {
            reader.setDataSource(file.getFileDescriptor(), file.getStartOffset(), file.getLength());
            Bitmap first = reader.getFrameAtTime(0);
            if (first != null) {
                canvas.drawBitmap(first, null,
                        new RectF(width * 0.06f, height * 0.06f, width * 0.94f, height * 0.94f), paint);
            }
        } catch (IOException | RuntimeException e) {
            Log.w(TAG, "Could not read the close-up", e);
        } finally {
            try {
                reader.release();
            } catch (IOException | RuntimeException e) {
                Log.w(TAG, "Could not close the reader", e);
            }
        }
        Bitmap border = which == FACE ? portraitBorder : eyeBorder;
        if (border != null) {
            canvas.drawBitmap(border, null, new RectF(0, 0, width, height), paint);
        }
        return out;
    }

    private void switchTo(int wanted) {
        look = wanted;
        switching = true;
        main.removeCallbacksAndMessages(TAG);
        stopVideo();
        Bitmap target;
        if (wanted == BODY) {
            placeBody();
            target = bodyPicture();
        } else {
            pet.wake(now());
            placeCloseUp(wanted);
            target = closeUp(wanted, herSpot.width, herSpot.height);
        }
        update();
        sounds.play(switchSound, 0.55f, 0.55f, 1, 0, 1f);
        // razor-slice: 0.36 s in four hard steps.
        for (int step = 0; step < 4; step++) {
            int at = step;
            post(() -> view.glitch(target, at), step * 90L);
        }
        post(() -> {
            view.glitch(null, -1);
            switching = false;
            if (look != BODY) {
                view.picture(target);
                startVideo(look);
            }
        }, 360);
    }

    private void post(Runnable step, long later) {
        main.postAtTime(step, TAG, SystemClock.uptimeMillis() + later);
    }

    private Bitmap bodyPicture() {
        Bitmap out = Bitmap.createBitmap(bodyWidth(), bodyHeight(), Bitmap.Config.ARGB_8888);
        if (lastFrame != null) {
            Pet.Clip clip = pet.seated ? Pet.PERCH : Pet.IDLE;
            float high = size * clip.height;
            float wide = high * lastFrame.getWidth() / lastFrame.getHeight();
            float left = size * (HerView.PAD_X + 0.5f + clip.shiftX * (pet.facingLeft ? -1 : 1)) - wide / 2;
            float top = size * (HerView.PAD_TOP + 0.5f + clip.shiftY) - high / 2;
            new Canvas(out).drawBitmap(lastFrame, null, new RectF(left, top, left + wide, top + high),
                    new Paint(Paint.FILTER_BITMAP_FLAG));
        }
        return out;
    }

    private void startVideo(int which) {
        FrameLayout.LayoutParams box = new FrameLayout.LayoutParams(Math.round(herSpot.width * 0.88f),
                Math.round(herSpot.height * 0.88f), Gravity.CENTER);
        videoBox.setLayoutParams(box);
        videoBox.setVisibility(View.VISIBLE);
        if (surface != null) {
            play(which);
        }
    }

    private void play(int which) {
        if (player != null) {
            player.release();
        }
        player = new MediaPlayer();
        try (AssetFileDescriptor file = getAssets().openFd(clipFor(which))) {
            player.setDataSource(file.getFileDescriptor(), file.getStartOffset(), file.getLength());
            player.setSurface(surface);
            player.setLooping(true);
            player.setVolume(0, 0);
            player.setOnInfoListener((media, what, extra) -> {
                if (what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START && look != BODY && !switching) {
                    view.border(look == FACE ? portraitBorder : eyeBorder);
                }
                return false;
            });
            player.setOnPreparedListener(MediaPlayer::start);
            player.prepareAsync();
        } catch (IOException | RuntimeException e) {
            // The still picture stays up.
            Log.w(TAG, "Could not play the close-up", e);
        }
    }

    private void stopVideo() {
        if (player != null) {
            player.release();
            player = null;
        }
        if (videoBox != null) {
            videoBox.setVisibility(View.GONE);
        }
    }

    private final class Screen implements TextureView.SurfaceTextureListener {
        @Override
        public void onSurfaceTextureAvailable(SurfaceTexture texture, int width, int height) {
            surface = new Surface(texture);
            if (look != BODY && !switching) {
                play(look);
            }
        }

        @Override
        public void onSurfaceTextureSizeChanged(SurfaceTexture texture, int width, int height) {
        }

        @Override
        public boolean onSurfaceTextureDestroyed(SurfaceTexture texture) {
            if (player != null) {
                player.release();
                player = null;
            }
            if (surface != null) {
                surface.release();
                surface = null;
            }
            return true;
        }

        @Override
        public void onSurfaceTextureUpdated(SurfaceTexture texture) {
        }
    }

    // ---- Talking ----

    private void speak(String text) {
        if (her == null) {
            return;
        }
        String line = text.length() > 280 ? text.substring(0, 279) + "…" : text;
        waiting = false;
        main.removeCallbacks(giveUp);
        speaking = true;
        pickLook();
        words.setText(line);
        placeWords();
        main.removeCallbacks(quiet);
        main.postDelayed(quiet, WORDS_FOR + Math.min(8000, line.length() * 40L));
    }

    private void quiet() {
        speaking = false;
        remove(words);
        pickLook();
    }

    private void placeWords() {
        if (words == null) {
            return;
        }
        Rect screen = screen();
        words.measure(View.MeasureSpec.makeMeasureSpec(dp(220), View.MeasureSpec.AT_MOST),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        int width = words.getMeasuredWidth();
        int height = words.getMeasuredHeight();
        // Above her, as on the PC.
        wordsSpot.x = Math.max(0, Math.min(herSpot.x + herSpot.width / 2 - width / 2, screen.width() - width));
        wordsSpot.y = Math.max(0, herSpot.y - height);
        if (words.isAttachedToWindow()) {
            windows.updateViewLayout(words, wordsSpot);
        } else if (words.getText().length() > 0) {
            windows.addView(words, wordsSpot);
        }
    }

    // ---- Touch ----

    private void showBin(boolean on) {
        if (on && !bin.isAttachedToWindow()) {
            Rect screen = screen();
            binSpot.x = (screen.width() - binSpot.width) / 2;
            // At the top: the bottom of the screen is where she sits.
            binSpot.y = dp(72);
            windows.addView(bin, binSpot);
        } else if (!on) {
            remove(bin);
        }
    }

    private boolean over(float x, float y) {
        if (bin == null || !bin.isAttachedToWindow()) {
            return false;
        }
        float dx = x - (binSpot.x + binSpot.width / 2f);
        float dy = y - (binSpot.y + binSpot.height / 2f);
        return dx * dx + dy * dy < (float) dp(80) * dp(80);
    }

    private void goAway() {
        speaking = false;
        waiting = false;
        remove(words);
        pickLook();
        pet.leave(now());
    }

    private void openChat() {
        try {
            startActivity(openIntent());
        } catch (RuntimeException e) {
            Log.w(TAG, "Could not open Capri", e);
        }
    }

    private final class Drag implements View.OnTouchListener {
        private final int slop = ViewConfiguration.get(BubbleService.this).getScaledTouchSlop();
        private float downX, downY, lastX, lastY, turnFrom;
        private double startX, startY, speedX, speedY;
        private long lastAt;
        private double firstTurn, pattedAt = -100;
        private int direction, turns;
        private boolean dragging, onHead, patted;

        @Override
        public boolean onTouch(View touched, MotionEvent event) {
            if (pet == null) {
                return false;
            }
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_OUTSIDE:
                    pet.input(now());
                    return false;
                case MotionEvent.ACTION_DOWN:
                    downX = lastX = turnFrom = event.getRawX();
                    downY = lastY = event.getRawY();
                    lastAt = event.getEventTime();
                    startX = pet.x;
                    startY = pet.y;
                    speedX = speedY = 0;
                    dragging = patted = false;
                    direction = turns = 0;
                    onHead = look == BODY && event.getY() < size * (HerView.PAD_TOP + (pet.lying ? 0.7f : 0.45f));
                    return true;
                case MotionEvent.ACTION_MOVE:
                    move(event);
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    if (dragging) {
                        boolean away = over(event.getRawX(), event.getRawY());
                        showBin(false);
                        if (away) {
                            pet.release(0, 0, now());
                            goAway();
                        } else {
                            // A finger that stopped before letting go is a drop, not a throw.
                            boolean still = event.getEventTime() - lastAt > 100;
                            pet.release(still ? 0 : speedX, still ? 0 : speedY, now());
                            pickLook();
                        }
                    } else if (!patted && event.getActionMasked() == MotionEvent.ACTION_UP) {
                        touched.performClick();
                        pet.wake(now());
                        openChat();
                    }
                    return true;
                default:
                    return false;
            }
        }

        private void move(MotionEvent event) {
            float x = event.getRawX(), y = event.getRawY();
            long at = event.getEventTime();
            if (at > lastAt) {
                speedX = speedX * 0.3 + (x - lastX) * 1000.0 / (at - lastAt) * 0.7;
                speedY = speedY * 0.3 + (y - lastY) * 1000.0 / (at - lastAt) * 0.7;
                lastAt = at;
            }
            lastX = x;
            lastY = y;
            float dx = x - downX, dy = y - downY;
            // A rub on her head is a pat; only a longer pull picks her up from there.
            float needed = onHead ? size * 0.35f : slop;
            if (!dragging && dx * dx + dy * dy > needed * needed) {
                dragging = true;
                pet.grab(now());
                pickLook();
                showBin(true);
            }
            if (dragging) {
                pet.dragTo(startX + dx, startY + dy);
                bin.setScaleX(over(x, y) ? 1.25f : 1f);
                bin.setScaleY(over(x, y) ? 1.25f : 1f);
            } else if (onHead) {
                rub(x);
            }
        }

        /** Three turns of direction within two seconds, as on the PC; then not again for twenty. */
        private void rub(float x) {
            float run = x - turnFrom;
            int way = run > dp(6) ? 1 : run < -dp(6) ? -1 : 0;
            if (way == 0) {
                return;
            }
            turnFrom = x;
            if (direction != 0 && way != direction) {
                double now = now();
                if (turns == 0 || now - firstTurn > 2) {
                    turns = 0;
                    firstTurn = now;
                }
                if (++turns >= 3 && now - pattedAt > 20) {
                    pattedAt = now;
                    patted = true;
                    pet.pat(now);
                }
            }
            direction = way;
        }
    }
}
