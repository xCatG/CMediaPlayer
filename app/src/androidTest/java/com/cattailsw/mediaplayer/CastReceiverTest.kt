package com.cattailsw.mediaplayer

import androidx.media3.common.util.UnstableApi
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.android.gms.cast.MediaInfo
import com.google.android.gms.cast.MediaLoadRequestData
import com.google.android.gms.cast.MediaMetadata
import com.google.android.gms.cast.MediaQueueData
import com.google.android.gms.cast.MediaQueueItem
import com.google.android.gms.cast.MediaTrack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@androidx.annotation.OptIn(UnstableApi::class)
class CastReceiverTest {
    private val id = "cmedia-12345678-1234-1234-1234-123456789abc"
    private val url = "https://media.example/test.mp4?part=2"

    private fun media(contentId: String = id, contentUrl: String? = url) =
        MediaInfo.Builder(contentId)
            .setStreamType(MediaInfo.STREAM_TYPE_BUFFERED)
            .setContentType("video/mp4")
            .apply { if (contentUrl != null) setContentUrl(contentUrl) }

    private fun load(info: MediaInfo = media().build()) =
        MediaLoadRequestData.Builder().setMediaInfo(info).setCurrentTime(0L).setAutoplay(true)

    private fun metadata(title: String) = MediaMetadata().apply {
        putString(MediaMetadata.KEY_TITLE, title)
    }

    @Test fun senderSdkRoundTripPreservesDistinctIdAndStreamUrl() {
        val sent = castLoad(id, url, "Title", "video/mp4", false, 7544, false)
        val parsed = MediaLoadRequestData.fromJson(sent.toJson())
        assertEquals(CastRequest(id, url, "Title", 7544, false), castRequest(parsed))
        val opaque = castLoad(id, url, "Radio", null, true, 9876, true)
        assertEquals(MediaInfo.STREAM_TYPE_LIVE, opaque.mediaInfo!!.streamType)
        assertEquals(androidx.media3.common.C.TIME_UNSET, castRequest(opaque)!!.positionMs)
        val status = requireNotNull(castRequest(parsed)).status(false)
        assertEquals(id, status.mediaInfo?.contentId)
        assertNull(status.mediaInfo?.contentUrl)
        assertFalse(status.toJson().toString().contains("part=2"))
    }

    @Test fun manifestOptionsUseNativeOnlyForAPairedReceiver() {
        val context = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext
        val options = CastSenderOptions().getCastOptions(context)
        val standard = com.google.android.gms.cast.CastMediaControlIntent.DEFAULT_MEDIA_RECEIVER_APPLICATION_ID
        assertEquals(BuildConfig.CAST_APP_ID.ifEmpty { standard }, options.receiverApplicationId)
        assertEquals(options.receiverApplicationId != standard, options.launchOptions.androidReceiverCompatible)
        CastTvOptions().getOptions(context)
    }

    @Test fun mapsContentUrlTitlePositionAndPausedState() {
        val info = media().setMetadata(metadata("Night Train")).build()
        val data = load(info).setCurrentTime(3_000_000_001L).setAutoplay(false).build()
        val request = requireNotNull(castRequest(data))
        assertEquals(url, request.url)
        assertEquals("Night Train", request.title)
        assertEquals(3_000_000_001L, request.positionMs)
        assertFalse(request.play)
    }

    @Test fun acceptsAnotherIdClampsNegativeTimeAndDefaultsMissingTitle() {
        val info = media("cmedia-abcdef01-2345-4678-9abc-def012345678").build()
        val request = requireNotNull(castRequest(load(info).setCurrentTime(-1L).build()))
        assertEquals(0L, request.positionMs)
        assertTrue(request.play)
        assertEquals("Cast media", request.title)
    }

    @Test fun defaultsBlankTitle() {
        val info = media().setMetadata(metadata(" \t ")).build()
        assertEquals("Cast media", castRequest(load(info).build())?.title)
    }

    @Test fun requiresAnExactLowercaseCmediaUuid() {
        for (badId in listOf(
            url, id.removePrefix("cmedia-"), id.replace("abc", "ABC"), id.replace("abc", "abg"),
            id.dropLast(1), id + "0", id.replace("78-12", "7812")
        )) {
            assertNull(badId, castRequest(load(media(badId).build()).build()))
        }
    }

    @Test fun requiresMediaInfoAndAnExplicitContentUrl() {
        assertNull(castRequest(MediaLoadRequestData.Builder().build()))
        assertNull(castRequest(load(media(contentUrl = null).build()).build()))
        assertNull(castRequest(load(media(contentId = url, contentUrl = null).build()).build()))
    }

    @Test fun rejectsUnsafeUrls() {
        for (badUrl in listOf(
            "file:///test.mp4", "content://media/test.mp4", "smb://media.example/test.mp4",
            "https://localhost/test.mp4", "http://127.0.0.1/test.mp4", "https://[::1]/test.mp4",
            "https://user@media.example/test.mp4"
        )) {
            assertNull(badUrl, castRequest(load(media(contentUrl = badUrl).build()).build()))
        }
    }

    @Test fun rejectsQueueAndCredentialsIndependently() {
        val item = MediaQueueItem.Builder(media().build()).build()
        val queue = MediaQueueData.Builder().setItems(listOf(item)).build()
        assertNull(castRequest(load().setQueueData(queue).build()))
        assertNull(castRequest(load().setCredentials("fixture").build()))
        assertNull(castRequest(load().setCredentialsType("fixture").build()))
    }

    @Test fun rejectsEntityAndAuxiliaryTracksIndependently() {
        val track = MediaTrack.Builder(1L, MediaTrack.TYPE_TEXT)
            .setSubtype(MediaTrack.SUBTYPE_SUBTITLES)
            .setContentId("https://media.example/subtitles.vtt")
            .setContentType("text/vtt")
            .build()
        assertNull(castRequest(load(media().setEntity(url).build()).build()))
        assertNull(castRequest(load(media().setMediaTracks(listOf(track)).build()).build()))
        assertNull(castRequest(load().setActiveTrackIds(longArrayOf(1L)).build()))
    }
}
