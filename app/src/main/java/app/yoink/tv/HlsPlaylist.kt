package app.yoink.tv

import java.net.URI

internal data class HlsPlaylist(val variant: String?, val segments: List<Segment>, val target: Double, val ended: Boolean) {
    data class Segment(val sequence: Long, val url: String)
    companion object {
        fun parse(base: String, text: String): HlsPlaylist {
            val lines = text.trimStart('\uFEFF').lines().map(String::trim)
            require(lines.firstOrNull() == "#EXTM3U") { "Not an HLS playlist" }
            require(lines.none { it.startsWith("#EXT-X-KEY:") && !it.contains("METHOD=NONE") }) { "Protected channel" }
            fun resolve(value: String): String = URI(base).resolve(value).toString().also { require(URI(it).scheme in listOf("http", "https")) }
            require(lines.none { it.startsWith("#EXT-X-MEDIA:") && it.contains("URI=") }) { "Separate channel tracks are unsupported" }
            val variant = lines.indexOfFirst { it.startsWith("#EXT-X-STREAM-INF:") }
            if (variant >= 0) return HlsPlaylist(resolve(lines.drop(variant + 1).first { it.isNotEmpty() && !it.startsWith('#') }), emptyList(), 0.0, false)
            val target = lines.firstOrNull { it.startsWith("#EXT-X-TARGETDURATION:") }?.substringAfter(':')?.toDoubleOrNull() ?: error("Missing segment duration")
            require(target.isFinite() && target > 0 && target <= 120) { "Invalid segment duration" }
            require(lines.none { it.startsWith("#EXT-X-MAP:") || it.startsWith("#EXT-X-BYTERANGE:") }) { "Channel format needs a different player" }
            var sequence = lines.firstOrNull { it.startsWith("#EXT-X-MEDIA-SEQUENCE:") }?.substringAfter(':')?.toLongOrNull() ?: 0L
            require(sequence >= 0)
            var duration: Double? = null; val segments = mutableListOf<Segment>()
            for (line in lines) {
                if (line.startsWith("#EXTINF:")) { duration = line.substringAfter(':').substringBefore(',').toDoubleOrNull(); require(duration != null && duration.isFinite() && duration > 0 && duration <= 120) }
                else if (line.isNotEmpty() && !line.startsWith('#')) { require(duration != null) { "Missing segment timing" }; segments += Segment(sequence++, resolve(line)); duration = null }
            }
            require(segments.isNotEmpty()) { "Empty channel playlist" }
            return HlsPlaylist(null, segments.takeLast(200), target, "#EXT-X-ENDLIST" in lines)
        }
    }
}
