package com.gg.neondodge;

import java.util.Random;

/**
 * Pure Java simulation core for GG Dodge. ZERO android.* imports so the whole
 * game loop can be unit tested on a desktop JVM (see main() below and the
 * extended suite in EngineSelfTest.java).
 *
 * Virtual arena: 1000 x 1600 units, origin top-left, y grows downward. The
 * renderer scales the arena to the real surface, and the arena WIDTH is
 * adjustable so the ship never lands outside the visible screen on tall phones.
 */
public class GameEngine {

    public static final int STATE_PLAYING = 0;
    public static final int STATE_GAME_OVER = 1;

    public static final float ARENA_H = 1600f;
    public static final float DEFAULT_ARENA_W = 1000f;

    public static final float PLAYER_W = 88f;
    public static final float PLAYER_H = 112f;
    /** Vertical anchor of the ship (arena units from the top). */
    public static final float PLAYER_Y = ARENA_H - 300f;

    /** Max ship speed in arena units per second. */
    public static final float PLAYER_SPEED = 1500f;
    /** Exponential smoothing factor for smooth drag steering. */
    public static final float PLAYER_SMOOTH = 14f;

    /** Forgiving hitbox: only ~28% of the visual half-size counts. */
    public static final float PLAYER_HIT_RX = PLAYER_W * 0.28f;
    public static final float PLAYER_HIT_RY = PLAYER_H * 0.28f;
    private static final float OBSTACLE_HIT_SCALE = 0.78f;
    private static final float EDGE_MARGIN = 30f;

    private static final int MAX_OBSTACLES = 32;
    private static final float OBSTACLE_R_MIN = 22f;
    private static final float OBSTACLE_R_MAX = 46f;
    private static final int POINTS_PER_PASS = 10;

    private int state = STATE_PLAYING;
    private float arenaW = DEFAULT_ARENA_W;

    private float playerX = DEFAULT_ARENA_W * 0.5f;
    private float targetX = DEFAULT_ARENA_W * 0.5f;

    private float scoreFloat = 0f;
    private int score = 0;
    private int bestScore = 0;
    private boolean newBest = false;

    private float elapsed = 0f;
    private float difficulty = 1f;

    private boolean spawningEnabled = true;
    private float spawnTimer = 0.9f;

    /* ------------------------- rare giant monster event ---------------------
     * Occasionally a huge one eyed monster slams down from the top of the
     * screen, then glides sideways while it descends. It is a single live
     * entity (index MONSTER_SLOT in the obstacle arrays) flagged by obMon[]. */
    private static final int MONSTER_SLOT = 0;
    private static final float MONSTER_R_MIN = 168f;
    private static final float MONSTER_R_MAX = 226f;
    private static final float MONSTER_MIN_GAP = 9f;
    /** Bosses fall TWICE as fast as a normal meteor of the same difficulty. */
    private static final float MONSTER_SPEED_MULT = 2f;
    /** Bosses also cruise sideways twice as fast. */
    private static final float MONSTER_CRUISE_MULT = 2f;
    private float monsterTimer = 13f;
    private boolean monsterJustAppeared = false;
    private final boolean[] obMon = new boolean[MAX_OBSTACLES];
    private final float[] obCX = new float[MAX_OBSTACLES];   // horizontal cruise velocity

    /* Comedy boss cast — each giant monster is one of the five friends and it
     * always keeps its own silly name while it is on the field. */
    public static final String[] MONSTER_NAMES = {
            "MOTU NAHID",
            "GULAB GUNDA",
            "DILSHAD DON",
            "HAMID HATHODA",
            "ABRAR BHAKKAS"
    };
    private final String[] obName = new String[MAX_OBSTACLES];
    private String lastMonsterName = "";
    private int monstersSpawned = 0;
    private String killerName = "";
    private boolean killerMonster = false;

    private final float[] obX = new float[MAX_OBSTACLES];
    private final float[] obY = new float[MAX_OBSTACLES];
    private final float[] obR = new float[MAX_OBSTACLES];
    private final float[] obV = new float[MAX_OBSTACLES];
    private final float[] obSpin = new float[MAX_OBSTACLES];
    private int obCount = 0;
    private final Random rng = new Random();

    public GameEngine() { reset(); }

    /* ----------------------------- control API ----------------------------- */

    /** Match the arena to the real surface aspect ratio (called by the view). */
    public void setArenaWidth(float w) {
        if (w < 400f) w = 400f;
        if (w > 2400f) w = 2400f;
        float ratio = (arenaW > 0f) ? (w / arenaW) : 1f;
        playerX *= ratio;
        targetX *= ratio;
        arenaW = w;
        playerX = clamp(playerX, EDGE_MARGIN, arenaW - EDGE_MARGIN);
        targetX = clamp(targetX, EDGE_MARGIN, arenaW - EDGE_MARGIN);
    }

