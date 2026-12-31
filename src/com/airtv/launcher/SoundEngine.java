package com.airtv.launcher;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.SoundPool;
import android.view.SoundEffectConstants;
import android.view.View;

import java.io.File;
import java.io.FileOutputStream;

/**
 * Zero-asset procedural tactile SFX synthesizer (PS5 / Cinema & soft Apple TV tvOS profiles).
 * Synthesizes 6 tiny 16-bit mono PCM WAV micro-sounds into cacheDir once (~14 KB total, 0 KB in APK!)
 * and plays them via Android SoundPool (<5 ms latency, 0% CPU when idle, obeys TV system volume).
 */
public final class SoundEngine {

    public static final int PROFILE_OFF = 0;
    public static final int PROFILE_PS5 = 1;
    public static final int PROFILE_TVOS = 2;
    public static final int PROFILE_SYSTEM = 3;
    public static final int PROFILE_COUNT = 4;

    private static final int SAMPLE_RATE = 24000;
    private static final SoundEngine INSTANCE = new SoundEngine();

    public static SoundEngine get() { return INSTANCE; }

    private SoundPool pool;
    private int loadedProfile = -1;
    private int sfxMove;
    private int sfxConfirm;
    private int sfxBack;
    private int sfxToggleOn;
    private int sfxToggleOff;
    private int sfxLike;

    private SoundEngine() {}

    public static String profileName(int profile) {
        switch (profile) {
            case PROFILE_OFF: return I18n.t("Выкл", "Off");
            case PROFILE_TVOS: return I18n.t("Мягкий (tvOS)", "Soft (tvOS)");
            case PROFILE_SYSTEM: return I18n.t("Системный", "System");
            case PROFILE_PS5:
            default: return I18n.t("Кино / PS5", "Cinema / PS5");
        }
    }

    public synchronized void ensureLoaded(Context ctx, int profile) {
        if (ctx == null || profile == PROFILE_OFF || profile == PROFILE_SYSTEM) return;
        if (pool != null && loadedProfile == profile) return;

        release();
        try {
            AudioAttributes attrs = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build();
            pool = new SoundPool.Builder()
                    .setMaxStreams(4)
                    .setAudioAttributes(attrs)
                    .build();

            File dir = new File(ctx.getApplicationContext().getCacheDir(), "sfx_v5_" + profile);
            if (!dir.exists()) dir.mkdirs();

            boolean tvos = (profile == PROFILE_TVOS);
            sfxMove = loadOrSynth(dir, "move.wav", tvos
                    ? synthSweep(14, 1180, 760, 0.22f, 0.0f)
                    : synthWarmThock(22, 540, 310, 0.36f));
            sfxConfirm = loadOrSynth(dir, "confirm.wav", tvos
                    ? synthTwoTone(32, 920, 1280, 0.24f)
                    : synthTwoTone(48, 587, 880, 0.38f));
            sfxBack = loadOrSynth(dir, "back.wav", tvos
                    ? synthSweep(26, 780, 440, 0.22f, 0.0f)
                    : synthSweep(40, 520, 270, 0.34f, 0.12f));
            sfxToggleOn = loadOrSynth(dir, "ton.wav",
                    synthSweep(32, 460, 820, tvos ? 0.22f : 0.34f, 0.15f));
            sfxToggleOff = loadOrSynth(dir, "toff.wav",
                    synthSweep(30, 620, 340, tvos ? 0.20f : 0.30f, 0.10f));
            sfxLike = loadOrSynth(dir, "like.wav",
                    synthChord(85, 880, 1318, 1760, tvos ? 0.22f : 0.34f));

            loadedProfile = profile;
        } catch (Throwable ignored) {
            release();
        }
    }

    public synchronized void release() {
        if (pool != null) {
            try { pool.release(); } catch (Exception ignored) {}
            pool = null;
        }
        loadedProfile = -1;
        sfxMove = sfxConfirm = sfxBack = sfxToggleOn = sfxToggleOff = sfxLike = 0;
    }

