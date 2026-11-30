package app.yoink.tv

import org.json.JSONObject

/** A bundled identity directory, never a claim that a channel carries a particular fixture. */
internal class SportsMetadata(body: String) {
    private val data = JSONObject(body)
    private val channels = data.getJSONArray("channels").objects().associateBy { it.getString("id").lowercase(java.util.Locale.ROOT) }
    private val aliases = buildMap<String, MutableSet<String>> {
        channels.forEach { (id, row) ->
            (listOf(row.getString("name")) + row.getJSONArray("aliases").let { a -> (0 until a.length()).map(a::getString) }).forEach {
                getOrPut(row.getString("country") + ":" + SportsIdentity.name(it)) { mutableSetOf() }.add(id)
            }
        }
        // Exact abbreviations used by the UK XMLTV listing. These remain country scoped.
        mapOf("SkySp PL" to "skysportspremierleague.uk", "SkySp Fball" to "skysportsfootball.uk",
            "SkySp MainEv" to "skysportsmainevent.uk", "SkySp Action" to "skysportsaction.uk",
            "SkySp Cricket" to "skysportscricket.uk", "SkySp Golf" to "skysportsgolf.uk",
            "SkySp F1" to "skysportsf1.uk", "SkySp Tennis" to "skysportstennis.uk",
            "SkySpMainEvHD" to "skysportsmainevent.uk", "SkySpActionHD" to "skysportsaction.uk",
            "SkySpPLHD" to "skysportspremierleague.uk", "SkySpFballHD" to "skysportsfootball.uk").forEach { (alias, id) ->
            getOrPut("GB:" + SportsIdentity.name(alias)) { mutableSetOf() }.add(id)
        }
    }
    fun resolve(name: String, country: String): String? = aliases["$country:${SportsIdentity.name(name)}"]?.singleOrNull()
    fun feedCountry(guideId: String): String {
        val canonical = SportsIdentity.guide(guideId); val requested = canonical.substringAfter('@', "")
        if (requested.isBlank()) return ""
        val row = channels[canonical.substringBefore('@')] ?: return ""
        return row.getJSONArray("feeds").objects().firstOrNull { it.optString("id").equals(requested, true) }?.optString("country").orEmpty().let(SportsIdentity::country)
    }
    fun languages(guideId: String, explicit: String): List<String> {
        if (explicit.isNotBlank()) return explicit.split(';', ',', '/').map(String::trim).filter(String::isNotBlank).map(::language).distinct()
        val canonical = SportsIdentity.guide(guideId)
        val row = channels[canonical.substringBefore('@')] ?: return emptyList()
        val feeds = row.getJSONArray("feeds").objects()
        val requested = canonical.substringAfter('@', "")
        // Unknown named feeds must not inherit a different feed's commentary language.
        val feed = feeds.firstOrNull { it.getString("id").equals(requested, true) }
            ?: if (requested.isBlank() || SportsIdentity.guide(guideId).indexOf('@') < 0) feeds.firstOrNull { it.optBoolean("main") } else null
        return feed?.getJSONArray("languages")?.let { a -> (0 until a.length()).map { language(a.getString(it)) }.distinct() }.orEmpty()
    }
    private fun language(code: String): String {
        val key = code.lowercase(java.util.Locale.ROOT)
        return data.getJSONObject("languages").optString(key).ifBlank {
            if (key.length == 2) java.util.Locale(key).getDisplayLanguage(java.util.Locale.UK).replaceFirstChar(Char::titlecase) else code
        }
    }
}
