package app.capriai.capri;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.PorterDuffXfermode;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.View;
import java.util.List;
import java.util.Random;

/**
 * Draws her. The glitch under her, the sleeping z's and the music notes are ports of app/Talk.cs and app/Capri.cs.
 * The switch glitch is a port of razor-slice in nunezValen/CapriDesktop's cyberpunk.css.
 */
final class HerView extends View {
    private static final int MINT = Color.rgb(30, 240, 138);
    private static final int VIOLET = Color.rgb(122, 60, 255);
    private static final int RED = Color.rgb(232, 36, 64);
    private static final int PINK = Color.rgb(255, 46, 136);
    private static final int NOTE_MINT = Color.rgb(80, 230, 170);

    /** Room around her square for the glitch, notes, and the perch art that hangs below it. */
    static final float PAD_X = 0.2f, PAD_TOP = 0.1f, PAD_BOTTOM = 0.15f;

    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
    private final Paint tint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint plain = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF target = new RectF();

    private Pet.Frame frame;
    private Bitmap bitmap;
    private boolean mirrored;
    private int size;
    private List<Pet.Note> notes;
    private double now;

    private Bitmap still;
    private Bitmap switching;
    private int switchStep = -1;
    private Bitmap border;

    HerView(Context context) {
        super(context);
    }

    void body(Pet.Frame frame, Bitmap bitmap, boolean mirrored, int size, List<Pet.Note> notes, double now) {
        this.frame = frame;
        this.bitmap = bitmap;
        this.mirrored = mirrored;
        this.size = size;
        this.notes = notes;
        this.now = now;
        still = null;
        border = null;
        invalidate();
    }

    /** A framed picture standing in until its video is playing. */
    void picture(Bitmap shot) {
        still = shot;
        bitmap = null;
        invalidate();
    }

    /** Only the border, drawn over the video. */
    void border(Bitmap art) {
        border = art;
        bitmap = null;
        still = null;
        invalidate();
    }

    /** One of the four 90 ms steps of the switch glitch; -1 ends it. */
    void glitch(Bitmap of, int step) {
        switching = of;
        switchStep = step;
        invalidate();
    }

    /** What's on screen now, to glitch from. */
    Bitmap snapshot() {
        if (getWidth() <= 0 || getHeight() <= 0) {
            return null;
        }
        Bitmap out = Bitmap.createBitmap(getWidth(), getHeight(), Bitmap.Config.ARGB_8888);
        draw(new Canvas(out));
        return out;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (switching != null && switchStep >= 0) {
            razor(canvas, switching, switchStep);
            return;
        }
        if (border != null) {
            target.set(0, 0, getWidth(), getHeight());
            canvas.drawBitmap(border, null, target, paint);
            return;
        }
        if (still != null) {
            target.set(0, 0, getWidth(), getHeight());
            canvas.drawBitmap(still, null, target, paint);
            return;
        }
        if (bitmap == null || frame == null) {
            return;
        }
        float squareLeft = size * PAD_X;
        float squareTop = size * PAD_TOP;
        float centreX = squareLeft + size / 2f;
        float centreY = squareTop + size / 2f + frame.bob;
        Pet.Clip clip = frame.art;
        float high = size * clip.height;
        float wide = high * bitmap.getWidth() / bitmap.getHeight();
        float shift = size * clip.shiftX * (frame.mirrored ? -1 : 1);
        float left = centreX + shift - wide / 2;
        float top = centreY + size * clip.shiftY - high / 2;
        target.set(left, top, left + wide, top + high);

        canvas.save();
        if (mirrored) {
            canvas.scale(-1, 1, target.centerX(), target.centerY());
        }
        if (frame.under > 0) {
            under(canvas, bitmap, target, frame.under, frame.underSeed);
        }
        canvas.drawBitmap(bitmap, null, target, paint);
        canvas.restore();

        if (frame.zs) {
            zs(canvas, centreX, squareTop + size / 2f, frame.mirrored);
        }
        if (notes != null && !notes.isEmpty()) {
            notes(canvas, centreX, squareTop + size / 2f, frame.clip == Pet.PERCH_MUSIC);
        }
    }

    private void silhouette(Canvas canvas, Bitmap art, RectF at, int colour, double alpha) {
        tint.setColorFilter(new PorterDuffColorFilter(colour, PorterDuff.Mode.SRC_IN));
        tint.setAlpha((int) (255 * Math.min(1, alpha)));
        canvas.drawBitmap(art, null, at, tint);
    }

