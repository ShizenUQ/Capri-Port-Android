package app.capriai.capri;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Her behaviour on the screen, ported from capri-desktop's app/Capri.cs (and StandIns in app/Talk.cs).
 * No Android classes here, so it can be tested on any computer.
 *
 * Positions are the top left of her square (side = size), like "anchor" on the PC.
 */
final class Pet {
    // app/Capri.cs
    static final float SIT_RIGHT = 0.30f, SIT_Y = 0.79f, STAND_X = 0.5f, STAND_Y = 0.99f;
    static final float LIE_SCALE = 0.85f;
    static final float LIE_RIGHT = 0.5f + (0.806f - 0.5f) * LIE_SCALE;
    static final float LIE_SHIFT_Y = (SIT_Y - 0.5f) * (1 - LIE_SCALE) + 94f / 384 * LIE_SCALE;
    static final float LIE_HEIGHT = 250f / 384 * LIE_SCALE;
    static final double LIE_GAP = 480, LIE_SPREAD = 240, LIE_STAY = 120, LIE_STAY_SPREAD = 120;
    static final double NAP_GAP = 1500, NAP_SPREAD = 600;
    static final double SLEEP_AFTER = 120;
    static final double THROW_FROM = 1300, THROW_MOST = 7000, THROW_DRAG = 0.6, WALL_BOUNCE = 0.55,
            FLOOR_BOUNCE = 0.42, FLOOR_GRIP = 0.72, FLIGHT_LONGEST = 8;
    static final int PERCH_SLEEP_CELL = 4, IDLE_BLINK_FROM = 24, PERCH_BLINK_FROM = 28;
    static final double NOTE_LIFE = 1.5;

    static final class Clip {
        final String name;
        final String art;
        final int count;
        final double fps;
        final float height;
        final float shiftX;
        final float shiftY;

        Clip(String name, String art, int count, double fps, float height, float shiftX, float shiftY) {
            this.name = name;
            this.art = art;
            this.count = count;
            this.fps = fps;
            this.height = height;
            this.shiftX = shiftX;
            this.shiftY = shiftY;
        }
    }

    private static Clip standing(String name, String art, int count, double fps) {
        return new Clip(name, art, count, fps, 1.11f, 11f / 384 * 1.11f, 0);
    }

    private static Clip old(String name, int count, double fps) {
        return new Clip(name, name, count, fps, 1.11f, 0, 0);
    }

    private static Clip perched(String name, String art, int count, double fps) {
        return new Clip(name, art, count, fps, 1f, -26f / 384, 36f / 384);
    }

    private static Clip lain(String name, int count, double fps) {
        return new Clip(name, name, count, fps, LIE_HEIGHT, 0, LIE_SHIFT_Y);
    }

    static final Clip IDLE = standing("idle", "idle", 60, 24);
    static final Clip IDLE_BLINK = standing("idle_blink", "idle_blink", 8, 24);
    static final Clip IDLE_BLINK_GLITCH = standing("idle_blink_glitch", "idle_blink_glitch", 8, 24);
    // Her old glitch, grin, wake, arrive and leave: on her new art the idle loop plays with a glitch under her.
    static final Clip GLITCH = standing("glitch", "idle", 10, 15);
    static final Clip GRIN = standing("grin", "idle", 16, 8);
    static final Clip WAKE = standing("wake", "idle", 13, 15);
    static final Clip ARRIVE = standing("arrive", "idle", 14, 15);
    static final Clip LEAVE = standing("leave", "idle", 12, 15);
    static final Clip DANCE = standing("dance", "idle", 60, 24);
    static final Clip WALK = old("walk", 12, 12);
    static final Clip SLEEP = old("sleep", 16, 6);
    static final Clip DANGLE = old("dangle", 24, 10);
    static final Clip PERCH = perched("perch", "perch", 60, 30);
    static final Clip PERCH_BLINK = perched("perch_blink", "perch_blink", 8, 30);
    static final Clip PERCH_BLINK_GLITCH = perched("perch_blink_glitch", "perch_blink_glitch", 8, 30);
    static final Clip PERCH_SLEEP = perched("perch_sleep", "perch_blink", 8, 30);
    static final Clip PERCH_GLITCH = perched("perch_glitch", "perch_glitch", 10, 15);
    static final Clip PERCH_ARRIVE = perched("perch_arrive", "perch_arrive", 14, 15);
    static final Clip PERCH_LEAVE = perched("perch_leave", "perch_leave", 12, 15);
    static final Clip PERCH_MUSIC = perched("perch_music", "perch_music", 60, 30);
    static final Clip LAYDOWN = lain("laydown", 60, 30);
    static final Clip LAYDOWN_BLINK = lain("laydown_blink", 8, 30);
    static final Clip LAYDOWN_BLINK_GLITCH = lain("laydown_blink_glitch", 8, 30);
    static final Clip LAYDOWN_SLEEP = lain("laydown_sleep", 60, 30);
    static final Clip LAYDOWN_GLITCH = lain("laydown_glitch", 10, 15);
    static final Clip LAYDOWN_LEAVE = lain("laydown_leave", 12, 15);

