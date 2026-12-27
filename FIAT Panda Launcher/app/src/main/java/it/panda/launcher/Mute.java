package it.panda.launcher;

import android.content.Context;
import android.media.AudioManager;

/** Tasto muto. Due metodi, perché non tutte le autoradio rispondono al muto di sistema. */
public final class Mute {

    public enum Method {
        /** Muto di Android. */
        SYSTEM,
        /** Volume a zero, poi si ripristina quello di prima. */
        ZERO
    }

    private Mute() {
    }

    public static Method current(Context c) {
        try {
            return Method.valueOf(Prefs.getMuteMethod(c));
        } catch (IllegalArgumentException e) {
            return Method.SYSTEM;
        }
    }

    public static boolean isMuted(Context c) {
        AudioManager audio = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
        return audio.isStreamMute(AudioManager.STREAM_MUSIC) || audio.getStreamVolume(AudioManager.STREAM_MUSIC) == 0;
    }

    /** Attiva o toglie il muto; false se il sistema non lo permette o non ha risposto. */
    public static boolean toggle(Context c) {
        AudioManager audio = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
        boolean muted = isMuted(c);
        try {
            if (muted && audio.isStreamMute(AudioManager.STREAM_MUSIC)) {
                audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_UNMUTE, 0);
            } else if (muted) {
                audio.setStreamVolume(AudioManager.STREAM_MUSIC, Math.max(1, Prefs.getVolumeBeforeMute(c)), 0);
            } else if (current(c) == Method.SYSTEM) {
                audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_MUTE, 0);
            } else {
                Prefs.setVolumeBeforeMute(c, audio.getStreamVolume(AudioManager.STREAM_MUSIC));
                audio.setStreamVolume(AudioManager.STREAM_MUSIC, 0, 0);
            }
        } catch (SecurityException e) {
            return false; // "Non disturbare" attivo
        }
        return isMuted(c) != muted;
    }
}
