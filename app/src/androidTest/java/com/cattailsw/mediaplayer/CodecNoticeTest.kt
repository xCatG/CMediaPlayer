package com.cattailsw.mediaplayer

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.PlaybackException
import androidx.media3.common.TrackGroup
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlaybackException
import androidx.media3.exoplayer.mediacodec.MediaCodecRenderer.DecoderInitializationException
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@androidx.annotation.OptIn(UnstableApi::class)
class CodecNoticeTest {
    private fun group(mime: String, support: Int, selected: Boolean = false): Tracks.Group {
        val format = Format.Builder().setSampleMimeType(mime).setLabel("private-title").build()
        return Tracks.Group(TrackGroup(format), false, intArrayOf(support), booleanArrayOf(selected))
    }

    private val missing = group("video/mpeg2", C.FORMAT_UNSUPPORTED_SUBTYPE)
    private val audio = group("audio/mp4a-latm", C.FORMAT_HANDLED, true)
    private val video = group("video/avc", C.FORMAT_HANDLED, true)
    private val dts = group("audio/vnd.dts", C.FORMAT_UNSUPPORTED_SUBTYPE)

    @Test fun explainsAudioOnlyAndSilentVideoWithoutRejectingPlayback() {
        val notice = codecNotice(Tracks(listOf(missing, audio)))!!
        assertEquals("Audio only", notice.title)
        assertEquals("This device has no compatible decoder for MPEG-2 video.", notice.message)
        val silent = codecNotice(Tracks(listOf(video, dts)))!!
        assertEquals("Video only", silent.title)
        assertFalse(silent.noPicture)
        assertTrue(codecNotice(Tracks(listOf(dts)))!!.noPicture)
        assertTrue(silent.message.contains("DTS audio"))
        val neither = codecNotice(Tracks(listOf(missing, dts)))!!
        assertTrue(neither.message.contains("MPEG-2 video"))
        assertTrue(neither.message.contains("DTS audio"))
        assertFalse(neither.message.contains("private-title"))
        assertFalse(codecNotice(Tracks(listOf(missing)))!!.title.contains("Audio only"))
    }

    @Test fun ignoresAbsentDisabledAndAlternativeTracks() {
        assertNull(codecNotice(Tracks.EMPTY))
        assertNull(codecNotice(Tracks(listOf(audio))))
        assertNull(codecNotice(Tracks(listOf(video))))
        assertNull(codecNotice(Tracks(listOf(missing, audio, video))))
        assertNull(codecNotice(Tracks(listOf(missing, audio)), setOf(C.TRACK_TYPE_VIDEO)))
        val alt = group("video/hevc", C.FORMAT_HANDLED)
        assertNull(codecNotice(Tracks(listOf(missing, audio, alt))))
        for (support in listOf(C.FORMAT_UNSUPPORTED_DRM, C.FORMAT_EXCEEDS_CAPABILITIES)) {
            assertNull(codecNotice(Tracks(listOf(audio, group("video/hevc", support)))))
        }
    }

    @Test fun missingDecoderIsDistinctFromFailedQueryOrProtectedContent() {
        val format = missing.getTrackFormat(0)
        fun message(code: Int, secure: Boolean = false): String {
            val cause = DecoderInitializationException(format, null, secure, code)
            return playbackMessage(ExoPlaybackException.createForRenderer(cause, "MediaCodecVideoRenderer",
                0, format, C.FORMAT_HANDLED, null, false, PlaybackException.ERROR_CODE_DECODER_INIT_FAILED))
        }
        assertEquals("This device has no compatible decoder for MPEG-2 video.", message(-49999))
        assertFalse(message(-49998).contains("no compatible"))
        assertTrue(message(-49999, true).contains("protected content"))
    }

    @Test fun decoderErrorsIdentifyTheTrackButDoNotGuessAtMissingCodecs() {
        fun message(code: Int, support: Int) = playbackMessage(ExoPlaybackException.createForRenderer(
            IllegalStateException("private-title"), "MediaCodecVideoRenderer", 0,
            missing.getTrackFormat(0), support, null, false, code))
        val unsupported = message(PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
            C.FORMAT_UNSUPPORTED_SUBTYPE)
        assertEquals("This device has no compatible decoder for MPEG-2 video.", unsupported)
        val failed = message(PlaybackException.ERROR_CODE_DECODING_FAILED, C.FORMAT_HANDLED)
        assertTrue(failed.contains("MPEG-2 video"))
        assertFalse(failed.contains("no compatible"))
        assertFalse(failed.contains("private-title"))
        val source = playbackMessage(PlaybackException("private-title", IllegalStateException(),
            PlaybackException.ERROR_CODE_IO_UNSPECIFIED))
        assertFalse(source.contains("decoder"))
        assertFalse(source.contains("private-title"))
    }
}
