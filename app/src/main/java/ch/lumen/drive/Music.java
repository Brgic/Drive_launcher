package ch.lumen.drive;

import android.content.ComponentName;
import android.content.Context;
import android.graphics.Bitmap;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.KeyEvent;

import java.util.List;

/** Verfolgt die aktive Wiedergabe (Musik-App, Bluetooth, Radio-App) und steuert sie. */
final class Music {
    interface Listener {
        void onMusic(Music m);
    }

    private final Context ctx;
    private final ComponentName listenerComp;
    private final Handler main = new Handler(Looper.getMainLooper());
    private MediaSessionManager msm;
    private MediaController controller;
    private Listener listener;
    private boolean started;

    String title, artist, pkg;
    Bitmap art;
    boolean playing;
    long duration = -1;

    private final MediaController.Callback cb = new MediaController.Callback() {
        @Override
        public void onPlaybackStateChanged(PlaybackState state) {
            readState();
            notifyListener();
        }

        @Override
        public void onMetadataChanged(MediaMetadata metadata) {
            readMeta();
            notifyListener();
        }

        @Override
        public void onSessionDestroyed() {
            pickSession();
        }
    };

    private final MediaSessionManager.OnActiveSessionsChangedListener sessionsChanged =
            new MediaSessionManager.OnActiveSessionsChangedListener() {
                @Override
                public void onActiveSessionsChanged(List<MediaController> controllers) {
                    pickSession();
                }
            };

    Music(Context c) {
        ctx = c.getApplicationContext();
        listenerComp = new ComponentName(ctx, MediaListener.class);
        msm = (MediaSessionManager) ctx.getSystemService(Context.MEDIA_SESSION_SERVICE);
    }

    void setListener(Listener l) {
        listener = l;
    }

    boolean hasAccess() {
        String s = Settings.Secure.getString(ctx.getContentResolver(), "enabled_notification_listeners");
        return s != null && s.contains(ctx.getPackageName());
    }

    void start() {
        if (started || msm == null || !hasAccess()) {
            notifyListener();
            return;
        }
        try {
            msm.addOnActiveSessionsChangedListener(sessionsChanged, listenerComp, main);
            started = true;
            pickSession();
        } catch (SecurityException e) {
            started = false;
            notifyListener();
        }
    }

    void stop() {
        if (!started) return;
        try {
            msm.removeOnActiveSessionsChangedListener(sessionsChanged);
        } catch (Exception ignored) {
        }
        if (controller != null) controller.unregisterCallback(cb);
        controller = null;
        started = false;
    }

    /** Spielende Sitzung bevorzugen, sonst die oberste. */
    private void pickSession() {
        MediaController best = null;
        try {
            List<MediaController> list = msm.getActiveSessions(listenerComp);
            for (MediaController m : list) {
                PlaybackState st = m.getPlaybackState();
                if (st != null && st.getState() == PlaybackState.STATE_PLAYING) {
                    best = m;
                    break;
                }
            }
            if (best == null && !list.isEmpty()) best = list.get(0);
        } catch (SecurityException ignored) {
        }
        if (controller != null && best != null && controller.getSessionToken().equals(best.getSessionToken())) {
            return;
        }
        if (controller != null) controller.unregisterCallback(cb);
        controller = best;
        if (controller != null) {
            controller.registerCallback(cb, main);
            pkg = controller.getPackageName();
        } else {
            pkg = null;
        }
        readMeta();
        readState();
        notifyListener();
    }

    private void readMeta() {
        title = artist = null;
        art = null;
        duration = -1;
        if (controller == null) return;
        MediaMetadata md = controller.getMetadata();
        if (md == null) return;
        title = md.getString(MediaMetadata.METADATA_KEY_TITLE);
        if (title == null) title = md.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE);
        artist = md.getString(MediaMetadata.METADATA_KEY_ARTIST);
        if (artist == null) artist = md.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST);
        if (artist == null) artist = md.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE);
        art = md.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
        if (art == null) art = md.getBitmap(MediaMetadata.METADATA_KEY_ART);
        if (art == null) art = md.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON);
        duration = md.getLong(MediaMetadata.METADATA_KEY_DURATION);
    }

    private void readState() {
        PlaybackState st = controller != null ? controller.getPlaybackState() : null;
        playing = st != null && (st.getState() == PlaybackState.STATE_PLAYING
                || st.getState() == PlaybackState.STATE_BUFFERING);
    }

    /** Aktuelle Position in ms oder -1. */
    long position() {
        PlaybackState st = controller != null ? controller.getPlaybackState() : null;
        if (st == null || st.getPosition() < 0) return -1;
        long pos = st.getPosition();
        if (st.getState() == PlaybackState.STATE_PLAYING) {
            pos += (long) ((SystemClock.elapsedRealtime() - st.getLastPositionUpdateTime()) * st.getPlaybackSpeed());
        }
        return duration > 0 ? Math.min(pos, duration) : pos;
    }

    boolean hasSession() {
        return controller != null;
    }

    void playPause() {
        if (controller != null) {
            if (playing) controller.getTransportControls().pause();
            else controller.getTransportControls().play();
        } else {
            key(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE);
        }
    }

    void next() {
        if (controller != null) controller.getTransportControls().skipToNext();
        else key(KeyEvent.KEYCODE_MEDIA_NEXT);
    }

    void prev() {
        if (controller != null) controller.getTransportControls().skipToPrevious();
        else key(KeyEvent.KEYCODE_MEDIA_PREVIOUS);
    }

    /** Ohne Zugriff: Medientasten an das System schicken (funktioniert mit den meisten Apps). */
    private void key(int code) {
        AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
        if (am == null) return;
        am.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, code));
        am.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, code));
    }

    private void notifyListener() {
        if (listener != null) listener.onMusic(this);
    }
}
