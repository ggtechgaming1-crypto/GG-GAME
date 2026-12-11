package com.gg.neondodge;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.RectF;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.SurfaceHolder;
import android.view.SurfaceView;

/**
 * GG Dodge game loop. A SurfaceView with a dedicated render thread running at
 * ~60fps: it scales the engine's virtual arena (1000 x 1600) to the real surface
 * (leaving a safe HUD strip on top), feeds touch drag steering into the engine,
 * and delegates all painting to {@link NeonRenderer}.
 */
public class GameView extends SurfaceView implements SurfaceHolder.Callback, Runnable {

    private final GameEngine engine = new GameEngine();
    private final NeonRenderer renderer = new NeonRenderer();
    private final SharedPreferences prefs;
    private final RectF hitRect = new RectF();

    private Thread thread;
    private volatile boolean running = false;
    private volatile boolean surfaceReady = false;

    private int viewW = 1, viewH = 1;
    private float scale = 1f, offX = 0f, offY = 0f;

    private int shownBest = 0;
    private boolean dragging = false;
    private Music music;
    private boolean muted = false;
    private float shake = 0f;
    private boolean wasPlaying = false;
    /** True while the killer giant is busy laughing at the player. */
    public volatile boolean laughLoud = false;
    /** Countdown + name used to draw the "HAHAHA <NAME>" taunt after a boss kill. */
    private float hahaTimer = 0f;
    private String hahaName = "";

    public float getHahaTimer() { return hahaTimer; }
    public String getHahaName() { return hahaName == null ? "" : hahaName; }

    /** Drives the killer-laugh taunt overlay. */
    private void laughEvents() {
        if (hahaTimer > 0f) {
            hahaTimer -= 0.016f;
            if (hahaTimer < 0f) hahaTimer = 0f;
        }
    }

    public GameView(Context context) {
        super(context);
        prefs = context.getSharedPreferences(MainActivity.PREFS, Context.MODE_PRIVATE);
        shownBest = prefs.getInt(MainActivity.KEY_BEST, 0);
        engine.setBestScore(shownBest);
        music = new Music(context.getApplicationContext());
        muted = !music.isEnabled();
        getHolder().addCallback(this);
        setFocusable(true);
    }

    /** Background music + sound-effect engine (may be null in tests). */
    public Music getMusic() { return music; }

    /** Mute / unmute music and effects; returns the new muted state. */
    public boolean toggleMute() {
        if (music != null) {
            music.toggle();
            muted = !music.isEnabled();
            if (muted) music.pause(); else music.start();
        } else {
            muted = !muted;
        }
        return muted;
    }

    public boolean isMuted() { return muted; }

    /** Called by the activity so the arena matches the real aspect ratio. */
    public void setArenaWidth(float w) { engine.setArenaWidth(w); }

    /** Persisted best score shown in the HUD. */
    public int getBestScore() { return Math.max(engine.getBestScore(), shownBest); }

    /** Current virtual arena width (used to restore the exact layout). */
    public float getArenaWidth() { return engine.getArenaWidth(); }

    @Override public void surfaceCreated(SurfaceHolder holder) { startLoop(); }

    @Override public void surfaceChanged(SurfaceHolder holder, int f, int w, int h) {
        viewW = Math.max(1, w);
        viewH = Math.max(1, h);
        layoutArena();
        renderer.buildStars(viewW, viewH);
        startLoop();
    }

    @Override public void surfaceDestroyed(SurfaceHolder holder) {
        surfaceReady = false;
        stopLoop();
    }

    private void startLoop() {
        if (thread != null) return;
        running = true;
        thread = new Thread(this, "neon-render");
        thread.start();
        surfaceReady = true;
    }

    private void stopLoop() {
        running = false;
        surfaceReady = false;
        Thread t = thread;
        thread = null;
        if (t != null) {
            try { t.join(500); } catch (InterruptedException ignored) { Thread.currentThread().interrupt(); }
        }
    }

    private void layoutArena() {
        float hud = NeonRenderer.hudHeight(viewH);
        float playH = Math.max(1f, viewH - hud);
        scale = Math.min(viewW / GameEngine.DEFAULT_ARENA_W, playH / GameEngine.ARENA_H);
        offX = (viewW - GameEngine.DEFAULT_ARENA_W * scale) * 0.5f;
        offY = hud + (playH - GameEngine.ARENA_H * scale) * 0.5f;
    }