    private static final double[] UNDER_GLITCH = {0.5, 1.0, 0.8, 1.0, 0.6, 0.9, 0.5, 0.7, 0.3, 0.1};
    private static final double[] UNDER_ARRIVE = {1.0, 1.0, 1.0, 1.0, 1.0, 0.9, 0.8, 0.9, 0.7, 0.6, 0.45, 0.3, 0.15, 0.05};
    private static final double[] UNDER_LEAVE = {0.1, 0.3, 0.5, 0.7, 0.9, 1.0, 1.0, 1.0, 1.0, 1.0, 1.0, 1.0};
    private static final double[] UNDER_WAKE = {1.0, 0.9, 1.0, 0.8, 0.9, 0.7, 0.8, 0.6, 0.5, 0.4, 0.3, 0.2, 0.1};
    private static final double[] UNDER_GRIN = {0.6, 0.3, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0};

    /** What to draw now. */
    static final class Frame {
        Clip clip;
        Clip art;
        int cell;
        double under;
        int underSeed;
        float bob;
        boolean zs;
        boolean mirrored;
    }

    static final class Note {
        double born;
        int side;
        int shape;
        double seed;
    }

    private final Random random;
    final List<Note> notes = new ArrayList<>();

    int size;
    int screenWidth;
    int screenHeight;
    /** The bottom of the usable screen: the "taskbar" she sits on. */
    int ground;

    double x;
    double y;
    boolean facingLeft;
    boolean seated;
    boolean lying;
    boolean dragging;
    boolean falling;
    boolean thrown;
    boolean walking;
    boolean music;
    boolean sitting = true;
    boolean gone;
    private boolean leaving;

    private Clip clip = IDLE;
    private double clipStart;
    private double last;
    private double lastInput;
    private int cycle = -1;
    private Clip blinkWith;
    private double nextGlitch;
    private double nextNap;
    private double nextLie = -1;
    private double lieUntil = -1;
    private double napUntil = -1;
    private double nextWander;
    private double walkTo;
    private double speedX;
    private double speedY;
    private double flightStart;
    private double nextNote;
    private int noteSide = 1;
    private int underSeed;

    Pet(Random random, int size, int screenWidth, int screenHeight, int ground, double now) {
        this.random = random;
        resize(size, screenWidth, screenHeight, ground);
        last = now;
        lastInput = now;
        nextGlitch = now + 30 + random.nextDouble() * 30;
        nextNap = now + NAP_GAP + random.nextDouble() * NAP_SPREAD;
        nextWander = now + 20 + random.nextDouble() * 40;
        x = screenWidth - size;
        y = screenHeight / 3.0;
        play(ARRIVE, now);
    }

    void resize(int size, int screenWidth, int screenHeight, int ground) {
        this.size = size;
        this.screenWidth = screenWidth;
        this.screenHeight = screenHeight;
        this.ground = ground;
        if (seated) {
            y = seatTop();
            x = clamp(x, -size * 0.15, screenWidth - size * 0.85);
        }
    }

    Clip clip() {
        return clip;
    }

    boolean asleep() {
        return clip == SLEEP || clip == PERCH_SLEEP || clip == LAYDOWN_SLEEP;
    }

    private float sitX() {
        float right = lying ? LIE_RIGHT : SIT_RIGHT;
        return facingLeft ? 1 - right : right;
    }

    /** Where her square goes when she sits: her hip on the ledge, her feet never past the bottom of the screen. */
    private double seatTop() {
        double hip = Math.min(ground, screenHeight - size * (1.094 - SIT_Y));
        return hip - size * SIT_Y;
    }

    private double standTop() {
        double feet = seated ? Math.min(ground, screenHeight - size * (1.094 - SIT_Y)) : ground;
        return feet - size * STAND_Y;
    }

