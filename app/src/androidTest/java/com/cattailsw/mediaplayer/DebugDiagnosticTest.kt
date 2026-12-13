package com.cattailsw.mediaplayer

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlaybackException
import androidx.media3.exoplayer.mediacodec.MediaCodecRenderer.DecoderInitializationException
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.IOException
import java.net.UnknownHostException
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@androidx.annotation.OptIn(UnstableApi::class)
class DebugDiagnosticTest {
    @Test fun decoderStartupReportsFormatAndDiagnosticWithoutPersonalFields() {
        val marker = "privateFixture73"
        val format = Format.Builder().setSampleMimeType("video/avc").setWidth(1920)
            .setHeight(1080).setLabel(marker).build()
        val init = DecoderInitializationException(format, IllegalStateException(marker), false, -49999)
        val error = ExoPlaybackException.createForRenderer(init, "MediaCodecVideoRenderer", 0,
            format, C.FORMAT_HANDLED, null, false, PlaybackException.ERROR_CODE_DECODER_INIT_FAILED)
        val item = Playback(Uri.parse("https://example.invalid/media?token=$marker"), marker, false, false)
        val rows = Diagnostics.playback(item, error, 1234L).flatMap { it.rows }.toMap()
        assertFalse(rows.toString().contains(marker))
        assertEquals("HTTPS", rows["Source"])
        assertEquals("1234 ms", rows["Position"])
        assertEquals("MediaCodecVideoRenderer", rows["Renderer"])
        assertEquals("video/avc", rows["Input"])
        assertEquals("1920 × 1080", rows["Resolution"])
        assertTrue(rows["Diagnostic"].orEmpty().contains("49999"))
        assertTrue(rows["Media3"].orEmpty().contains("ERROR_CODE_DECODER_INIT_FAILED"))
        assertTrue(rows["Causes"].orEmpty().contains("DecoderInitializationException"))
    }

    @Test fun networkSummaryUsesOnlyBoundedExceptionTypes() {
        val dns = UnknownHostException("private-host.invalid")
        val outer = IOException("https://private-host.invalid/token", dns)
        dns.initCause(outer)
        assertEquals("IOException → UnknownHostException", Diagnostics.network(outer))
    }
}
