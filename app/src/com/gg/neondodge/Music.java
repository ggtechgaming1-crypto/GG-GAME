package com.gg.neondodge;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;

import java.util.Random;

/**
 * Procedural chiptune soundtrack for GG Dodge.
 *
 * No audio files ship in the APK. An 8 second, 4 bar synthwave loop (square
 * lead + triangle bass + noise drums) is synthesised once into a 16 bit mono
 * PCM buffer and streamed through a single AudioTrack on a worker thread. Two
 * one-shot effects (monster roar, crash) are rendered the same way. The mute
 * state is persisted in SharedPreferences.
 */
public final class Music implements Runnable {

    private static final int SR = 22050;
    private static final float BPM = 128f;
    private static final int LOOP_SECONDS = 8;
    private static final String KEY_MUSIC = "music_on";

    private final SharedPreferences prefs;
    private final Object lock = new Object();

    private short[] loop;
    private short[] roar;
    private short[] crash;
    private short[] laugh;
    private boolean buffersReady = false;

    private AudioTrack track;
    private Thread worker;
    private volatile boolean running = false;
    private boolean enabled = true;
    private volatile float intensity = 0f;

    public Music(Context context) {
        prefs = context.getApplicationContext()
                .getSharedPreferences(MainActivity.PREFS, Context.MODE_PRIVATE);
        enabled = prefs.getBoolean(KEY_MUSIC, true);
    }

    public boolean isEnabled() {
        synchronized (lock) { return enabled; }
    }

    /** Mute / unmute, persist the choice, and start or stop the loop. */
    public void toggle() {
        boolean nowOn;
        synchronized (lock) {
            enabled = !enabled;
            nowOn = enabled;
            prefs.edit().putBoolean(KEY_MUSIC, enabled).apply();
        }
        if (nowOn) start(); else stop();
    }

    /** Start the loop if sound is enabled. Idempotent. */
    public void start() {
        synchronized (lock) {
            if (!enabled || running) return;
            ensureBuffers();
            running = true;
            worker = new Thread(this, "neon-music");
            worker.start();
        }
    }

    public void pause() { stop(); }

    public void resume() { start(); }

