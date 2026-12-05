package io.xlist.player

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** PlaybackSession：mini 播放条的状态源（装载/镜像/isSameSource）。 */
@RunWith(RobolectricTestRunner::class)
class PlaybackSessionTest {

    private val session = PlaybackSession(
        PlaybackPlayerManager(ApplicationProvider.getApplicationContext<Context>()),
    )

    @Test
    fun initialStateIsInactive() {
        val state = session.state.value
        assertFalse(state.isActive)
        assertEquals("", state.name)
    }

    @Test
    fun onSourceLoadedActivates() {
        session.onSourceLoaded("/music/", "song.mp3")
        val state = session.state.value
        assertTrue(state.isActive)
        assertEquals("song.mp3", state.name)
        assertEquals("/music/", state.path)
        assertEquals("/music/", state.routePath)
        assertEquals("song.mp3", state.routeName)
    }

    @Test
    fun isSameSourceMatchesOnlyWhenActive() {
        // 未装载：恒 false
        assertFalse(session.isSameSource("/music/", "song.mp3"))

        session.onSourceLoaded("/music/", "song.mp3")
        assertTrue(session.isSameSource("/music/", "song.mp3"))
        assertFalse(session.isSameSource("/music/", "other.mp3"))
        assertFalse(session.isSameSource("/podcast/", "song.mp3"))
    }

    @Test
    fun onPlaybackChangedMirrors() {
        session.onSourceLoaded("/music/", "song.mp3")
        session.onPlaybackChanged(isPlaying = true, positionMs = 42_000, durationMs = 180_000)
        val state = session.state.value
        assertTrue(state.isPlaying)
        assertEquals(42_000L, state.positionMs)
        assertEquals(180_000L, state.durationMs)
    }

    @Test
    fun clearResets() {
        session.onSourceLoaded("/music/", "song.mp3")
        session.onPlaybackChanged(true, 1000, 2000)
        session.clear()
        val state = session.state.value
        assertFalse(state.isActive)
        assertEquals("", state.name)
        assertEquals(0L, state.positionMs)
    }
}
