package io.medialiveupdates;

import android.media.session.PlaybackState;

final class MediaPolicy {
    private MediaPolicy() { }

    static int priority(int state, boolean hidePaused) {
        switch (state) {
            case PlaybackState.STATE_PLAYING:
            case PlaybackState.STATE_FAST_FORWARDING:
            case PlaybackState.STATE_REWINDING:
                return 3;
            case PlaybackState.STATE_BUFFERING:
            case PlaybackState.STATE_CONNECTING:
                return 2;
            case PlaybackState.STATE_PAUSED:
                return hidePaused ? 0 : 1;
            default:
                return 0;
        }
    }

    // All distances in local pixels, measured from logical start. Negative means outside the slot.
    static int space(int slotWidth, int contentEnd, int gap, int minimum, int maximum) {
        if (contentEnd < 0 || contentEnd > slotWidth) return 0;
        int width = Math.min(maximum, slotWidth - contentEnd - gap);
        return width < minimum ? 0 : width;
    }
}