    public void stop() {
        Thread w;
        AudioTrack t;
        synchronized (lock) {
            if (!running) return;
            running = false;
            w = worker;
            worker = null;
            t = track;
        }
        if (t != null) {
            try { t.pause(); } catch (Exception ignored) { }
        }
        if (w != null) {
            try { w.join(400); } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    /** Fired when the giant monster slams onto the screen. */
    public void sfxRoar() {
        short[] data;
        synchronized (lock) { if (!enabled) return; data = roar; }
        playOnce(data, 0.95f);
    }

    /** Music speed/pitch rises with the game's difficulty (0..1). */
    public void setIntensity(float d) {
        synchronized (lock) {
            intensity = Math.max(0f, Math.min(1f, d));
        }
    }

    /** Fired on game over. */
    public void sfxCrash() {
        short[] data;
        synchronized (lock) { if (!enabled) return; data = crash; }
        playOnce(data, 0.95f);
    }

    /* ----------------------------- playback ------------------------------- */

    @Override public void run() {
        short[] data;
        synchronized (lock) {
            if (!running || loop == null) return;
            data = loop;
        }

        int min = AudioTrack.getMinBufferSize(SR, AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT);
        if (min <= 0) min = SR;

        AudioTrack t = new AudioTrack(AudioManager.STREAM_MUSIC, SR,
                AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT,
                Math.max(min, SR), AudioTrack.MODE_STREAM);

        synchronized (lock) {
            if (!running) { t.release(); return; }
            track = t;
        }

        try {
            t.play();
            final int chunk = SR / 2;   // 250 ms slices so stop() is snappy
            int off = 0;
            while (running) {
                int len = Math.min(chunk, data.length - off);
                int written = t.write(data, off, len);
                if (written <= 0) break;
                off += written;
                if (off >= data.length) off = 0;
            }
        } catch (Exception ignored) {
        } finally {
            try { t.stop(); } catch (Exception ignored) { }
            try { t.release(); } catch (Exception ignored) { }
            synchronized (lock) { if (track == t) track = null; }
        }
    }

    private void playOnce(final short[] data, final float vol) {
        if (data == null) return;
        new Thread(new Runnable() {
            @Override public void run() {
                int bytes = data.length * 2;
                AudioTrack t = new AudioTrack(AudioManager.STREAM_MUSIC, SR,
                        AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT,
                        Math.max(bytes, SR / 2), AudioTrack.MODE_STATIC);
                try {
                    t.write(data, 0, data.length);
                    t.setVolume(vol);
                    t.play();
                    long ms = (data.length * 1000L) / SR + 120L;
                    try { Thread.sleep(ms); } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                } catch (Exception ignored) {
                } finally {
                    try { t.stop(); } catch (Exception ignored) { }
                    try { t.release(); } catch (Exception ignored) { }
                }
            }
        }, "neon-sfx").start();
    }

    private void ensureBuffers() {
        if (buffersReady) return;
        loop = buildLoop();
        roar = buildRoar();
        crash = buildCrash();
        laugh = buildLaugh();
        buffersReady = true;
    }

    /* ---------------------------- synthesis ------------------------------- */

    private static float note(int midi) {
        return (float) (440.0 * Math.pow(2.0, (midi - 69) / 12.0));
    }

    /** wave: 0 square, 1 triangle, 2 saw, 3 sine. */
    private static float osc(int wave, double phase) {
        double p = phase - Math.floor(phase);
        switch (wave) {
            case 0: return p < 0.5 ? 1f : -1f;
            case 1: return (float) (4.0 * Math.abs(p - 0.5) - 1.0);
            case 2: return (float) (2.0 * p - 1.0);
            default: return (float) Math.sin(p * 2.0 * Math.PI);
        }
    }

    private static void tone(float[] mix, int at, float seconds,
                             float freq, float amp, int wave, float decay) {
        int n = (int) (seconds * SR);
        double phase = 0.0;
        double inc = freq / SR;
        for (int i = 0; i < n; i++) {
            int idx = at + i;
            if (idx < 0) continue;
            if (idx >= mix.length) break;
            float env = (float) Math.exp(-decay * (i / (float) SR));
            mix[idx] += osc(wave, phase) * amp * env;
            phase += inc;
        }
    }

    private static void kick(float[] mix, int at) {
        int n = (int) (0.18f * SR);
        double phase = 0.0;
        for (int i = 0; i < n; i++) {
            int idx = at + i;
            if (idx < 0) continue;
            if (idx >= mix.length) break;
            float t = i / (float) SR;
            float f = 150f * (float) Math.exp(-22f * t) + 42f;
            phase += f / SR;
            float env = (float) Math.exp(-16f * t);
            mix[idx] += (float) Math.sin(phase * 2.0 * Math.PI) * 0.55f * env;
        }
    }

    private static void hat(float[] mix, int at, float amp, Random rnd) {
        int n = (int) (0.045f * SR);
        for (int i = 0; i < n; i++) {
            int idx = at + i;
            if (idx < 0) continue;
            if (idx >= mix.length) break;
            float env = (float) Math.exp(-70f * (i / (float) SR));
            mix[idx] += (rnd.nextFloat() * 2f - 1f) * amp * env;
        }
    }

    private static short[] buildLoop() {
        float[] mix = new float[SR * LOOP_SECONDS];
        float beat = 60f / BPM;                 // 0.469 s
        int step = Math.round(beat * SR);
        int half = step / 2;

        int[] bass = {45, 45, 48, 50, 45, 45, 43, 43, 45, 45, 48, 50, 40, 40, 43, 45};
        int[] scale = {69, 72, 74, 76, 79, 81, 84};
        int[] lead = {0, 2, 1, 3, 4, 3, 2, 1, 0, 2, 4, 5, 6, 4, 2, 3,
                      1, 3, 5, 4, 2, 0, 1, 3, 4, 2, 3, 1, 0, 1, 2, 4};
        Random rnd = new Random(1234L);

        for (int b = 0; b < bass.length; b++) {
            int at = b * step;
            tone(mix, at, beat * 0.92f, note(bass[b]), 0.26f, 1, 1.1f);
            tone(mix, at, beat * 0.50f, note(bass[b] + 12), 0.07f, 0, 6.0f);
        }
        for (int i = 0; i < lead.length; i++) {
            int at = i * half;
            int m = scale[lead[i]];
            tone(mix, at, beat * 0.46f, note(m), 0.15f, 0, 7.5f);
            tone(mix, at + (int) (half * 0.06f), beat * 0.30f, note(m + 12), 0.05f, 0, 10f);
        }
        for (int b = 0; b < bass.length; b++) {
            kick(mix, b * step);
            hat(mix, b * step, 0.10f, rnd);
            hat(mix, b * step + half, 0.055f, rnd);
        }
        return toPcm(mix, 0.92f);
    }

    private static short[] buildRoar() {
        int n = (int) (1.1f * SR);
        float[] mix = new float[n];
        Random rnd = new Random(99L);
        double phase = 0.0;
        for (int i = 0; i < n; i++) {
            float t = i / (float) SR;
            float f = 120f * (float) Math.exp(-1.6f * t) + 34f;
            phase += f / SR;
            float body = osc(2, phase) * 0.5f + osc(0, phase * 0.5) * 0.25f;
            float growl = (rnd.nextFloat() * 2f - 1f) * 0.22f;
            float env = (float) Math.min(1.0, t / 0.06) * (float) Math.exp(-1.4f * t);
            mix[i] = (body + growl) * env;
        }
        return toPcm(mix, 0.95f);
    }

    private static short[] buildCrash() {
        int n = (int) (0.7f * SR);
        float[] mix = new float[n];
        Random rnd = new Random(4242L);
        double phase = 0.0;
        for (int i = 0; i < n; i++) {
            float t = i / (float) SR;
            float f = 320f * (float) Math.exp(-3.5f * t) + 60f;
            phase += f / SR;
            float noise = (rnd.nextFloat() * 2f - 1f) * 0.5f;
            float env = (float) Math.exp(-5.0f * t);
            mix[i] = (osc(0, phase) * 0.35f + noise) * env;
        }
        return toPcm(mix, 0.9f);
    }

    /**
     * Evil monster laugh: five descending "ha ha ha ha ha" bursts, each one a
     * short wobbling saw+square syllable with its own pitch drop, so the boss
     * clearly laughs at the player after killing them.
     */
    private static short[] buildLaugh() {
        int n = (int) (1.9f * SR);
        float[] mix = new float[n];
        // pitch (Hz) and start offset (s) of every single "ha"
        float[] pitch = {235f, 210f, 188f, 165f, 140f};
        float[] at = {0.00f, 0.30f, 0.60f, 0.90f, 1.22f};
        for (int s = 0; s < pitch.length; s++) {
            int start = (int) (at[s] * SR);
            int len = (int) (0.26f * SR);
            double ph = 0.0;
            for (int i = 0; i < len; i++) {
                int idx = start + i;
                if (idx < 0) continue;
                if (idx >= mix.length) break;
                float t = i / (float) SR;
                // "ha" = fast attack, quick decay, slight downward pitch bend
                float f = pitch[s] * (1f - 0.22f * t);
                ph += f / SR;
                float env = (float) Math.min(1.0, t * 60.0) * (float) Math.exp(-7.5f * t);
                float vowel = osc(2, ph) * 0.55f + osc(0, ph * 2.0) * 0.22f
                        + osc(3, ph * 0.5) * 0.20f;
                // wobble makes it sound mocking
                vowel *= 1f + 0.18f * (float) Math.sin(t * 70f);
                mix[idx] += vowel * env * 0.7f;
            }
        }
        // deep monster growl under the laugh
        double gph = 0.0;
        for (int i = 0; i < n; i++) {
            float t = i / (float) SR;
            gph += (58f - 12f * t) / SR;
            float genv = (float) Math.exp(-0.8f * t);
            mix[i] += osc(1, gph) * 0.16f * genv;
        }
        return toPcm(mix, 0.95f);
    }

    /** Fired when a giant monster kills the player: it laughs "HAHAHA HA HA HA". */
    public void sfxLaugh() {
        short[] data;
        synchronized (lock) { if (!enabled) return; data = laugh; }
        playOnce(data, 1.0f);
    }

    /** Soft-clip to 16 bit and fade the loop edges so repeats do not click. */
    private static short[] toPcm(float[] mix, float gain) {
        short[] out = new short[mix.length];
        for (int i = 0; i < mix.length; i++) {
            float v = mix[i] * gain;
            v = v / (1f + Math.abs(v));
            out[i] = (short) (v * 30000f);
        }
        int fade = Math.min(400, out.length / 2);
        for (int i = 0; i < fade; i++) {
            float k = i / (float) fade;
            out[i] = (short) (out[i] * k);
            int j = out.length - 1 - i;
            out[j] = (short) (out[j] * k);
        }
        return out;
    }
}