    /** Absolute steering target in arena units (touch drag). */
    public void setTargetX(float x) { targetX = clamp(x, EDGE_MARGIN, arenaW - EDGE_MARGIN); }

    /** Relative steering (keys / left-right pads). */
    public void steer(float dx) { setTargetX(targetX + dx); }

    public void setSeed(long seed) { rng.setSeed(seed); }
    /** Test hook: pauses automatic spawning. */
    public void setSpawningEnabled(boolean enabled) { spawningEnabled = enabled; }
    public void setBestScore(int best) { if (best > 0) bestScore = best; }

    /** Full round reset. Keeps arena width and best score. */
    public void reset() {
        state = STATE_PLAYING;
        elapsed = 0f;
        difficulty = 1f;
        scoreFloat = 0f;
        score = 0;
        newBest = false;
        obCount = 0;
        spawnTimer = 0.9f;
        monsterTimer = 13f;
        monsterJustAppeared = false;
        playerX = arenaW * 0.5f;
        targetX = arenaW * 0.5f;
    }

    /* ------------------------------ simulation ----------------------------- */

    /** Advance the simulation by dt seconds (clamped internally for stability). */
    public void update(float dt) {
        if (state != STATE_PLAYING || dt <= 0f) return;
        if (dt > 0.05f) dt = 0.05f;
        elapsed += dt;
        difficulty = 1f + Math.min(2.6f, elapsed * 0.05f);
        movePlayer(dt);
        scoreFloat += dt * (80f + 25f * (difficulty - 1f));
        score = (int) scoreFloat;
        spawnLogic(dt);
        monsterLogic(dt);
        moveObstacles(dt);
        checkCollisions();
    }

    private void movePlayer(float dt) {
        float lerp = 1f - (float) Math.exp(-PLAYER_SMOOTH * dt);
        float delta = (targetX - playerX) * lerp;
        float max = PLAYER_SPEED * dt;
        if (delta > max) delta = max; else if (delta < -max) delta = -max;
        playerX = clamp(playerX + delta, EDGE_MARGIN, arenaW - EDGE_MARGIN);
    }

    private void spawnLogic(float dt) {
        if (!spawningEnabled) return;
        spawnTimer -= dt;
        if (spawnTimer > 0f || obCount >= MAX_OBSTACLES) return;
        float r = OBSTACLE_R_MIN + rng.nextFloat() * (OBSTACLE_R_MAX - OBSTACLE_R_MIN);
        float m = r + 12f;
        float x = m + rng.nextFloat() * Math.max(1f, arenaW - m * 2f);
        debugSpawn(x, -r - 10f, r, fallSpeed() * (0.85f + rng.nextFloat() * 0.4f));
        spawnTimer = spawnInterval();
    }

    /** Test / inspection hook: place one obstacle manually. */
    public void debugSpawn(float x, float y, float r, float speed) {
        if (obCount >= MAX_OBSTACLES) return;
        int i = obCount++;
        obX[i] = x; obY[i] = y; obR[i] = r; obV[i] = speed;
        obSpin[i] = rng.nextFloat() * 6.2831855f;
        obMon[i] = false; obCX[i] = 0f;
    }

    /** Test / inspection hook: force the giant monster onto the field now. */
    public void debugSpawnMonster() { spawnMonster(); }

    /**
     * Rare monster director: once the ship has survived MONSTER_MIN_GAP seconds
     * the next timer expiry drops a giant boss from above the screen.
     */
    private void monsterLogic(float dt) {
        if (!spawningEnabled) return;
        if (hasMonster()) return;
        if (elapsed < MONSTER_MIN_GAP) return;
        monsterTimer -= dt;
        if (monsterTimer > 0f) return;
        spawnMonster();
        // Bosses now show up much more often so all five friends get a turn.
        monsterTimer = 8f + rng.nextFloat() * 7f;
    }

