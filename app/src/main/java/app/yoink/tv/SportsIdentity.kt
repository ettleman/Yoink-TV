package app.yoink.tv

/** Quality alternatives share a programme; regional and language feeds do not. */
internal object SportsIdentity {
    private val quality = Regex("(?i)^(?:SD|HD|FHD|UHD|4K|[0-9]{3,4}[pi])$")
    fun guide(value: String): String {
        val base = value.substringBefore('@').lowercase(java.util.Locale.ROOT)
        val feed = value.substringAfter('@', "")
        val key = if (feed.isBlank() || quality.matches(feed) || feed.lowercase(java.util.Locale.ROOT) in setOf("tvvoo", "direct181")) base else "$base@${feed.lowercase(java.util.Locale.ROOT)}"
        return when (key) {
            "espn.co" -> "espnlatinamerica.us@colombia"
            "espn2.co" -> "espn2latinamerica.us@colombia"
            else -> key
        }
    }
    fun name(value: String) = SportsMatch.normal(value.replace(Regex("\\[[^]]*]"), ""))
        .replace(Regex("\\b(?:2160p|1080p|720p|576p|480p|uhd|fhd|hd|sd|hevc|h264)\\b"), "")
        .trim().replace(Regex("\\s+"), " ")
    fun country(value: String) = value.uppercase(java.util.Locale.ROOT).let { if (it == "UK") "GB" else it }
    fun isLinearListing(name: String, region: String): Boolean = country(region).length == 2 && !name.contains('+') &&
        SportsIdentity.name(name) !in setOf("paramount plus", "peacock", "dazn", "espn plus", "sky sports", "sky go", "now", "discovery plus", "fubo", "viaplay")
}
