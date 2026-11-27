package app.yoink.tv

/** Only this many verified torrent bytes may be selected for temporary disk storage. */
object StreamWindow {
    const val DISK_BYTES = 32L * 1024 * 1024
    const val MEMORY_BYTES = 8 * 1024 * 1024
    fun pieces(request: Int, fileFirst: Int, fileLast: Int, pieceLength: Int): IntRange {
        require(pieceLength in 1..DISK_BYTES.toInt()) { "This source uses unusually large pieces. Choose another source." }
        val count = maxOf(1, (DISK_BYTES / pieceLength).toInt())
        val first = request.coerceIn(fileFirst, fileLast)
        return first..minOf(fileLast, first + count - 1)
    }
}
