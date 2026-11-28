package app.yoink.tv

import org.junit.Assert.*
import org.junit.Test

class HlsPlaylistTest {
    @Test fun subtitleRenditionsDoNotBlockMuxedVideoAndVariantsStayBounded() {
        val master = "#EXTM3U\n#EXT-X-MEDIA:TYPE=SUBTITLES,GROUP-ID=\"subs\",URI=\"captions.m3u8\"\n#EXT-X-STREAM-INF:BANDWIDTH=1000000,RESOLUTION=640x360\nlow.m3u8\n#EXT-X-STREAM-INF:BANDWIDTH=4000000,RESOLUTION=1920x1080\nhigh.m3u8\n#EXT-X-STREAM-INF:BANDWIDTH=15000000,RESOLUTION=3840x2160\n4k.m3u8"
        assertEquals("https://example.com/high.m3u8", HlsPlaylist.parse("https://example.com/master.m3u8", master).variant)
        assertTrue(runCatching { HlsPlaylist.parse("https://example.com/master.m3u8", master.replace("TYPE=SUBTITLES", "TYPE=AUDIO")) }.isFailure)
    }

    @Test fun resolvesRelativeMasterAndSurvivesSequenceGaps() {
        val master = HlsPlaylist.parse("https://example.com/live/master.m3u8", "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1000\nvideo.m3u8")
        assertEquals("https://example.com/live/video.m3u8", master.variant)
        fun list(seq: Int) = HlsPlaylist.parse(master.variant!!, "#EXTM3U\n#EXT-X-TARGETDURATION:3\n#EXT-X-MEDIA-SEQUENCE:$seq\n#EXTINF:2.9,\na.ts\n#EXTINF:2.9,\nb.ts")
        assertEquals(10L, list(10).segments.first().sequence)
        assertEquals(110L, list(110).segments.first().sequence)
        assertEquals("https://example.com/live/b.ts", list(110).segments.last().url)
    }
    @Test fun rejectsMissingZeroAndNonFiniteTimingOrProtectedSegments() {
        for (timing in listOf("", "#EXT-X-TARGETDURATION:0", "#EXT-X-TARGETDURATION:NaN"))
            assertTrue(runCatching { HlsPlaylist.parse("https://example.com/a", "#EXTM3U\n$timing\n#EXTINF:3,\na.ts") }.isFailure)
        for (tag in listOf("#EXTINF:0,", "#EXTINF:NaN,", "#EXT-X-KEY:METHOD=AES-128,URI=\"key\"\n#EXTINF:3,"))
            assertTrue(runCatching { HlsPlaylist.parse("https://example.com/a", "#EXTM3U\n#EXT-X-TARGETDURATION:3\n$tag\na.ts") }.isFailure)
    }
}