    private void spawnMonster() {
        if (obCount >= MAX_OBSTACLES) return;
        float r = MONSTER_R_MIN + rng.nextFloat() * (MONSTER_R_MAX - MONSTER_R_MIN);
        float m = r + 10f;
        float x = m + rng.nextFloat() * Math.max(1f, arenaW - m * 2f);
        int i = obCount++;
        obX[i] = x; obY[i] = -r * 1.25f; obR[i] = r;
        // 2x speed: bosses dive twice as fast and cannot be out-waited.
        obV[i] = fallSpeed() * MONSTER_SPEED_MULT;
        obSpin[i] = 0f; obMon[i] = true;
        // Every boss gets its own funny friend name, rotating through the list.
        obName[i] = MONSTER_NAMES[monstersSpawned % MONSTER_NAMES.length];
        lastMonsterName = obName[i];
        monstersSpawned++;
        // Hand-picked slot so the renderer keeps one stable boss draw target.
        if (i != MONSTER_SLOT) swapObstacles(i, MONSTER_SLOT);
        obCX[MONSTER_SLOT] = (rng.nextFloat() - 0.5f) * 320f * MONSTER_CRUISE_MULT;
        monsterJustAppeared = true;
    }

    /** Funny friend name of the boss at obstacle index i (or "" if not a boss). */
    public String getMonsterName(int i) {
        if (i < 0 || i >= obCount || !obMon[i] || obName[i] == null) return "";
        return obName[i];
    }

    /** Name of the most recently spawned boss. */
    public String getLastMonsterName() { return lastMonsterName; }

    /** Name of the boss currently falling in, used by the warning banner. */
    public String getIncomingMonsterName() {
        int mi = getMonsterIndex();
        if (mi >= 0 && obName[mi] != null && obName[mi].length() > 0) return obName[mi];
        return lastMonsterName;
    }

    /** True if the last crash was caused by a named giant boss. */
    public boolean isKillerMonster() { return killerMonster; }

    /** Name of the boss that just ended the run ("" if a plain meteor hit). */
    public String getKillerName() { return killerName; }

    private void swapObstacles(int a, int b) {
        float t;
        t = obX[a]; obX[a] = obX[b]; obX[b] = t;
        t = obY[a]; obY[a] = obY[b]; obY[b] = t;
        t = obR[a]; obR[a] = obR[b]; obR[b] = t;
        t = obV[a]; obV[a] = obV[b]; obV[b] = t;
        t = obSpin[a]; obSpin[a] = obSpin[b]; obSpin[b] = t;
        t = obCX[a]; obCX[a] = obCX[b]; obCX[b] = t;
        boolean m = obMon[a]; obMon[a] = obMon[b]; obMon[b] = m;
        String n = obName[a]; obName[a] = obName[b]; obName[b] = n;
    }

    /** True while a giant monster is alive on the field. */
    public boolean hasMonster() {
        for (int i = 0; i < obCount; i++) if (obMon[i]) return true;
        return false;
    }

    /** One-shot flag: true on the frame a monster was just released. */
    public boolean consumeMonsterAppeared() {
        boolean f = monsterJustAppeared;
        monsterJustAppeared = false;
        return f;
    }

    public boolean isMonster(int i) { return i >= 0 && i < obCount && obMon[i]; }
    /** Index of the live monster, or -1 if none is on the field. */
    public int getMonsterIndex() {
        for (int i = 0; i < obCount; i++) if (obMon[i]) return i;
        return -1;
    }

    /** Current base fall speed, ramping up with elapsed time. */
    public float fallSpeed() { return Math.min(980f, 300f + elapsed * 22f); }
    /** Current spawn interval in seconds, shrinking with elapsed time. */
    public float spawnInterval() { return Math.max(0.26f, 0.80f - elapsed * 0.010f); }

    private void moveObstacles(float dt) {
        for (int i = obCount - 1; i >= 0; i--) {
            obY[i] += obV[i] * dt;
            if (obMon[i]) {
                // Boss glides sideways and bounces off the arena walls instead of spinning.
                obX[i] += obCX[i] * dt;
                float m = obR[i] + 8f;
                if (obX[i] < m) { obX[i] = m; obCX[i] = Math.abs(obCX[i]); }
                if (obX[i] > arenaW - m) { obX[i] = arenaW - m; obCX[i] = -Math.abs(obCX[i]); }
            } else {
                obSpin[i] += dt * 1.6f;
            }
            if (obY[i] - obR[i] > ARENA_H) {
                scoreFloat += POINTS_PER_PASS;
                score = (int) scoreFloat;
                removeAt(i);
            }
        }
    }

    private void removeAt(int i) {
        int last = obCount - 1;
        if (i != last) swapObstacles(i, last);
        obCount = last;
    }

    private void checkCollisions() {
        for (int i = 0; i < obCount; i++) {
            if (hitsPlayer(obX[i], obY[i], obR[i])) {
                state = STATE_GAME_OVER;
                killerName = obName[i] == null ? "" : obName[i];
                killerMonster = obMon[i];
                if (score > bestScore) { bestScore = score; newBest = true; }
                return;
            }
        }
    }

