package app.yoink.tv

import org.junit.Assert.*
import org.junit.Test

class StreamWindowTest {
    @Test fun aMultiGigabyteFilmNeverSelectsMoreThanTheBufferBudget() {
        for (pieceLength in listOf(16_384, 262_144, 1_048_576, 4_194_304, 16_777_216)) {
            val last = (8L * 1024 * 1024 * 1024 / pieceLength - 1).toInt()
            for (position in listOf(0, 30, last / 2, last - 2, last)) {
                val range = StreamWindow.pieces(position, 0, last, pieceLength)
                assertTrue(range.first >= 0 && range.last <= last)
                assertTrue(position in range)
                assertTrue(range.count().toLong() * pieceLength <= StreamWindow.BANK_BYTES)
            }
        }
    }
    @Test fun pieceBoundariesDoNotIncludeAdjacentEpisodes() {
        assertEquals(100..107, StreamWindow.pieces(100, 100, 107, 1_048_576))
        assertEquals(107..107, StreamWindow.pieces(107, 100, 107, 1_048_576))
    }
    @Test(expected = IllegalArgumentException::class)
    fun oversizedPiecesCannotCreateAnUnboundedBuffer() { StreamWindow.pieces(0, 0, 20, 64 * 1024 * 1024) }
}
