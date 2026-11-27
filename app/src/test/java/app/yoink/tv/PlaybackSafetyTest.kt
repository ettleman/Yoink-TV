package app.yoink.tv

import org.junit.Assert.*
import org.junit.Test

class PlaybackSafetyTest {
    @Test fun byteRangesSupportSeekingAndRejectInvalidRequests() {
        assertEquals(0L..99L, ByteRange.parse(null, 100))
        assertEquals(20L..49L, ByteRange.parse("bytes=20-49", 100))
        assertEquals(90L..99L, ByteRange.parse("bytes=-10", 100))
        assertEquals(90L..99L, ByteRange.parse("bytes=90-", 100))
        assertEquals(90L..99L, ByteRange.parse("bytes=90-999", 100))
        assertNull(ByteRange.parse("bytes=100-", 100))
        assertNull(ByteRange.parse("bytes=20-10", 100))
        assertNull(ByteRange.parse("bytes=0-2,4-6", 100))
        assertNull(ByteRange.parse("bytes=-0", 100))
        assertNull(ByteRange.parse("bytes=-", 100))
        assertNull(ByteRange.parse(null, 0))
        assertNull(ByteRange.parse("bytes=999999999999999999999999-", 100))
    }
    @Test fun autoplayNeverSelectsTheWrongEpisodeOrASeasonPack() {
        assertTrue(ReleaseMatcher.matches("The.Traitors.Canada.S04E10.1080p.WEB-DL", "The Traitors Canada", 4, 10, "2023"))
        assertTrue(ReleaseMatcher.matches("The Traitors Canada 4x10 720p", "The Traitors Canada", 4, 10, "2023"))
        assertFalse(ReleaseMatcher.matches("The Traitors Canada S04E11 1080p", "The Traitors Canada", 4, 10, "2023"))
        assertFalse(ReleaseMatcher.matches("The Traitors Canada S04E100 1080p", "The Traitors Canada", 4, 10, "2023"))
        assertFalse(ReleaseMatcher.matches("The Traitors Canada S04 complete", "The Traitors Canada", 4, 10, "2023"))
        assertFalse(ReleaseMatcher.matches("The Traitors Canada S04E10-E12 1080p", "The Traitors Canada", 4, 10, "2023"))
        assertFalse(ReleaseMatcher.matches("The Traitors S04E10 1080p", "The Traitors Canada", 4, 10, "2023"))
    }
    @Test fun streamingPrefersSourcesThatCanKeepUpOverSparselySeededHugeFiles() {
        assertTrue(ReleaseMatcher.score("Show 720p WEB-DL", 50, 1080, 500_000_000, 45) > ReleaseMatcher.score("Show 1080p WEB-DL", 5, 1080, 3_800_000_000, 45))
        assertTrue(ReleaseMatcher.score("Show 1080p WEB-DL", 50, 1080, 900_000_000, 45) > ReleaseMatcher.score("Show 720p WEB-DL", 50, 1080, 500_000_000, 45))
    }
    @Test fun moviesRejectRemakesAndPreferHealthyFullHdSources() {
        assertTrue(ReleaseMatcher.matches("Dune.2021.1080p.WEB-DL", "Dune", 0, 0, "2021"))
        assertFalse(ReleaseMatcher.matches("Dune.1984.1080p.BluRay", "Dune", 0, 0, "2021"))
        assertFalse(ReleaseMatcher.matches("Dune Prophecy S01 2024", "Dune", 0, 0, "2024"))
        assertTrue(ReleaseMatcher.score("Dune 1080p WEB-DL", 50, 1080) > ReleaseMatcher.score("Dune 2160p", 200, 1080))
        assertTrue(ReleaseMatcher.score("Dune 720p", 20, 1080) > ReleaseMatcher.score("Dune 1080p CAM", 100, 1080))
        assertTrue(ReleaseMatcher.score("Dune 720p", 1, 1080) > ReleaseMatcher.score("Dune 1080p", 0, 1080))
    }
}