    public void playMove(View anchor, Prefs prefs) {
        play(anchor, prefs, 0);
    }

    public void playConfirm(View anchor, Prefs prefs) {
        play(anchor, prefs, 1);
    }

    public void playBack(View anchor, Prefs prefs) {
        play(anchor, prefs, 2);
    }

    public void playToggle(View anchor, Prefs prefs, boolean enabled) {
        play(anchor, prefs, enabled ? 3 : 4);
    }

    public void playLike(View anchor, Prefs prefs) {
        play(anchor, prefs, 5);
    }

    private void play(View anchor, Prefs prefs, int kind) {
        int profile = prefs != null ? prefs.getSfxProfile() : PROFILE_PS5;
        if (profile == PROFILE_OFF) return;
        if (profile == PROFILE_SYSTEM) {
            if (anchor != null) anchor.playSoundEffect(SoundEffectConstants.CLICK);
            return;
        }
        if (anchor != null) ensureLoaded(anchor.getContext(), profile);
        SoundPool p = pool;
        if (p == null) return;
        int id;
        float vol;
        switch (kind) {
            case 1: id = sfxConfirm; vol = 0.62f; break;
            case 2: id = sfxBack; vol = 0.52f; break;
            case 3: id = sfxToggleOn; vol = 0.55f; break;
            case 4: id = sfxToggleOff; vol = 0.50f; break;
            case 5: id = sfxLike; vol = 0.58f; break;
            case 0:
            default: id = sfxMove; vol = 0.44f; break;
        }
        if (id != 0) {
            try { p.play(id, vol, vol, 1, 0, 1.0f); } catch (Exception ignored) {}
        }
    }

    private int loadOrSynth(File dir, String name, short[] pcm) {
        File f = new File(dir, name);
        if (!f.exists() || f.length() < 64) {
            writeWav(f, pcm);
        }
        return pool.load(f.getAbsolutePath(), 1);
    }

    // Velvety wood-glass damped thock (PS5 / Switch style navigation tick)
    private static short[] synthWarmThock(int ms, double fStart, double fEnd, float amp) {
        int n = (SAMPLE_RATE * ms) / 1000;
        short[] out = new short[n];
        double phase = 0.0;
        for (int i = 0; i < n; i++) {
            double t = (double) i / n;
            double freq = fStart + (fEnd - fStart) * Math.pow(t, 0.55);
            phase += 2.0 * Math.PI * freq / SAMPLE_RATE;
            double attack = Math.min(1.0, i / 28.0);
            double env = attack * Math.exp(-t * 6.8);
            double s = Math.sin(phase) * 0.78 + Math.sin(phase * 2.02) * 0.22 * Math.exp(-t * 11.0);
            out[i] = clampPcm(s * env * amp);
        }
        return out;
    }

    // Smooth frequency glide (Back / Toggle / tvOS air tick)
    private static short[] synthSweep(int ms, double fStart, double fEnd, float amp, double harmonic) {
        int n = (SAMPLE_RATE * ms) / 1000;
        short[] out = new short[n];
        double phase = 0.0;
        for (int i = 0; i < n; i++) {
            double t = (double) i / n;
            double freq = fStart + (fEnd - fStart) * t;
            phase += 2.0 * Math.PI * freq / SAMPLE_RATE;
            double attack = Math.min(1.0, i / 36.0);
            double env = attack * Math.pow(1.0 - t, 1.85);
            double s = Math.sin(phase) + harmonic * Math.sin(phase * 2.0);
            out[i] = clampPcm(s * env * amp);
        }
        return out;
    }