    /** app/Talk.cs Shatter.Under: green and violet bands of her, shifted, with a few bright bars. */
    private void under(Canvas canvas, Bitmap art, RectF at, double strength, int seed) {
        Random pick = new Random(seed);
        float unit = at.height() / 384f;
        float shift = (float) ((3 + 5 * strength) * unit);
        for (float top = 0; top < at.height(); ) {
            float tall = Math.min(at.height() - top,
                    Math.max(3, (float) (at.height() * (0.03 + pick.nextDouble() * 0.13))));
            float off = pick.nextInt(3) == 0 ? (float) ((pick.nextDouble() * 2 - 1) * 22 * unit * strength) : 0;
            canvas.save();
            canvas.clipRect(at.left - at.width(), at.top + top, at.right + at.width(), at.top + top + tall);
            RectF moved = new RectF(at);
            moved.offset(off - shift, 0);
            silhouette(canvas, art, moved, MINT, 0.15 + 0.75 * strength);
            moved.set(at);
            moved.offset(off + shift, 0);
            silhouette(canvas, art, moved, VIOLET, 0.15 + 0.75 * strength);
            if (off != 0) {
                moved.set(at);
                moved.offset(off, 0);
                canvas.drawBitmap(art, null, moved, paint);
            }
            canvas.restore();
            top += tall;
        }
        int[] colours = {Color.WHITE, MINT, RED, VIOLET};
        for (int i = 0, count = (int) Math.round(5 * strength); i < count; i++) {
            float y = at.top + at.height() * (float) (0.1 + pick.nextDouble() * 0.8);
            float width = at.width() * (float) (0.3 + pick.nextDouble() * 0.6);
            float x = at.centerX() + at.width() * (float) ((pick.nextDouble() - 0.5) * 0.6) - width / 2;
            plain.setStyle(Paint.Style.FILL);
            plain.setColor(colours[pick.nextInt(colours.length)]);
            plain.setAlpha((int) (40 + 180 * strength));
            canvas.drawRect(x, y, x + width, y + Math.max(1.5f, (float) (1 + pick.nextDouble() * 3) * unit), plain);
        }
    }

    // cyberpunk.css razor-slice-a/b and razor-silhouette-red/green, one row per keyframe. Bands are top, bottom percents.
    private static final int[][][] BANDS_A = {{{0, 28}, {54, 78}}, {{14, 42}, {68, 100}}, {{0, 22}, {48, 72}}, {{18, 36}, {62, 84}}};
    private static final int[][][] BANDS_B = {{{28, 54}, {78, 100}}, {{0, 14}, {42, 68}}, {{22, 48}, {72, 100}}, {{0, 18}, {36, 62}, {84, 100}}};
    private static final int[][][] BANDS_RED = {{{4, 26}, {50, 76}}, {{22, 50}, {70, 96}}, {{0, 20}, {44, 68}}, {{12, 34}, {60, 82}}};
    private static final int[][][] BANDS_GREEN = {{{26, 52}, {74, 100}}, {{0, 22}, {46, 70}}, {{18, 46}, {68, 100}}, {{32, 58}, {78, 96}}};
    private static final float[] MOVE_A = {-26, 28, -16, 8}, SKEW_A = {-7, 8, -4, 2};
    private static final float[] MOVE_RED = {-34, 36, -22, 12}, SKEW_RED = {-9, 10, -6, 3}, SHADOW_RED = {-12, 14, -10, 5};
    private static final float[] ALPHA = {0.95f, 0.9f, 0.85f, 0.6f};

    private void razor(Canvas canvas, Bitmap art, int step) {
        float unit = getWidth() / 320f;
        slices(canvas, art, BANDS_A[step], MOVE_A[step] * unit, SKEW_A[step], 0, 1f, null);
        slices(canvas, art, BANDS_RED[step], (MOVE_RED[step] + SHADOW_RED[step]) * unit, SKEW_RED[step], 0xFFFF003C, ALPHA[step],
                PorterDuff.Mode.SCREEN);
        slices(canvas, art, BANDS_GREEN[step], -(MOVE_RED[step] + SHADOW_RED[step]) * unit, -SKEW_RED[step], 0xFF00FF55, ALPHA[step],
                PorterDuff.Mode.SCREEN);
        slices(canvas, art, BANDS_B[step], -MOVE_A[step] * unit, -SKEW_A[step], 0, 1f, null);
    }

    private void slices(Canvas canvas, Bitmap art, int[][] bands, float move, float skew, int colour, float alpha,
            PorterDuff.Mode mode) {
        Paint use = new Paint(Paint.FILTER_BITMAP_FLAG);
        if (colour != 0) {
            use.setColorFilter(new PorterDuffColorFilter(colour, PorterDuff.Mode.SRC_IN));
        }
        if (mode != null) {
            use.setXfermode(new PorterDuffXfermode(mode));
        }
        use.setAlpha((int) (255 * alpha));
        float w = getWidth(), h = getHeight();
        for (int[] band : bands) {
            canvas.save();
            canvas.translate(move + w / 2, h / 2);
            canvas.skew((float) Math.tan(Math.toRadians(skew)), 0);
            canvas.translate(-w / 2, -h / 2);
            canvas.clipRect(0, h * band[0] / 100f, w, h * band[1] / 100f);
            canvas.drawBitmap(art, null, new Rect(0, 0, getWidth(), getHeight()), use);
            canvas.restore();
        }
    }

