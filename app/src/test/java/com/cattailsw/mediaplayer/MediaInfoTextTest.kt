package com.cattailsw.mediaplayer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MediaInfoTextTest {
    @Test fun bytesPreserveTheExactCountAcrossBinaryUnits() {
        assertEquals("1 byte", MediaInfoText.bytes(1))
        assertEquals("1,023 bytes", MediaInfoText.bytes(1023))
        assertEquals("1 KiB (1,024 bytes)", MediaInfoText.bytes(1024))
        assertEquals("1.5 MiB (1,572,864 bytes)", MediaInfoText.bytes(1_572_864))
        assertEquals("1.47 GiB (1,578,000,000 bytes)", MediaInfoText.bytes(1_578_000_000))
        assertEquals("4 GiB (4,294,967,297 bytes)", MediaInfoText.bytes(4_294_967_297L))
        assertEquals("8 EiB (9,223,372,036,854,775,807 bytes)", MediaInfoText.bytes(Long.MAX_VALUE))
    }

    @Test fun bitrateUsesDecimalUnits() {
        assertEquals("0.001 kb/s", MediaInfoText.bitrate(1))
        assertEquals("128 kb/s", MediaInfoText.bitrate(128_000))
        assertEquals("999.999 kb/s", MediaInfoText.bitrate(999_999))
        assertEquals("1 Mb/s", MediaInfoText.bitrate(1_000_000))
        assertEquals("2.346 Mb/s", MediaInfoText.bitrate(2_345_500))
        assertEquals("4294.967 Mb/s", MediaInfoText.bitrate(4_294_967_296L))
    }

    @Test fun combinedEstimateRoundsHalfUpToPositiveBitsPerSecond() {
        assertEquals(1_500_000L, MediaInfoText.overallBitrate(375_000, 2000))
        assertEquals(3L, MediaInfoText.overallBitrate(1, 3200))
        assertEquals(2L, MediaInfoText.overallBitrate(1, 3201))
        assertEquals(1L, MediaInfoText.overallBitrate(1, 16000))
        assertNull(MediaInfoText.overallBitrate(1, 16001))
    }

    @Test fun combinedEstimateChecksTheFinalRangeWithoutOverflow() {
        assertEquals(8000L, MediaInfoText.overallBitrate(Long.MAX_VALUE, Long.MAX_VALUE))
        assertEquals(Long.MAX_VALUE, MediaInfoText.overallBitrate(Long.MAX_VALUE, 8000))
        assertNull(MediaInfoText.overallBitrate(Long.MAX_VALUE, 7999))
    }

    @Test fun durationUsesWholeSecondsAndDoesNotWrapAtADay() {
        assertEquals("0:00", MediaInfoText.duration(999))
        assertEquals("0:59", MediaInfoText.duration(59_999))
        assertEquals("1:00", MediaInfoText.duration(60_000))
        assertEquals("59:59", MediaInfoText.duration(3_599_999))
        assertEquals("1:00:00", MediaInfoText.duration(3_600_000))
        assertEquals("25:02:03", MediaInfoText.duration(90_123_456))
        assertEquals("2562047788015:12:55", MediaInfoText.duration(Long.MAX_VALUE))
    }

    @Test fun frameRateRoundsWithoutPadding() {
        assertEquals("23.976 fps", MediaInfoText.frameRate(23.976024f))
        assertEquals("29.97 fps", MediaInfoText.frameRate(29.97f))
        assertEquals("60 fps", MediaInfoText.frameRate(59.9999f))
        assertEquals("<0.001 fps", MediaInfoText.frameRate(Float.MIN_VALUE))
    }

    @Test fun audioReportsOnlyKnownPrecisionAndChannelCounts() {
        assertEquals("0.001 kHz", MediaInfoText.sampleRate(1))
        assertEquals("44.1 kHz", MediaInfoText.sampleRate(44_100))
        assertEquals("48 kHz", MediaInfoText.sampleRate(48_000))
        assertEquals("48.001 kHz", MediaInfoText.sampleRate(48_001))
        assertEquals("Mono", MediaInfoText.channels(1))
        assertEquals("Stereo (2 channels)", MediaInfoText.channels(2))
        assertEquals("6 channels", MediaInfoText.channels(6))
        assertEquals("8 channels", MediaInfoText.channels(8))
    }

    @Test fun unknownInputsAreUnavailable() {
        for (value in listOf(0L, -1L, Long.MIN_VALUE, Long.MIN_VALUE + 1)) {
            assertNull(MediaInfoText.bytes(value))
            assertNull(MediaInfoText.bitrate(value))
            assertNull(MediaInfoText.duration(value))
            assertNull(MediaInfoText.overallBitrate(value, 1))
            assertNull(MediaInfoText.overallBitrate(1, value))
        }
        for (value in listOf(0, -1, Int.MIN_VALUE)) {
            assertNull(MediaInfoText.sampleRate(value))
            assertNull(MediaInfoText.channels(value))
        }
        for (fps in listOf(0f, -1f, Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY)) {
            assertNull(MediaInfoText.frameRate(fps))
        }
    }
}