    // Warm futuristic two-note confirm chime
    private static short[] synthTwoTone(int ms, double f1, double f2, float amp) {
        int n = (SAMPLE_RATE * ms) / 1000;
        short[] out = new short[n];
        int split = (int) (n * 0.34);
        double p1 = 0.0, p2 = 0.0;
        for (int i = 0; i < n; i++) {
            double t = (double) i / n;
            p1 += 2.0 * Math.PI * f1 / SAMPLE_RATE;
            double a1 = Math.min(1.0, i / 24.0) * Math.exp(-t * 7.5);
            double val = Math.sin(p1) * a1 * 0.65;
            if (i >= split) {
                double t2 = (double) (i - split) / Math.max(1, n - split);
                p2 += 2.0 * Math.PI * f2 / SAMPLE_RATE;
                double a2 = Math.min(1.0, (i - split) / 30.0) * Math.exp(-t2 * 5.2);
                val += Math.sin(p2) * a2 * 0.72;
            }
            out[i] = clampPcm(val * amp);
        }
        return out;
    }

    // Crystalline soft chord for Heart / Like ♥
    private static short[] synthChord(int ms, double f1, double f2, double f3, float amp) {
        int n = (SAMPLE_RATE * ms) / 1000;
        short[] out = new short[n];
        double p1 = 0, p2 = 0, p3 = 0;
        for (int i = 0; i < n; i++) {
            double t = (double) i / n;
            p1 += 2.0 * Math.PI * f1 / SAMPLE_RATE;
            p2 += 2.0 * Math.PI * f2 / SAMPLE_RATE;
            p3 += 2.0 * Math.PI * f3 / SAMPLE_RATE;
            double attack = Math.min(1.0, i / 48.0);
            double env = attack * Math.exp(-t * 5.2);
            double s = 0.45 * Math.sin(p1) + 0.35 * Math.sin(p2) + 0.20 * Math.sin(p3);
            out[i] = clampPcm(s * env * amp);
        }
        return out;
    }

    private static short clampPcm(double v) {
        int iv = (int) Math.round(v * 32767.0);
        if (iv > 32767) iv = 32767;
        if (iv < -32768) iv = -32768;
        return (short) iv;
    }

    private static void writeWav(File file, short[] pcm) {
        int dataBytes = pcm.length * 2;
        byte[] wav = new byte[44 + dataBytes];
        // RIFF header
        wav[0] = 'R'; wav[1] = 'I'; wav[2] = 'F'; wav[3] = 'F';
        putLeInt(wav, 4, 36 + dataBytes);
        wav[8] = 'W'; wav[9] = 'A'; wav[10] = 'V'; wav[11] = 'E';
        wav[12] = 'f'; wav[13] = 'm'; wav[14] = 't'; wav[15] = ' ';
        putLeInt(wav, 16, 16); // PCM fmt chunk size
        putLeShort(wav, 20, 1); // PCM format
        putLeShort(wav, 22, 1); // Mono
        putLeInt(wav, 24, SAMPLE_RATE);
        putLeInt(wav, 28, SAMPLE_RATE * 2);
        putLeShort(wav, 32, 2);
        putLeShort(wav, 34, 16);
        wav[36] = 'd'; wav[37] = 'a'; wav[38] = 't'; wav[39] = 'a';
        putLeInt(wav, 40, dataBytes);
        int o = 44;
        for (short s : pcm) {
            wav[o++] = (byte) (s & 0xFF);
            wav[o++] = (byte) ((s >>> 8) & 0xFF);
        }
        try (FileOutputStream fos = new FileOutputStream(file)) {
            fos.write(wav);
        } catch (Exception ignored) {}
    }

    private static void putLeInt(byte[] b, int off, int v) {
        b[off] = (byte) (v & 0xFF);
        b[off + 1] = (byte) ((v >>> 8) & 0xFF);
        b[off + 2] = (byte) ((v >>> 16) & 0xFF);
        b[off + 3] = (byte) ((v >>> 24) & 0xFF);
    }

    private static void putLeShort(byte[] b, int off, int v) {
        b[off] = (byte) (v & 0xFF);
        b[off + 1] = (byte) ((v >>> 8) & 0xFF);
    }
}