    private Path letter(String mark) {
        Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
        text.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        text.setTextSize(100);
        Path path = new Path();
        text.getTextPath(mark, 0, mark.length(), 0, 0, path);
        RectF bounds = new RectF();
        path.computeBounds(bounds, true);
        // One unit tall and centred, so a canvas scale gives its height.
        Matrix fit = new Matrix();
        fit.setTranslate(-bounds.centerX(), -bounds.centerY());
        float high = Math.max(1, bounds.height());
        fit.postScale(1 / high, 1 / high);
        path.transform(fit);
        return path;
    }

    private Path z;
    private Path[] marks;

    /** app/Capri.cs Zs. */
    private void zs(Canvas canvas, float centreX, float centreY, boolean left) {
        if (z == null) {
            z = letter("z");
        }
        int side = left ? -1 : 1;
        for (int i = 0; i < 3; i++) {
            double t = now / 3.6 + i / 3.0;
            t -= Math.floor(t);
            int alpha = (int) (255 * (t < 0.15 ? t / 0.15 : t < 0.7 ? 1 : (1 - t) / 0.3));
            float high = size * (0.045f + 0.045f * (float) t);
            float x = side * (0.17f + 0.1f * (float) t + 0.02f * (float) Math.sin(t * 6 + i)) * size;
            float y = (-0.15f - 0.27f * (float) t) * size;
            canvas.save();
            canvas.translate(centreX + x, centreY + y);
            canvas.rotate(side * -12);
            canvas.scale(high, high);
            plain.setStyle(Paint.Style.STROKE);
            plain.setStrokeJoin(Paint.Join.ROUND);
            plain.setStrokeWidth(0.14f);
            plain.setColor(Color.argb(Math.max(0, alpha * 3 / 4), 8, 6, 10));
            canvas.drawPath(z, plain);
            plain.setStyle(Paint.Style.FILL);
            plain.setColor(PINK);
            plain.setAlpha(Math.max(0, Math.min(255, alpha)));
            canvas.drawPath(z, plain);
            canvas.restore();
        }
    }

    private void mark(Canvas canvas, Path shape, float x, float y, float angle, float scale, int colour, int alpha) {
        canvas.save();
        canvas.translate(x, y);
        canvas.rotate(angle);
        canvas.scale(scale, scale);
        plain.setStyle(Paint.Style.FILL);
        plain.setColor(colour);
        plain.setAlpha(Math.max(0, Math.min(255, alpha)));
        canvas.drawPath(shape, plain);
        canvas.restore();
    }

    /** app/Capri.cs Notes. */
    private void notes(Canvas canvas, float centreX, float centreY, boolean sitting) {
        if (marks == null) {
            marks = new Path[]{letter("♪"), letter("♫"), letter("♬")};
        }
        float high = size * 0.095f;
        float startY = sitting ? -0.1f * size : -0.25f * size;
        float outX = sitting ? 0.33f * size : 0.36f * size;
        for (Pet.Note note : notes) {
            double age = now - note.born, t = age / Pet.NOTE_LIFE;
            if (t <= 0 || t >= 1) {
                continue;
            }
            float pop = t < 0.08 ? (float) (t / 0.08 * 1.3) : t < 0.18 ? (float) (1.3 - (t - 0.08) / 0.1 * 0.3) : 1;
            int alpha = (int) (255 * (t < 0.65 ? 1 : (1 - t) / 0.35));
            float x = centreX + note.side * (outX + (float) (0.05 * t + 0.035 * Math.sin(t * 5 + note.seed)) * size);
            float y = centreY + startY - (float) (0.28 * t) * size;
            float angle = note.side * (float) (12 + 10 * Math.sin(note.seed + t * 4));
            float split = (float) (1.5 + 1.5 * Math.abs(Math.sin(note.seed * 7 + age * 23))) * size / 240;
            Path shape = marks[note.shape];
            mark(canvas, shape, x - split, y, angle, high * pop, NOTE_MINT, alpha * 3 / 5);
            mark(canvas, shape, x + split, y, angle, high * pop, RED, alpha * 3 / 5);
            mark(canvas, shape, x, y, angle, high * pop, PINK, alpha);
        }
    }
}
