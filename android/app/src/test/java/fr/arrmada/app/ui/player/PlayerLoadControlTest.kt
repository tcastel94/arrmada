package fr.arrmada.app.ui.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.Timeline
import androidx.media3.common.TrackGroup
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.analytics.PlayerId
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.TrackGroupArray
import androidx.media3.exoplayer.trackselection.ExoTrackSelection
import androidx.media3.exoplayer.trackselection.FixedTrackSelection
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Le réglage de mémoire arrive bien jusqu'à Media3 : le vrai LoadControl cesse de charger. */
@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class PlayerLoadControlTest {

    private val heap192 = 192L * 1024 * 1024
    private val period = MediaSource.MediaPeriodId(Any())

    /** [control] demande-t-il la suite, avec 20 s d'avance et [megabytes] Mo déjà en mémoire ? */
    private fun keepsLoading(control: DefaultLoadControl, megabytes: Int): Boolean {
        val group = TrackGroup(Format.Builder().setSampleMimeType("video/avc").build())
        val selection: ExoTrackSelection = FixedTrackSelection(group, 0)
        val parameters = LoadControl.Parameters(
            PlayerId.UNSET, Timeline.EMPTY, period, 0L, 20 * C.MICROS_PER_SECOND, 1f, true, false, C.TIME_UNSET,
        )
        control.onPrepared(PlayerId.UNSET)
        control.onTracksSelected(parameters, TrackGroupArray(group), arrayOf(selection))
        repeat(megabytes * 1024 * 1024 / C.DEFAULT_BUFFER_SEGMENT_SIZE) { control.allocator.allocate() }
        return control.shouldContinueLoading(parameters)
    }

    @Test
    fun `sous le plafond, le chargement continue`() {
        assertTrue(keepsLoading(playerLoadControl(heap192), megabytes = 60))
    }

    @Test
    fun `plafond atteint, le chargement s'arrete avant que la memoire soit pleine`() {
        assertFalse(keepsLoading(playerLoadControl(heap192), megabytes = 65))
    }
}
