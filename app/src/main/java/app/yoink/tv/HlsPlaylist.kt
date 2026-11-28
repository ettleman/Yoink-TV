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
            require(lines.none { it.startsWith("#EXT-X-MEDIA:") && Regex("TYPE=(?:AUDIO|VIDEO)(?:,|$)").containsMatchIn(it) && it.contains("URI=") }) { "Separate channel tracks are unsupported" }
            data class Variant(val url: String, val height: Int, val bandwidth: Long)
            val variants = lines.mapIndexedNotNull { index, line ->
                if (!line.startsWith("#EXT-X-STREAM-INF:")) null else {
                    val next = lines.drop(index+1).firstOrNull { it.isNotEmpty() && !it.startsWith('#') } ?: return@mapIndexedNotNull null
                    val height = Regex("RESOLUTION=[0-9]+x([0-9]+)").find(line)?.groupValues?.get(1)?.toIntOrNull() ?: 0
                    val bandwidth = Regex("(?:^|[:,])BANDWIDTH=([0-9]+)").find(line)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
                    Variant(resolve(next), height, bandwidth)
                }
            }
            if (variants.isNotEmpty()) {
                val bounded = variants.filter { it.height <= 1080 && it.bandwidth <= 6_000_000 }
                val selected = bounded.maxWithOrNull(compareBy<Variant> { it.height }.thenBy { it.bandwidth }) ?: variants.minBy { it.bandwidth }
                return HlsPlaylist(selected.url, emptyList(), 0.0, false)
            }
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