    /** From lying back to sitting, her hip where it was. */
    private void sitUp() {
        if (!lying) {
            return;
        }
        double hip = x + size * sitX();
        lying = false;
        x = hip - size * sitX();
        y = seatTop();
    }

    private void play(Clip next, double now) {
        clip = next;
        clipStart = now;
        cycle = -1;
        blinkWith = null;
        underSeed++;
    }

    /** Any touch anywhere on the phone, as the PC counts any key or mouse move. */
    void input(double now) {
        lastInput = now;
        if (asleep() && napUntil < 0) {
            wake(now);
        }
    }

    void wake(double now) {
        lastInput = now;
        napUntil = -1;
        nextLie = -1;
        if (!asleep()) {
            return;
        }
        if (clip == PERCH_SLEEP) {
            play(PERCH, now);
            blinkWith = PERCH_BLINK;
        } else if (clip == LAYDOWN_SLEEP) {
            play(LAYDOWN, now);
        } else {
            play(WAKE, now);
        }
    }

    private void sleepNow(double now) {
        walking = false;
        play(lying ? LAYDOWN_SLEEP : seated ? PERCH_SLEEP : SLEEP, now);
    }

    void pat(double now) {
        lastInput = now;
        if (asleep()) {
            wake(now);
            return;
        }
        endWalk(now);
        if (lying) {
            play(LAYDOWN, now);
            blinkWith = LAYDOWN_BLINK;
        } else if (seated) {
            play(PERCH, now);
            blinkWith = PERCH_BLINK;
        } else {
            play(GRIN, now);
        }
    }

    void grab(double now) {
        lastInput = now;
        napUntil = -1;
        nextLie = -1;
        dragging = true;
        falling = false;
        thrown = false;
        walking = false;
        seated = false;
        lying = false;
        leaving = false;
        play(DANGLE, now);
    }

    void dragTo(double left, double top) {
        x = left;
        y = top;
    }

    void release(double vx, double vy, double now) {
        lastInput = now;
        dragging = false;
        double speed = Math.hypot(vx, vy);
        double hard = THROW_FROM * size / 240.0;
        if (speed >= hard) {
            double most = THROW_MOST * size / 240.0;
            double scale = Math.min(1, most / speed);
            speedX = vx * scale;
            speedY = vy * scale;
            thrown = true;
            falling = true;
            flightStart = now;
        } else {
            drop(now);
        }
    }

    private void drop(double now) {
        speedY = 0;
        thrown = false;
        if (!sitting && y >= standTop() - 1) {
            falling = false;
            y = standTop();
            play(IDLE, now);
            return;
        }
        falling = true;
        if (clip != DANGLE) {
            play(DANGLE, now);
        }
    }

    void setSitting(boolean on, double now) {
        sitting = on;
        if (dragging || falling || gone) {
            return;
        }
        walking = false;
        if (on && !seated) {
            drop(now);
        } else if (!on && (seated || lying)) {
            sitUp();
            y = standTop();
            seated = false;
            play(IDLE, now);
        }
    }

    void leave(double now) {
        if (leaving) {
            return;
        }
        leaving = true;
        dragging = false;
        falling = false;
        walking = false;
        play(lying ? LAYDOWN_LEAVE : seated ? PERCH_LEAVE : LEAVE, now);
    }

    private void land(double now) {
        falling = false;
        thrown = false;
        speedX = speedY = 0;
        if (sitting) {
            seated = true;
            y = seatTop();
            x = clamp(x, -size * 0.15, screenWidth - size * 0.85);
            play(PERCH_GLITCH, now);
        } else {
            y = standTop();
            x = clamp(x, -size * 0.2, screenWidth - size * 0.8);
            play(GLITCH, now);
        }
        nextWander = now + 45 + random.nextDouble() * 75;
    }