    /** Runnable entry point: the ~60fps simulation + render loop. */
    @Override public void run() {
        long prev = SystemClock.uptimeMillis();
            while (running && surfaceReady) {
                long now = SystemClock.uptimeMillis();
                float dt = (now - prev) / 1000f;
                prev = now;
                if (dt > 0.05f) dt = 0.05f;
                if (engine.isPlaying()) engine.update(dt);
                monsterEvents();
                crashEvents();
                laughEvents();

                Canvas c = null;
                SurfaceHolder h = getHolder();
                try {
                    c = h.lockCanvas();
                    if (c != null) {
                        renderer.mutedHint = muted;
                        renderer.hahaTimer = getHahaTimer();
                        renderer.hahaName = getHahaName();
                        renderer.draw(c, engine, viewW, viewH, scale, offX, offY);
                    }
                } finally {
                    if (c != null) {
                        try { h.unlockCanvasAndPost(c); } catch (Exception ignored) { }
                    }
                }
                long sleep = 16L - (SystemClock.uptimeMillis() - now);
                if (sleep > 0) {
                    try { Thread.sleep(sleep); } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                }
            }
    }

    /* -------------------------------- audio -------------------------------- */

    /** Music speed follows the game's difficulty; the boss gets a roarer bass hit. */
    private void monsterEvents() {
        if (music == null) return;
        if (engine.consumeMonsterAppeared()) { music.sfxRoar(); shake = 16f; }
        music.setIntensity(engine.getDifficulty());
    }

    private void crashEvents() {
        if (engine.isPlaying()) { wasPlaying = true; return; }
        if (!wasPlaying) return;
        wasPlaying = false;
        if (music != null) {
            if (engine.isKillerMonster()) {
                // Boss killed you -> it laughs at you.
                music.sfxLaugh();
                hahaTimer = 3.2f;
                hahaName = engine.getKillerName();
            } else {
                music.sfxCrash();
            }
        }
        shake = 22f;
        if (engine.getScore() > shownBest) {
            shownBest = engine.getScore();
            prefs.edit().putInt(MainActivity.KEY_BEST, shownBest).apply();
        }
    }

    /** Exposed to the activity so audio stops with the window. */
    public void onPauseMusic() { pauseAudio(); }

    /** Exposed to the activity so audio restarts with the window. */
    public void onResumeMusic() { if (!muted) resumeAudio(); }

    public void pauseAudio() { if (music != null) music.pause(); }

    /** Exposed to the activity so audio restarts with the window. */
    public void resumeAudio() { if (music != null && music.isEnabled()) music.start(); }

    public boolean isMusicEnabled() { return music != null && music.isEnabled(); }

    public void toggleMusic() {
        if (music == null) return;
        music.toggle();
        if (music.isEnabled()) music.start(); else music.pause();
    }

    /** Screen shake amount consumed by the renderer each frame. */
    public float takeShake() {
        float s = shake;
        shake = 0f;
        return s;
    }

    /* -------------------------------- input -------------------------------- */

    private float arenaXOf(float screenX) { return (screenX - offX) / Math.max(0.0001f, scale); }

    private boolean inRestart(float px, float py) {
        NeonRenderer.restartButtonRect(viewW, viewH, hitRect);
        return hitRect.contains(px, py);
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        float px = e.getX(), py = e.getY();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                if (NeonRenderer.muteButtonRect(viewW, viewH, hitRect).contains(px, py)) {
                    toggleMute();
                    return true;
                }
                if (engine.isGameOver()) {
                    if (inRestart(px, py)) restart();
                } else {
                    dragging = true;
                    engine.setTargetX(arenaXOf(px));
                }
                return true;
            case MotionEvent.ACTION_MOVE:
                if (dragging && engine.isPlaying()) engine.setTargetX(arenaXOf(px));
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (engine.isGameOver() && inRestart(px, py)) restart();
                dragging = false;
                return true;
            default:
                return super.onTouchEvent(e);
        }
    }

    /** Persist the best score and start a fresh round. */
    public void restart() {
        int best = Math.max(engine.getBestScore(), shownBest);
        if (best > shownBest) {
            shownBest = best;
            prefs.edit().putInt(MainActivity.KEY_BEST, best).apply();
        }
        engine.setBestScore(shownBest);
        engine.reset();
        dragging = false;
    }

    /** Called from the activity when the game pauses. */
    public void persistBest() {
        int best = Math.max(engine.getBestScore(), shownBest);
        if (best > shownBest || prefs.getInt(MainActivity.KEY_BEST, 0) != best) {
            shownBest = best;
            prefs.edit().putInt(MainActivity.KEY_BEST, best).apply();
        }
    }
}
