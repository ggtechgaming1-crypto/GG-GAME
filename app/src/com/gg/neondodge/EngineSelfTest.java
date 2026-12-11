package com.gg.neondodge;

/**
 * Extended JVM-only verification for GameEngine (difficulty ramp, spawning,
 * arena fitting, movement limits). Lives in src for javac convenience but is
 * DELETED before the APK build so it never ships in classes.dex.
 *
 * Run:  javac -d out src/com/gg/neondodge/*.java && java -cp out com.gg.neondodge.EngineSelfTest
 */
public class EngineSelfTest {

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
        System.out.println("== GG Dodge extended engine suite ==");

        // --- movement limits -------------------------------------------------
        GameEngine m = new GameEngine();
        m.setSpawningEnabled(false);
        m.setTargetX(900f);
        step(m, 60);
        float pos = m.getPlayerX();
        m.setTargetX(0f);
        m.update(1f / 60f);
        check("velocity clamped to PLAYER_SPEED per frame",
                pos - m.getPlayerX() <= GameEngine.PLAYER_SPEED / 60f + 0.01f);
        check("ship cannot leave left wall",
                m.getPlayerX() >= 0f);
        step(m, 30);
        check("ship never crosses wall while steering hard left",
                m.getPlayerX() >= 0f && m.getPlayerX() <= m.getArenaWidth());

        // --- difficulty ramp -------------------------------------------------
        GameEngine d = new GameEngine();
        d.setSpawningEnabled(false);
        float spd0 = d.fallSpeed(), gap0 = d.spawnInterval();
        step(d, 60 * 30);
        check("fall speed ramps up", d.fallSpeed() > spd0);
        check("spawn interval tightens", d.spawnInterval() < gap0);
        check("difficulty multiplier grows", d.getDifficulty() > 1.5f);
        check("speed + interval stay capped", d.fallSpeed() <= 980f && d.spawnInterval() >= 0.26f);
        step(d, 60 * 120);
        check("long session stays stable", d.fallSpeed() <= 980f && d.isPlaying());

        // --- spawning + pooling ---------------------------------------------
        GameEngine s = new GameEngine();
        s.setSeed(42L);
        step(s, 60 * 5);
        check("meteors spawn automatically", s.getObstacleCount() > 0);
        int peak = 0;
        for (int i = 0; i < 60 * 15; i++) {
            s.update(1f / 60f);
            peak = Math.max(peak, s.getObstacleCount());
            if (s.isGameOver()) break;
        }
        check("obstacle pool never exceeds 32", peak <= 32 && peak >= 1);

        // --- arena fitting ---------------------------------------------------
        GameEngine a = new GameEngine();
        a.setArenaWidth(738f);       // tall 20:9 style surface
        a.setSeed(7L);
        check("narrow arena applied", Math.abs(a.getArenaWidth() - 738f) < 0.01f);
        check("ship inside narrow arena", a.getPlayerX() > 0f && a.getPlayerX() < 738f);
        a.setTargetX(50000f);
        check("drag clamped to narrow arena", a.getTargetX() <= 738f);
        a.setTargetX(-50000f);
        check("drag clamped at left edge", a.getTargetX() >= 0f);
        step(a, 60 * 20);
        boolean inside = true;
        for (int i = 0; i < a.getObstacleCount(); i++) {
            float x = a.getObstacleX(i), r = a.getObstacleR(i);
            if (x - r < -2f || x + r > a.getArenaWidth() + 2f) inside = false;
        }
        check("meteors fitted to narrow arena", inside);
        a.setArenaWidth(2400f);
        check("wide arena clamped to 2400", a.getArenaWidth() <= 2400f);
        a.reset();
        check("reset re-centres ship in resized arena",
                Math.abs(a.getPlayerX() - a.getArenaWidth() / 2f) < 0.01f);

        // --- best score / restart lifecycle ---------------------------------
        GameEngine b = new GameEngine();
        b.setSpawningEnabled(false);
        b.setBestScore(500);
        step(b, 60 * 3);
        b.debugSpawn(b.getPlayerX(), b.getPlayerY(), 40f, 0f);
        b.update(1f / 60f);
        check("does not downgrade a higher stored best", b.getBestScore() == 500);
        check("newBest not flagged when below stored best", !b.isNewBest());
        b.reset();
        check("restart resets flags but keeps best",
                b.isPlaying() && !b.isNewBest() && b.getBestScore() == 500);

        System.out.println("== " + (checks - fails) + "/" + checks + " extended checks passed ==");
        System.out.println(fails == 0 ? "RESULT: PASS" : "RESULT: FAIL");
        if (fails > 0) System.exit(1);
    }
}