    /** Forgiving circle-vs-rect test: only 78% of the meteor radius counts. */
    public boolean hitsPlayer(float cx, float cy, float r) {
        float hr = r * OBSTACLE_HIT_SCALE;
        float nx = clamp(cx, playerX - PLAYER_HIT_RX, playerX + PLAYER_HIT_RX);
        float ny = clamp(cy, PLAYER_Y - PLAYER_HIT_RY, PLAYER_Y + PLAYER_HIT_RY);
        float dx = cx - nx, dy = cy - ny;
        return dx * dx + dy * dy <= hr * hr;
    }

    private static float clamp(float v, float lo, float hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }

    /* -------------------------------- getters ------------------------------ */

    public int getState() { return state; }
    public boolean isPlaying() { return state == STATE_PLAYING; }
    public boolean isGameOver() { return state == STATE_GAME_OVER; }
    public float getArenaWidth() { return arenaW; }
    public float getArenaHeight() { return ARENA_H; }
    public float getPlayerX() { return playerX; }
    public float getPlayerY() { return PLAYER_Y; }
    public float getTargetX() { return targetX; }
    public int getScore() { return score; }
    public int getBestScore() { return bestScore; }
    public boolean isNewBest() { return newBest; }
    public float getElapsed() { return elapsed; }
    public float getDifficulty() { return difficulty; }
    public int getObstacleCount() { return obCount; }
    public float getObstacleX(int i) { return obX[i]; }
    public float getObstacleY(int i) { return obY[i]; }
    public float getObstacleR(int i) { return obR[i]; }
    public float getObstacleSpeedY(int i) { return obV[i]; }
    public float getObstacleSpin(int i) { return obSpin[i]; }

    /* ------------------------------ JVM self test ---------------------------
     * Quick sanity run:   javac GameEngine.java && java GameEngine
     * Extended suite:     EngineSelfTest.java (JVM only, not shipped in the APK) */

    private static int checks = 0, fails = 0;

    private static void check(String name, boolean ok) {
        checks++;
        if (ok) System.out.println("  ok   " + name);
        else { fails++; System.out.println("  FAIL " + name); }
    }

    private static void step(GameEngine e, int frames) {
        for (int i = 0; i < frames; i++) e.update(1f / 60f);
    }

    public static void main(String[] args) {
        System.out.println("== GameEngine core self test ==");

        GameEngine e = new GameEngine();
        check("fresh round: PLAYING, score 0, centred, no meteors",
                e.isPlaying() && e.getScore() == 0 && e.getObstacleCount() == 0
                        && Math.abs(e.getPlayerX() - DEFAULT_ARENA_W / 2f) < 0.01f);

        e.setSpawningEnabled(false);
        e.setTargetX(850f);
        boolean rising = true;
        for (int i = 0; i < 45; i++) {
            float p = e.getPlayerX();
            e.update(1f / 60f);
            if (e.getPlayerX() < p - 0.001f) rising = false;
        }
        check("smooth glide reaches drag target", rising && Math.abs(e.getPlayerX() - 850f) < 8f);
        e.setTargetX(-9999f);
        check("steering clamped inside arena", e.getTargetX() >= EDGE_MARGIN);

        GameEngine f = new GameEngine();
        f.setSpawningEnabled(false);
        step(f, 60);
        f.debugSpawn(f.getPlayerX() + 60f, f.getPlayerY(), 30f, 0f);
        f.update(1f / 60f);
        check("forgiving hitbox: near miss survives", f.isPlaying());

        GameEngine h = new GameEngine();
        h.setSpawningEnabled(false);
        step(h, 120);
        int alive = h.getScore();
        check("survival accrues score + meteors fall", alive > 80);
        h.debugSpawn(h.getPlayerX(), h.getPlayerY(), 30f, 0f);
        h.update(1f / 60f);
        check("direct hit -> GAME_OVER, best score stored",
                h.isGameOver() && h.getBestScore() == h.getScore() && h.getScore() >= alive);
        int dead = h.getScore();
        step(h, 60);
        check("simulation frozen after GAME_OVER", h.getScore() == dead && h.getBestScore() == dead);
        h.reset();
        check("restart clears round, keeps best",
                h.isPlaying() && h.getScore() == 0 && h.getObstacleCount() == 0 && h.getBestScore() == dead);

        System.out.println("== " + (checks - fails) + "/" + checks + " core checks passed ==");
        System.out.println(fails == 0 ? "RESULT: PASS" : "RESULT: FAIL");
        if (fails > 0) System.exit(1);
    }
}
