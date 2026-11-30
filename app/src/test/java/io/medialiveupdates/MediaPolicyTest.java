package io.medialiveupdates;

import android.media.session.PlaybackState;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class MediaPolicyTest {
    @Test public void activePlaybackOutranksLoadingAndPausedSessions() {
        int playing = MediaPolicy.priority(PlaybackState.STATE_PLAYING, false);
        int loading = MediaPolicy.priority(PlaybackState.STATE_BUFFERING, false);
        int paused = MediaPolicy.priority(PlaybackState.STATE_PAUSED, false);
        assertTrue(playing > loading);
        assertTrue(loading > paused);
        assertTrue(paused > 0);
    }

    @Test public void equivalentPlaybackStatesHaveEqualRank() {
        for (boolean hidePaused : new boolean[]{false, true}) {
            int playing = MediaPolicy.priority(PlaybackState.STATE_PLAYING, hidePaused);
            int loading = MediaPolicy.priority(PlaybackState.STATE_BUFFERING, hidePaused);
            assertTrue(playing > loading && loading > 0);
            assertEquals(playing, MediaPolicy.priority(PlaybackState.STATE_FAST_FORWARDING, hidePaused));
            assertEquals(playing, MediaPolicy.priority(PlaybackState.STATE_REWINDING, hidePaused));
            assertEquals(loading, MediaPolicy.priority(PlaybackState.STATE_CONNECTING, hidePaused));
        }
    }

    @Test public void hidingPausedExcludesPausedSessions() {
        assertEquals(0, MediaPolicy.priority(PlaybackState.STATE_PAUSED, true));
    }

    @Test public void inactiveAndUnknownStatesAreExcluded() {
        int[] states = {PlaybackState.STATE_NONE, PlaybackState.STATE_STOPPED,
                PlaybackState.STATE_ERROR, Integer.MAX_VALUE};
        for (int state : states) {
            assertEquals(0, MediaPolicy.priority(state, true));
            assertEquals(0, MediaPolicy.priority(state, false));
        }
    }

    @Test public void contentOutsideSlotOrFullSlotHidesChip() {
        assertEquals(0, MediaPolicy.space(100, -1, 2, 25, 110));
        assertEquals(0, MediaPolicy.space(100, 101, 2, 25, 110));
        assertEquals(0, MediaPolicy.space(100, 100, 2, 25, 110));
        assertEquals(0, MediaPolicy.space(0, 0, 2, 25, 110));
    }

    @Test public void gapAndMinimumAreAppliedBeforeShowingChip() {
        assertEquals(0, MediaPolicy.space(100, 74, 2, 25, 110));
        assertEquals(25, MediaPolicy.space(100, 73, 2, 25, 110));
        assertEquals(26, MediaPolicy.space(100, 72, 2, 25, 110));
    }

    @Test public void widthUsesOnlyRemainingSpaceAndStopsAtMaximum() {
        assertEquals(109, MediaPolicy.space(200, 89, 2, 25, 110));
        assertEquals(110, MediaPolicy.space(200, 88, 2, 25, 110));
        assertEquals(110, MediaPolicy.space(200, 0, 2, 25, 110));
    }
}
