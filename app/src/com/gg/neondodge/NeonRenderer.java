package com.gg.neondodge;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;

import java.util.Random;

/**
 * Stateless-ish drawing layer for GG Dodge: dark space background, starfield,
 * glowing ship, spinning meteors, HUD bar with a safe top margin, and the
 * game-over / restart overlay. Layout (scale + offsets) is supplied by GameView
 * so this class never touches View geometry itself.
 */
final class NeonRenderer {

    static final int STAR_COUNT = 90;
    private static final float HUD_RESERVE = 108f;

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF rect = new RectF();
    private final RectF tmp = new RectF();
    private final Random rng = new Random(7L);

    private float[] sx = new float[STAR_COUNT];
    private float[] sy = new float[STAR_COUNT];
    private float[] sr = new float[STAR_COUNT];
    private float[] sa = new float[STAR_COUNT];
    private boolean starsBuilt = false;
    /** Name shown under the giant while it laughs at you ("" = hidden). */
    String hahaName = "";
    /** Countdown, in seconds, for the "boss is laughing" overlay. */
    float hahaTimer = 0f;
    /** Free-running clock used only for pulsing warning/flash effects. */
    private float anim = 0f;

    NeonRenderer() {
        stroke.setStyle(Paint.Style.STROKE);
        text.setSubpixelText(true);
        text.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        text.setFakeBoldText(true);
    }

    /** Pixel height reserved above the arena for the HUD, never clips the score. */
    static float hudHeight(float viewH) { return Math.min(HUD_RESERVE, viewH * 0.16f); }

    /** Set by GameView every frame so the speaker icon matches the audio state. */
    boolean mutedHint = false;

    /** Screen-space hit box of the HUD mute toggle (matches drawMuteButton). */
    static RectF muteButtonRect(float viewW, float viewH, RectF out) {
        float pad = Math.max(14f, viewW * 0.045f);
        float top = Math.max(pad * 0.6f, viewH * 0.012f);
        float barH = Math.max(72f, hudHeight(viewH) - top * 0.5f);
        float size = barH * 0.72f;
        float cx = viewW - pad * 0.5f - size * 0.5f - size * 0.25f;
        float cy = top + barH * 0.5f;
        out.set(cx - size * 0.5f, cy - size * 0.5f, cx + size * 0.5f, cy + size * 0.5f);
        return out;
    }

    private void drawMuteButton(Canvas c, float viewW, float viewH) {
        RectF box = muteButtonRect(viewW, viewH, tmp);
        float cx = box.centerX(), cy = box.centerY();
        float r = box.width() * 0.32f;
        fill.setColor(mutedHint ? 0x33FF5577 : 0x3335F0FF);
        c.drawCircle(cx, cy, r * 1.5f, fill);
        stroke.setColor(mutedHint ? 0xFFFF5577 : 0xFF7FD8FF);
        stroke.setStrokeWidth(2.5f);
        c.drawCircle(cx, cy, r * 1.5f, stroke);

        float bw = r * 0.62f, bh = r * 0.9f;
        fill.setColor(mutedHint ? 0xFFFF5577 : 0xFFEAFBFF);
        c.drawRect(cx - r * 0.95f, cy - bh * 0.5f, cx - r * 0.95f + bw, cy + bh * 0.5f, fill);
        path.reset();
        path.moveTo(cx - r * 0.95f + bw, cy - bh * 0.5f);
        path.lineTo(cx - r * 0.05f, cy - r * 0.95f);
        path.lineTo(cx - r * 0.05f, cy + r * 0.95f);
        path.lineTo(cx - r * 0.95f + bw, cy + bh * 0.5f);
        path.close();
        c.drawPath(path, fill);

        stroke.setStrokeWidth(2.5f);
        // Always use the same fixed arc geometry style to avoid build-time PathMeasure issues.
        if (mutedHint) {
            c.drawLine(cx + r * 0.35f, cy - r * 0.6f, cx + r * 1.25f, cy + r * 0.6f, stroke);
            c.drawLine(cx + r * 0.35f, cy + r * 0.6f, cx + r * 1.25f, cy - r * 0.6f, stroke);
        } else {
            c.drawArc(cx + r * 0.05f, cy - r * 0.8f, cx + r * 1.15f, cy + r * 0.8f, -55f, 110f, false, stroke);
            c.drawArc(cx - r * 0.3f, cy - r * 1.25f, cx + r * 1.75f, cy + r * 1.25f, -48f, 96f, false, stroke);
        }
    }

