package app.yoink.tv

/** Fixed disk limits, independent of the media file's full size. */
object StreamWindow {
    const val BANK_BYTES = 32L * 1024 * 1024
    const val PROBE_BYTES = 4L * 1024 * 1024
    const val DISK_BYTES = 4 * BANK_BYTES // Two windows, each with at most one oversized footer piece.
    const val MEMORY_BYTES = 16 * 1024 * 1024
    const val STARTUP_BYTES = 6L * 1024 * 1024
    fun pieces(request: Int, fileFirst: Int, fileLast: Int, pieceLength: Int, budget: Long = BANK_BYTES): IntRange {
        require(pieceLength in 1..BANK_BYTES.toInt()) { "This source uses unusually large pieces. Choose another source." }
        val count = maxOf(1, (budget / pieceLength).toInt())
        val first = request.coerceIn(fileFirst, fileLast)
        return first..minOf(fileLast, first + count - 1)
    }
}