    private void tumble(double now, double step) {
        double gravity = size * 11.0;
        double floor = sitting ? seatTop() : standTop();
        if (!thrown) {
            speedY += gravity * step;
            y += speedY * step;
            if (y >= floor) {
                land(now);
            }
            return;
        }
        double left = -size * 0.2;
        double right = screenWidth - size * 0.8;
        int parts = Math.max(1, (int) Math.ceil(step / 0.004));
        double dt = step / parts;
        for (int i = 0; i < parts; i++) {
            speedY += gravity * dt;
            double keep = Math.exp(-THROW_DRAG * dt);
            speedX *= keep;
            speedY *= keep;
            x += speedX * dt;
            y += speedY * dt;
            if (x < left) {
                x = left;
                speedX = Math.abs(speedX) * WALL_BOUNCE;
            } else if (x > right) {
                x = right;
                speedX = -Math.abs(speedX) * WALL_BOUNCE;
            }
            if (y < -size * 0.1) {
                y = -size * 0.1;
                speedY = Math.abs(speedY) * WALL_BOUNCE;
            }
            if (y >= floor && speedY > 0) {
                y = floor;
                if (speedY < size * 2.2 || now - flightStart > FLIGHT_LONGEST) {
                    land(now);
                    return;
                }
                speedY = -speedY * FLOOR_BOUNCE;
                speedX *= FLOOR_GRIP;
            }
        }
    }

    /** app/Capri.cs WalkTarget. */
    static double walkTarget(double at, double from, double to, int size, double side, double length) {
        double shortest = size / 2.0;
        double longest = size * 3.0;
        boolean right = side < 0.5;
        if ((right ? to - at : at - from) < shortest) {
            right = !right;
        }
        double room = Math.min(longest, right ? to - at : at - from);
        if (room < shortest) {
            return at;
        }
        double step = shortest + (room - shortest) * length;
        return right ? at + step : at - step;
    }

    boolean startWalk(double now) {
        if (walking || falling || dragging || lying || asleep() || music || leaving) {
            return false;
        }
        double target = walkTarget(x, -size * 0.2, screenWidth - size * 0.8, size, random.nextDouble(), random.nextDouble());
        if (target == x) {
            return false;
        }
        walkTo = target;
        walking = true;
        facingLeft = target < x;
        y = standTop();
        play(WALK, now);
        return true;
    }

    private void endWalk(double now) {
        if (!walking) {
            return;
        }
        walking = false;
        if (seated) {
            y = seatTop();
            play(PERCH_GLITCH, now);
        } else {
            play(IDLE, now);
        }
    }

    private Clip rest() {
        return lying ? LAYDOWN : seated ? PERCH : IDLE;
    }

    private void behave(double now) {
        if (dragging || falling || leaving) {
            return;
        }
        if (walking) {
            return;
        }
        boolean still = clip == IDLE || clip == PERCH || clip == LAYDOWN;
        if (music) {
            napUntil = -1;
            nextLie = -1;
            if (asleep()) {
                wake(now);
                return;
            }
            if (lying) {
                sitUp();
                play(PERCH, now);
                still = true;
            }
            Clip jam = seated ? PERCH_MUSIC : DANCE;
            if (still) {
                play(jam, now);
            }
            return;
        }
        if (clip == PERCH_MUSIC || clip == DANCE) {
            play(rest(), now);
            return;
        }
        if (napUntil >= 0 && now >= napUntil) {
            wake(now);
            return;
        }
        if (asleep()) {
            return;
        }
        if (still && now - lastInput >= SLEEP_AFTER) {
            sleepNow(now);
            return;
        }
        if (still && now >= nextNap) {
            nextNap = now + NAP_GAP + random.nextDouble() * NAP_SPREAD;
            napUntil = now + LIE_STAY;
            sleepNow(now);
            return;
        }
        if (lying && now >= lieUntil && clip == LAYDOWN) {
            sitUp();
            nextLie = -1;
            play(PERCH, now);
            return;
        }
        if (seated && !lying && clip == PERCH) {
            if (nextLie < 0) {
                nextLie = now + LIE_GAP + random.nextDouble() * LIE_SPREAD;
            } else if (now >= nextLie) {
                lying = true;
                lieUntil = now + LIE_STAY + random.nextDouble() * LIE_STAY_SPREAD;
                // Her hip stays where it was; her body reaches back along the ledge from it.
                x += size * ((facingLeft ? 1 - SIT_RIGHT : SIT_RIGHT) - sitX());
                play(LAYDOWN, now);
                return;
            }
        }
        if (still && !lying && now >= nextWander) {
            nextWander = now + 45 + random.nextDouble() * 75;
            startWalk(now);
        }
    }