    /** Restart button bounds in screen pixels — shared by the renderer and input. */
    static void restartButtonRect(float viewW, float viewH, RectF out) {
        float cw = Math.min(viewW * 0.86f, 720f);
        float ch = Math.min(viewH * 0.5f, 560f);
        float cx = (viewW - cw) * 0.5f;
        float cy = (viewH - ch) * 0.5f;
        float bw = cw * 0.62f;
        float bh = Math.max(62f, ch * 0.17f);
        float bx = cx + (cw - bw) * 0.5f;
        float by = cy + ch - bh - ch * 0.09f;
        out.set(bx, by, bx + bw, by + bh);
    }

    void buildStars(int viewW, int viewH) {
        for (int i = 0; i < STAR_COUNT; i++) {
            sx[i] = rng.nextFloat() * viewW;
            sy[i] = rng.nextFloat() * viewH;
            sr[i] = 1f + rng.nextFloat() * 2.4f;
            sa[i] = 60f + rng.nextFloat() * 160f;
        }
        starsBuilt = true;
    }

    void draw(Canvas c, GameEngine e, float viewW, float viewH,
              float scale, float offX, float offY) {
        if (!starsBuilt) buildStars((int) viewW, (int) viewH);
        anim += 0.016f;

        fill.setShader(new LinearGradient(0, 0, 0, viewH,
                new int[]{0xFF060814, 0xFF0B1026, 0xFF04050E}, null, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, viewW, viewH, fill);
        fill.setShader(null);

        drawStars(c, viewW, viewH);

        float laneX = offX + e.getTargetX() * scale;
        fill.setColor(0x2227E0FF);
        c.drawRect(laneX - 1.5f, offY, laneX + 1.5f, viewH, fill);

        drawObstacles(c, e, scale, offX, offY);
        int mi = e.getMonsterIndex();
        if (mi >= 0) {
            drawMonster(c, e, mi, scale, offX, offY);
            if (e.getObstacleY(mi) < 60f) drawMonsterWarning(c, viewW);
        }
        drawShip(c, e, scale, offX, offY);
        if (hahaTimer > 0f) drawHaha(c, viewW, viewH);
        drawHud(c, e, viewW, viewH);
        if (e.isGameOver()) drawGameOver(c, e, viewW, viewH);
        fill.setColor(Color.WHITE);
    }

    private void drawMonster(Canvas c, GameEngine e, int i,
                             float scale, float offX, float offY) {
        float x = offX + e.getObstacleX(i) * scale;
        float y = offY + e.getObstacleY(i) * scale;
        float r = e.getObstacleR(i) * scale;
        float spin = e.getObstacleSpin(i);

        // pulsing toxic aura
        float pulse = 0.72f + 0.28f * (float) Math.sin(spin * 2.2f);
        fill.setColor(Color.argb((int) (70 * pulse), 120, 255, 90));
        c.drawCircle(x, y, r * 1.42f, fill);
        fill.setColor(Color.argb((int) (40 * pulse), 190, 255, 120));
        c.drawCircle(x, y, r * 1.18f, fill);

        // lumpy body
        fill.setColor(0xFF1B3A12);
        c.drawCircle(x, y, r, fill);
        fill.setColor(0xFF2F6B1E);
        c.drawCircle(x - r * 0.20f, y - r * 0.22f, r * 0.80f, fill);
        fill.setColor(0xFF3F8A24);
        c.drawCircle(x + r * 0.30f, y + r * 0.26f, r * 0.42f, fill);

        // spikes around the shell
        fill.setColor(0xFF0E2408);
        for (int k = 0; k < 9; k++) {
            float a = (float) (k * 0.6981317f) + spin * 0.35f;
            float sx = x + (float) Math.cos(a) * r * 0.94f;
            float sy = y + (float) Math.sin(a) * r * 0.94f;
            c.drawCircle(sx, sy, r * 0.17f, fill);
        }

        // one big angry eye
        float ex = x + (float) Math.cos(spin * 0.9f) * r * 0.16f;
        float ey = y - r * 0.06f + (float) Math.sin(spin * 1.1f) * r * 0.10f;
        fill.setColor(0xFFF6FFE8);
        c.drawCircle(ex, ey, r * 0.46f, fill);
        fill.setColor(0xFFFF2A2A);
        c.drawCircle(ex + r * 0.10f, ey + r * 0.04f, r * 0.25f, fill);
        fill.setColor(0xFF14020A);
        c.drawCircle(ex + r * 0.12f, ey + r * 0.05f, r * 0.12f, fill);
        stroke.setColor(0xFF0A1A04);
        stroke.setStrokeWidth(Math.max(2f, r * 0.06f));
        c.drawCircle(ex, ey, r * 0.46f, stroke);

        // roaring mouth with teeth
        float mw = r * 0.72f, mh = r * 0.30f;
        float open = 0.55f + 0.45f * (float) Math.abs(Math.sin(spin * 3f));
        fill.setColor(0xFF2A0505);
        c.drawOval(new RectF(x - mw * 0.5f, y + r * 0.30f,
                x + mw * 0.5f, y + r * 0.30f + mh * open + 6f), fill);
        fill.setColor(0xFFF2FFF2);
        for (int t = 0; t < 5; t++) {
            float tx = x - mw * 0.40f + t * (mw * 0.80f / 4f);
            Path tooth = new Path();
            tooth.moveTo(tx - 6f, y + r * 0.30f);
            tooth.lineTo(tx + 6f, y + r * 0.30f);
            tooth.lineTo(tx, y + r * 0.30f + 12f);
            tooth.close();
            c.drawPath(tooth, fill);
        }

        // rim
        stroke.setColor(0xFF9BFF5E);
        stroke.setStrokeWidth(Math.max(3f, r * 0.07f));
        c.drawCircle(x, y, r, stroke);

        // funny friend name tag above the boss
        String who = e.isMonster(i) && i < 64 ? e.getMonsterName(i) : "";
        if (who != null && who.length() > 0) {
            text.setTextAlign(Paint.Align.CENTER);
            text.setColor(0xFFC9FF8A);
            text.setTextSize(Math.max(24f, r * 0.34f));
            c.drawText(who, x, y - r - r * 0.24f, text);
            text.setTextAlign(Paint.Align.LEFT);
        }
        fill.setColor(Color.WHITE);
    }

    /** Big pulsing red banner while the boss is still above the screen edge. */
    private void drawMonsterWarning(Canvas c, float viewW) {
        float a = 0.45f + 0.45f * (float) Math.abs(Math.sin(anim * 6f));
        fill.setColor(Color.argb((int) (210 * a), 255, 40, 40));
        c.drawRect(0, 0, viewW, Math.max(8f, viewW * 0.035f), fill);
        text.setColor(Color.argb((int) (255 * a), 255, 235, 235));
        text.setTextSize(Math.max(28f, viewW * 0.075f));
        text.setTextAlign(Paint.Align.CENTER);
        c.drawText("MONSTER INCOMING!", viewW * 0.5f, Math.max(70f, viewW * 0.15f), text);
        text.setTextAlign(Paint.Align.LEFT);
        fill.setColor(Color.WHITE);
    }

    /** Giant "HAHAHA!" caption shown when a boss monster kills the player. */
    private void drawHaha(Canvas c, float viewW, float viewH) {
        float k = Math.max(0f, Math.min(1f, hahaTimer / 3.2f));
        float pop = 1f + 0.22f * (float) Math.sin(anim * 14f) * k;
        float base = Math.max(46f, Math.min(viewW * 0.20f, 132f)) * pop;

        text.setTextAlign(Paint.Align.CENTER);
        text.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        text.setTextSize(base);
        text.setColor(Color.argb((int) (235 * k), 255, 60, 150));
        c.drawText("HAHAHA!", viewW * 0.5f, viewH * 0.34f, text);

        text.setTextSize(base * 0.34f);
        text.setColor(Color.argb((int) (235 * k), 40, 240, 255));
        String who = (hahaName == null || hahaName.length() == 0)
                ? "MONSTER" : hahaName;
        c.drawText(who + " ne tuje hara diya!", viewW * 0.5f, viewH * 0.34f + base * 0.55f, text);

        text.setTypeface(Typeface.DEFAULT);
        text.setTextAlign(Paint.Align.LEFT);
    }

    private void drawStars(Canvas c, float viewW, float viewH) {
        for (int i = 0; i < STAR_COUNT; i++) {
            sy[i] += 0.25f + sr[i] * 0.35f;
            if (sy[i] > viewH) { sy[i] = -4f; sx[i] = rng.nextFloat() * viewW; }
            int a = (int) Math.min(255f, sa[i]);
            fill.setColor(Color.argb(a, 150, 205, 255));
            c.drawCircle(sx[i], sy[i], sr[i], fill);
        }
        fill.setColor(Color.WHITE);
    }

    private void drawObstacles(Canvas c, GameEngine e, float scale, float offX, float offY) {
        int n = e.getObstacleCount();
        for (int i = 0; i < n; i++) {
            if (e.isMonster(i)) continue; // the boss has its own draw pass
            float x = offX + e.getObstacleX(i) * scale;
            float y = offY + e.getObstacleY(i) * scale;
            float r = e.getObstacleR(i) * scale;
            glow.setShader(new RadialGradient(x, y, r * 2.4f,
                    new int[]{0x88FF3D81, 0x33FF3D81, 0x00FF3D81}, null, Shader.TileMode.CLAMP));
            c.drawCircle(x, y, r * 2.4f, glow);
            glow.setShader(null);

            fill.setColor(0xFF2A1030);
            c.drawCircle(x, y, r, fill);
            stroke.setColor(0xFFFF3D81);
            stroke.setStrokeWidth(Math.max(1.5f, r * 0.14f));
            c.drawCircle(x, y, r, stroke);

            float spin = e.getObstacleSpin(i);
            path.reset();
            for (int k = 0; k < 7; k++) {
                double ang = spin + k * 0.8976;
                float rr = r * (k % 2 == 0 ? 0.64f : 0.42f);
                float px = x + (float) Math.cos(ang) * rr;
                float py = y + (float) Math.sin(ang) * rr;
                if (k == 0) path.moveTo(px, py); else path.lineTo(px, py);
            }
            path.close();
            stroke.setColor(0x99FF7EB6);
            stroke.setStrokeWidth(Math.max(1f, r * 0.07f));
            c.drawPath(path, stroke);
        }
    }

    private void drawShip(Canvas c, GameEngine e, float scale, float offX, float offY) {
        float x = offX + e.getPlayerX() * scale;
        float y = offY + e.getPlayerY() * scale;
        float w = GameEngine.PLAYER_W * scale * 0.5f;
        float h = GameEngine.PLAYER_H * scale * 0.5f;

        glow.setShader(new RadialGradient(x, y, h * 2.6f,
                new int[]{0x9935F0FF, 0x3335F0FF, 0x0035F0FF}, null, Shader.TileMode.CLAMP));
        c.drawCircle(x, y, h * 2.6f, glow);
        glow.setShader(null);

        path.reset();
        path.moveTo(x, y - h);
        path.lineTo(x + w, y + h * 0.85f);
        path.lineTo(x, y + h * 0.42f);
        path.lineTo(x - w, y + h * 0.85f);
        path.close();
        fill.setColor(0xFF0E2A3A);
        c.drawPath(path, fill);
        stroke.setColor(0xFF35F0FF);
        stroke.setStrokeWidth(Math.max(2f, w * 0.14f));
        c.drawPath(path, stroke);

        fill.setShader(new LinearGradient(0, y + h * 0.4f, 0, y + h * 2.1f,
                new int[]{0xCCFF9E3D, 0x33FF3D81, 0x00FF3D81}, null, Shader.TileMode.CLAMP));
        c.drawCircle(x, y + h * 1.15f, Math.max(2f, w * 0.5f), fill);
        fill.setShader(null);

        fill.setColor(0xFFB9FBFF);
        c.drawCircle(x, y - h * 0.08f, Math.max(2f, w * 0.26f), fill);
    }

    private void drawHud(Canvas c, GameEngine e, float viewW, float viewH) {
        float pad = Math.max(14f, viewW * 0.045f);
        float top = Math.max(pad * 0.6f, viewH * 0.012f);
        float barH = Math.max(72f, hudHeight(viewH) - top * 0.5f);
        rect.set(pad * 0.5f, top, viewW - pad * 0.5f, top + barH);
        fill.setColor(0xCC0B1026);
        c.drawRoundRect(rect, 26f, 26f, fill);
        stroke.setColor(0x8835F0FF);
        stroke.setStrokeWidth(2f);
        c.drawRoundRect(rect, 26f, 26f, stroke);
        drawMuteButton(c, viewW, viewH);

        float size = Math.max(30f, Math.min(viewW * 0.062f, barH * 0.42f));
        float baseline = top + barH * 0.68f;

        text.setTextAlign(Paint.Align.LEFT);
        text.setTextSize(size * 0.62f);
        text.setColor(0xFF7FD8FF);
        c.drawText("SCORE", pad, top + barH * 0.36f, text);
        text.setTextSize(size);
        text.setColor(0xFFEAFBFF);
        c.drawText(String.valueOf(e.getScore()), pad, baseline, text);

        text.setTextAlign(Paint.Align.RIGHT);
        text.setTextSize(size * 0.62f);
        text.setColor(0xFFFF9EC4);
        c.drawText("BEST", viewW - pad, top + barH * 0.36f, text);
        text.setTextSize(size * 0.86f);
        text.setColor(0xFFFFD9E8);
        c.drawText(String.valueOf(e.getBestScore()), viewW - pad, baseline, text);
        text.setTextAlign(Paint.Align.LEFT);
    }

    private void drawGameOver(Canvas c, GameEngine e, float viewW, float viewH) {
        fill.setColor(0xC4040610);
        c.drawRect(0, 0, viewW, viewH, fill);

        float cw = Math.min(viewW * 0.86f, 720f);
        float ch = Math.min(viewH * 0.5f, 560f);
        float cx = (viewW - cw) * 0.5f;
        float cy = (viewH - ch) * 0.5f;
        rect.set(cx, cy, cx + cw, cy + ch);
        fill.setColor(0xE60B1026);
        c.drawRoundRect(rect, 34f, 34f, fill);
        stroke.setColor(0xFFFF3D81);
        stroke.setStrokeWidth(3f);
        c.drawRoundRect(rect, 34f, 34f, stroke);

        text.setTextAlign(Paint.Align.CENTER);
        text.setColor(0xFFFF6FA5);
        text.setTextSize(Math.max(40f, Math.min(cw * 0.16f, 92f)));
        c.drawText("GAME OVER", cx + cw * 0.5f, cy + ch * 0.3f, text);

        text.setColor(0xFFEAFBFF);
        text.setTextSize(Math.max(28f, Math.min(cw * 0.09f, 56f)));
        c.drawText("Score  " + e.getScore(), cx + cw * 0.5f, cy + ch * 0.52f, text);

        text.setColor(0xFFFFD9E8);
        text.setTextSize(Math.max(24f, Math.min(cw * 0.072f, 46f)));
        String best = "Best  " + e.getBestScore() + (e.isNewBest() ? "   NEW!" : "");
        c.drawText(best, cx + cw * 0.5f, cy + ch * 0.68f, text);

        restartButtonRect(viewW, viewH, rect);
        float bh = rect.height();
        fill.setShader(new LinearGradient(rect.left, rect.top, rect.right, rect.bottom,
                new int[]{0xFF35F0FF, 0xFFFF3D81}, null, Shader.TileMode.CLAMP));
        c.drawRoundRect(rect, bh * 0.5f, bh * 0.5f, fill);
        fill.setShader(null);
        stroke.setColor(0xCCFFFFFF);
        stroke.setStrokeWidth(2.5f);
        c.drawRoundRect(rect, bh * 0.5f, bh * 0.5f, stroke);
        text.setColor(0xFF06121A);
        text.setTextSize(bh * 0.46f);
        c.drawText("RESTART", rect.centerX(), rect.top + bh * 0.68f, text);

        text.setTextAlign(Paint.Align.LEFT);
    }
}
