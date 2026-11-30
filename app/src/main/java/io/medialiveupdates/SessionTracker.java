package io.medialiveupdates;

import android.content.Context;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSession;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Handler;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class SessionTracker {
    private final MediaSessionManager manager;
    private final Handler main;
    private final CapsuleRuntime owner;
    private final Map<MediaSession.Token, Watch> watched = new LinkedHashMap<>();
    private final List<Watch> ordered = new ArrayList<>();
    private final MediaSessionManager.OnActiveSessionsChangedListener listener;
    private boolean closed;

    SessionTracker(Context context, Handler main, CapsuleRuntime owner) {
        manager = context.getSystemService(MediaSessionManager.class);
        this.main = main;
        this.owner = owner;
        listener = list -> owner.protect(() -> {
            if (!closed) { replace(list); owner.refreshPlayer(); }
        });
    }

    void start() {
        manager.addOnActiveSessionsChangedListener(listener, null, main);
        replace(manager.getActiveSessions(null));
    }

    private void replace(List<MediaController> controllers) {
        ordered.clear();
        if (controllers != null) for (MediaController c : controllers) {
            MediaSession.Token token = c.getSessionToken();
            Watch watch = watched.get(token);
            if (watch == null) {
                watch = new Watch(c);
                watched.put(token, watch);
                c.registerCallback(watch, main);
            }
            if (!ordered.contains(watch)) ordered.add(watch);
        }
        for (Watch watch : new ArrayList<>(watched.values())) {
            if (!ordered.contains(watch)) remove(watch);
        }
    }

    MediaController select(boolean hidePaused) {
        MediaController result = null;
        int best = 0;
        for (Watch watch : ordered) {
            PlaybackState state = watch.controller.getPlaybackState();
            if (state == null) continue;
            int rank = MediaPolicy.priority(state.getState(), hidePaused);
            if (rank > best) { best = rank; result = watch.controller; }
        }
        return result;
    }

    private void remove(Watch watch) {
        watched.remove(watch.controller.getSessionToken());
        ordered.remove(watch);
        try { watch.controller.unregisterCallback(watch); } catch (RuntimeException ignored) { }
    }

    void close() {
        closed = true;
        try { manager.removeOnActiveSessionsChangedListener(listener); }
        finally {
            for (Watch watch : new ArrayList<>(watched.values())) remove(watch);
        }
    }

    private final class Watch extends MediaController.Callback {
        final MediaController controller;
        Watch(MediaController controller) { this.controller = controller; }
        private void changed() {
            if (!closed) owner.protect(owner::refreshPlayer);
        }
        @Override public void onPlaybackStateChanged(PlaybackState state) { changed(); }
        @Override public void onMetadataChanged(MediaMetadata metadata) { changed(); }
        @Override public void onSessionDestroyed() {
            owner.protect(() -> {
                if (!closed && watched.get(controller.getSessionToken()) == this) {
                    remove(this);
                    changed();
                }
            });
        }
    }
}