    private void jam(double now) {
        for (int i = notes.size() - 1; i >= 0; i--) {
            if (now - notes.get(i).born > NOTE_LIFE) {
                notes.remove(i);
            }
        }
        if ((clip != DANCE && clip != PERCH_MUSIC) || now < nextNote || notes.size() >= 5) {
            return;
        }
        // The PC's own pace when it has no beat to follow. A phone app can't listen to other apps' sound for one.
        nextNote = now + 1.3 + random.nextDouble() * 0.6;
        if (random.nextDouble() < 0.75) {
            noteSide = -noteSide;
        }
        Note note = new Note();
        note.born = now;
        note.side = noteSide;
        note.shape = random.nextInt(3);
        note.seed = random.nextDouble() * 100;
        notes.add(note);
    }

    Frame advance(double now) {
        double step = Math.max(0, Math.min(0.05, now - last));
        last = now;
        if (falling) {
            tumble(now, step);
        }
        if (walking) {
            double move = size * 0.42 * step;
            if (Math.abs(walkTo - x) <= move) {
                x = walkTo;
                endWalk(now);
            } else {
                x += Math.signum(walkTo - x) * move;
            }
        }
        behave(now);

        int index = Math.max(0, (int) ((now - clipStart) * clip.fps));
        if (clip == LEAVE || clip == PERCH_LEAVE || clip == LAYDOWN_LEAVE) {
            if (index >= clip.count) {
                gone = true;
                index = clip.count - 1;
            }
        } else if (clip == ARRIVE && index >= clip.count) {
            play(IDLE, now);
            index = 0;
            drop(now);
        } else if ((clip == GLITCH && index >= clip.count) || (clip == WAKE && index >= clip.count)
                || (clip == GRIN && index >= clip.count * 2)) {
            play(IDLE, now);
            index = 0;
        } else if (clip == PERCH_GLITCH && index >= clip.count) {
            play(PERCH, now);
            index = 0;
        } else if (clip == LAYDOWN_GLITCH && index >= clip.count) {
            play(LAYDOWN, now);
            index = 0;
        }
        jam(now);

        Frame frame = new Frame();
        frame.clip = clip;
        frame.art = clip;
        frame.cell = index % clip.count;
        frame.mirrored = facingLeft;
        double[] under = clip == GLITCH ? UNDER_GLITCH : clip == ARRIVE ? UNDER_ARRIVE : clip == LEAVE ? UNDER_LEAVE
                : clip == WAKE ? UNDER_WAKE : clip == GRIN ? UNDER_GRIN : null;
        if (under != null) {
            int at = index % under.length;
            frame.under = under[at];
            frame.underSeed = underSeed * 16 + at;
            // Her loop keeps playing on top, at its own speed.
            frame.art = IDLE;
            frame.cell = (int) (now * IDLE.fps) % IDLE.count;
        } else if (clip == DANCE) {
            frame.art = IDLE;
        } else if (clip == PERCH_SLEEP) {
            frame.cell = PERCH_SLEEP_CELL;
            frame.art = PERCH_BLINK;
            frame.bob = (float) (Math.sin(now * 1.2) * size / 80);
            frame.zs = true;
        } else if (clip == IDLE || clip == PERCH || clip == LAYDOWN) {
            int turn = index / clip.count;
            if (turn != cycle) {
                boolean first = cycle < 0;
                cycle = turn;
                if (!first) {
                    double roll = random.nextDouble();
                    blinkWith = roll < 0.1 ? blink(true) : roll < 0.55 ? blink(false) : null;
                    if (now >= nextGlitch) {
                        nextGlitch = now + 30 + random.nextDouble() * 30;
                        play(clip == PERCH ? PERCH_GLITCH : clip == LAYDOWN ? LAYDOWN_GLITCH : GLITCH, now);
                        return advance(now);
                    }
                }
            }
            int from = clip == IDLE ? IDLE_BLINK_FROM : PERCH_BLINK_FROM;
            if (blinkWith != null && frame.cell >= from && frame.cell < from + blinkWith.count) {
                frame.art = blinkWith;
                frame.cell -= from;
            }
        }
        return frame;
    }

    private Clip blink(boolean glitchy) {
        if (clip == PERCH) {
            return glitchy ? PERCH_BLINK_GLITCH : PERCH_BLINK;
        }
        if (clip == LAYDOWN) {
            return glitchy ? LAYDOWN_BLINK_GLITCH : LAYDOWN_BLINK;
        }
        return glitchy ? IDLE_BLINK_GLITCH : IDLE_BLINK;
    }

    private static double clamp(double value, double low, double high) {
        return Math.max(low, Math.min(value, high));
    }
}
