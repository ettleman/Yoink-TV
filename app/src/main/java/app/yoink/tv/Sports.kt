package app.yoink.tv

import android.util.Xml
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.io.IOException
import java.io.StringReader
import java.net.InetAddress
import java.net.URI
import java.security.MessageDigest
import java.time.*
import java.util.concurrent.*
import java.util.zip.GZIPInputStream

/** Schedules and public IPTV directories run on the television, with bounded caches and video probes. */
class Sports(
    private val app: YoinkApp,
    internal val apiRoot: String = "https://site.api.espn.com/apis/site/v2/sports/soccer",
    internal val sources: List<Source> = DEFAULT_SOURCES,
    private val clock: () -> Long = System::currentTimeMillis,
    private val allowTestLocal: Boolean = false
) {
    data class Source(val name: String, val url: String, val guide: String = "", val fallbackAsset: String = "")
    data class Channel(val id: String, val guideId: String, val name: String, val url: String, val logo: String, val source: String, val local: Boolean = false, val agent: String = "", val referrer: String = "", val country: String = "")
    data class Programme(val channel: String, val title: String, val start: Long, val stop: Long)
    private data class Directory(val channels: List<Channel>, val programmes: List<Programme>, val updated: Long, val errors: List<String>)
    private val client = OkHttpClient.Builder().connectTimeout(5, TimeUnit.SECONDS).readTimeout(8, TimeUnit.SECONDS).callTimeout(12, TimeUnit.SECONDS).build()
    private val probes = client.newBuilder().readTimeout(4, TimeUnit.SECONDS).callTimeout(6, TimeUnit.SECONDS).followRedirects(false).followSslRedirects(false).build()
    private val workers = Executors.newFixedThreadPool(6)
    private val directoryWorkers = Executors.newFixedThreadPool(3)
    private val probeWorkers = Executors.newFixedThreadPool(3)
    private val cache = ConcurrentHashMap<String, Pair<Long, JSONObject>>()
    private val events = ConcurrentHashMap<String, JSONObject>()
    private val hlsTs = ConcurrentHashMap.newKeySet<String>()
    private val failures = ConcurrentHashMap<String, String>()
    private val healthy = ConcurrentHashMap<String, Pair<Long, Boolean>>()
    private val files = File(app.cacheDir, "Sports/${id(apiRoot)}").also { it.mkdirs() }
    @Volatile private var directory: Directory? = null
    private val directoryLock = Any()
    companion object {
        val LEAGUES = linkedMapOf(
            "eng.1" to "Premier League", "eng.2" to "Championship", "eng.3" to "League One", "eng.4" to "League Two", "eng.5" to "National League",
            "sco.1" to "Scottish Premiership", "sco.2" to "Scottish Championship", "sco.3" to "Scottish League One", "sco.4" to "Scottish League Two",
            "wal.1" to "Cymru Premier", "nir.1" to "Northern Irish Premiership", "eng.w.1" to "Women's Super League",
            "esp.1" to "La Liga", "ger.1" to "Bundesliga", "ita.1" to "Serie A", "fra.1" to "Ligue 1")
        val DEFAULT_SOURCES = listOf(
            Source("Yoink checked alternatives", "https://raw.githubusercontent.com/ettleman/Yoink-TV/main/channels/football.m3u", fallbackAsset = "sports-football.m3u"),
            Source("Community sports", "https://iptv-org.github.io/iptv/categories/sports.m3u"),
            Source("Public channel directory", "https://nexonic-technologies.github.io/nexonic-iptv/playlists/categories/sports.m3u"),
            Source("Programme guide channels", "https://raw.githubusercontent.com/SPxMM3R1/lista-m3u/main/m3u.m3u", "https://raw.githubusercontent.com/SPxMM3R1/lista-m3u/main/epg.xml"))
        private val sportsName = Regex("(?i)sport|espn|dazn|bein|setanta|arena|eurosport|premier|sky|tnt|nbc|usa network|bbc|itv|universo|peacock|football|futbol|futebol|soccer|canal|ziggo|eleven|fifa|golazo|red.?bull|uefa")
        fun id(value: String) = MessageDigest.getInstance("SHA-256").digest(value.toByteArray()).take(12).joinToString("") { "%02x".format(it) }
    }
    private fun text(url: String, max: Int = 8 * 1024 * 1024): String {
        client.newCall(Request.Builder().url(url).header("User-Agent", "YoinkTV/0.7.1").build()).execute().use { r ->
            check(r.isSuccessful) { "Source returned ${r.code}" }
            val body = r.body ?: error("Empty source")
            require(body.contentLength() <= max) { "Source is too large" }
            val raw = body.byteStream(); val input = if (url.substringBefore('?').endsWith(".gz")) GZIPInputStream(raw) else raw
            input.use { stream ->
                val out = java.io.ByteArrayOutputStream(); val b = ByteArray(16384)
                while (out.size() <= max) { val n = stream.read(b); if (n < 0) break; out.write(b, 0, n) }
                require(out.size() <= max) { "Source is too large" }; return out.toString("UTF-8")
            }
        }
    }
    private fun data(path: String, ttl: Long = 90_000): JSONObject {
        val now = clock(); cache[path]?.let { if (now - it.first < ttl) return JSONObject(it.second.toString()) }
        val file = File(files, id(path) + ".json")
        try {
            val result = JSONObject(text("$apiRoot/$path", 3 * 1024 * 1024))
            cache[path] = now to result
            file.writeText(json("saved" to now, "data" to result).toString())
            trimFiles()
            return JSONObject(result.toString())
        } catch (e: Exception) {
            val saved = runCatching { JSONObject(file.readText()) }.getOrNull()
            if (saved != null && now - saved.optLong("saved") < 24 * 60 * 60_000) return saved.getJSONObject("data").put("cached", true)
            throw e
        }
    }
    private fun trimFiles() {
        var used = 0L
        files.listFiles()?.sortedByDescending { it.lastModified() }?.forEachIndexed { i, file -> used += file.length(); if (i >= 55 || used > 12 * 1024 * 1024) file.delete() }
    }
    private fun league(args: JSONObject) = args.optString("league", app.store.objectAt("sportsPreferences").optString("league", "eng.1")).takeIf { it in LEAGUES } ?: "eng.1"
    fun teams(league: String = "eng.1"): JSONArray {
        require(league in LEAGUES)
        val d = data("$league/teams?limit=100", 6 * 60 * 60_000)
        val teams = d.getJSONArray("sports").getJSONObject(0).getJSONArray("leagues").getJSONObject(0).getJSONArray("teams").objects()
        return JSONArray(teams.map { teamJson(it.getJSONObject("team")).put("league", league) }.sortedBy { it.optString("name") })
    }
    fun teamDirectory(args: JSONObject): JSONObject {
        val selected = args.optString("league").takeIf { it in LEAGUES }
        val leagues = if (selected != null) listOf(selected) else LEAGUES.keys.toList()
        val tasks = leagues.map { code -> workers.submit(Callable { teams(code).objects() }) }
        val rows = mutableListOf<JSONObject>(); val errors = mutableListOf<String>()
        tasks.forEachIndexed { index, f -> runCatching { rows += f.get(18, TimeUnit.SECONDS) }.onFailure { f.cancel(true); errors += LEAGUES[leagues[index]].orEmpty() } }
        val q = SportsMatch.normal(args.optString("query"))
        return json("teams" to JSONArray(rows.distinctBy { it.optString("id") }.filter { q.isBlank() || SportsMatch.normal(it.optString("name")).contains(q) }.sortedBy { it.optString("name") }), "unavailable" to JSONArray(errors))
    }
    private fun teamJson(t: JSONObject) = json("id" to t.optString("id"), "name" to t.optString("displayName"), "short" to t.optString("shortDisplayName"), "abbreviation" to t.optString("abbreviation"), "logo" to t.optString("logo").ifBlank { t.optJSONArray("logos")?.optJSONObject(0)?.optString("href").orEmpty() })
    internal fun parseEvents(d: JSONObject): List<JSONObject> {
        val league = d.optJSONArray("leagues")?.optJSONObject(0)
        return d.optJSONArray("events")?.objects().orEmpty().mapNotNull { e ->
            val c = e.optJSONArray("competitions")?.optJSONObject(0) ?: return@mapNotNull null
            val competitors = c.optJSONArray("competitors")?.objects().orEmpty()
            val home = competitors.firstOrNull { it.optString("homeAway") == "home" } ?: return@mapNotNull null
            val away = competitors.firstOrNull { it.optString("homeAway") == "away" } ?: return@mapNotNull null
            val status = c.optJSONObject("status") ?: e.optJSONObject("status") ?: JSONObject()
            val type = status.optJSONObject("type") ?: JSONObject()
            val homeTeam = home.optJSONObject("team") ?: return@mapNotNull null
            val awayTeam = away.optJSONObject("team") ?: return@mapNotNull null
            val whenMs = SportsMatch.eventTime(e.optString("date", c.optString("date")))
            if (whenMs == 0L || !e.optString("id").matches(Regex("[0-9]+"))) return@mapNotNull null
            fun score(row: JSONObject): String = row.optJSONObject("score")?.optString("displayValue") ?: row.optString("score", "0")
            val broadcasts = c.optJSONArray("geoBroadcasts")?.objects()?.map { b -> json("name" to b.optJSONObject("media")?.optString("shortName"), "region" to b.optString("region"), "language" to b.optString("lang")) }.orEmpty()
            json("id" to e.getString("id"), "date" to e.optString("date", c.optString("date")), "start" to whenMs, "name" to e.optString("name"),
                "home" to teamJson(homeTeam), "away" to teamJson(awayTeam),
                "homeScore" to score(home), "awayScore" to score(away), "state" to type.optString("state", "pre"),
                "timeConfirmed" to c.optBoolean("timeValid", true), "status" to type.optString("shortDetail", type.optString("description")), "clock" to status.optString("displayClock"),
                "competition" to (e.optJSONObject("league") ?: league)?.optString("name", "Football"),
                "competitionId" to (e.optJSONObject("league") ?: league)?.optString("slug", "eng.1"), "broadcasts" to JSONArray(broadcasts), "stale" to d.optBoolean("cached"))
        }
    }
    fun board(args: JSONObject): JSONObject {
        val team = args.optString("team"); val view = args.optString("view", "today").takeIf { it in listOf("today", "live", "upcoming") } ?: "today"
        val code = league(args); val clubs = teams(code); require(team.isBlank() || clubs.objects().any { it.getString("id") == team }) { "Choose a team from this league." }
        val zone = runCatching { ZoneId.of(args.optString("zone", ZoneId.systemDefault().id)) }.getOrDefault(ZoneId.systemDefault())
        val today = Instant.ofEpochMilli(clock()).atZone(zone).toLocalDate()
        val problems = mutableListOf<String>(); val all = mutableListOf<JSONObject>()
        val paths = if (team.isNotBlank()) listOf("all/teams/$team/schedule?fixture=true", "all/teams/$team/schedule?fixture=false")
            else (0 until if (view == "upcoming") 7 else 1).map { "$code/scoreboard?dates=${today.plusDays(it.toLong()).toString().replace("-", "")}&limit=200" }
        val tasks = paths.map { path -> workers.submit(Callable { data(path, if (view == "live" || path.contains("fixture=false")) 60_000 else 5 * 60_000) }) }
        tasks.forEach { f -> runCatching { all += parseEvents(f.get(15, TimeUnit.SECONDS)) }.onFailure { problems += "Some fixtures could not be updated."; f.cancel(true) } }
        val list = all.associateBy { it.getString("id") }.values.filter { e ->
            val day = Instant.ofEpochMilli(e.getLong("start")).atZone(zone).toLocalDate()
            when (view) { "live" -> e.getString("state") == "in"; "today" -> day == today; else -> e.getString("state") != "post" && e.getLong("start") >= clock() - 3 * 60 * 60_000 }
        }.sortedWith(compareBy<JSONObject> { if (it.optString("state") == "in") 0 else if (it.optString("state") == "post") 2 else 1 }.thenBy { it.getLong("start") }).take(120)
        list.forEach { events[it.getString("id")] = JSONObject(it.toString()) }
        // Warm the catalogue away from the navigation request; opening Sports stays responsive.
        if (directory == null || clock() - (directory?.updated ?: 0) > 15 * 60_000) workers.submit { runCatching { loadDirectory() } }
        val dir = directory
        val enriched = list.map { e -> JSONObject(e.toString()).put("matchedChannels", if (dir == null) 0 else matches(e, dir).size) }
        return json("league" to code, "leagues" to JSONArray(LEAGUES.map { json("id" to it.key, "name" to it.value) }), "teams" to clubs, "events" to JSONArray(enriched), "team" to team, "view" to view, "warnings" to JSONArray(problems.distinct()), "unavailable" to (all.isEmpty() && problems.isNotEmpty()), "updated" to clock(), "stale" to list.any { it.optBoolean("stale") }, "channelCount" to (dir?.channels?.size ?: 0), "guideReady" to (dir != null && dir.programmes.isNotEmpty()), "sourceErrors" to JSONArray(dir?.errors.orEmpty()), "preferences" to app.store.objectAt("sportsPreferences"))
    }
    fun preferences(args: JSONObject): JSONObject {
        val team = args.optString("team"); val code = league(args); require(team.isBlank() || teams(code).objects().any { it.getString("id") == team })
        val result = json("team" to team, "league" to code); app.store.put("sportsPreferences", result); return result
    }
    private fun attr(line: String, key: String) = Regex("(?:^|\\s)${Regex.escape(key)}=\"([^\"]*)\"").find(line)?.groupValues?.get(1).orEmpty()
    internal fun parsePlaylist(body: String, source: String, local: Boolean): List<Channel> {
        var meta = ""; var agent = ""; var referrer = ""; val channels = mutableListOf<Channel>()
        body.lineSequence().forEach { raw ->
            val line = raw.trim()
            when {
                line.startsWith("#EXTINF:") -> { meta = line; agent = ""; referrer = "" }
                line.startsWith("#EXTVLCOPT:http-user-agent=") -> agent = line.substringAfter('=')
                line.startsWith("#EXTVLCOPT:http-referrer=") -> referrer = line.substringAfter('=')
                line.startsWith("https://") || line.startsWith("http://") -> {
                    val name = meta.substringAfterLast(',', "Live channel").take(180)
                    val parts = line.split('|'); val url = parts[0]
                    parts.drop(1).forEach { option -> if (option.startsWith("User-Agent=", true)) agent = option.substringAfter('='); if (option.startsWith("Referer=", true)) referrer = option.substringAfter('=') }
                    if (sportsName.containsMatchIn(name) && safePublicEntry(url, local)) channels += Channel(id(url), attr(meta, "tvg-id"), name, url, attr(meta, "tvg-logo"), source, local, agent.take(300), referrer.take(1500), country(attr(meta, "tvg-country"), attr(meta, "tvg-id")))
                    meta = ""; agent = ""; referrer = ""
                }
            }
        }
        return channels.take(1200)
    }
    private fun safePublicEntry(url: String, local: Boolean): Boolean = runCatching {
        val u = URI(url); if (u.scheme !in listOf("http", "https") || u.host.isNullOrBlank()) return false
        if (!local && (u.userInfo != null || Regex("(?i)(?:username|password)=").containsMatchIn(u.rawQuery.orEmpty()) || Regex("/(?:live|movie|series)/[^/]+/[^/]+/").containsMatchIn(u.path))) return false
        true
    }.getOrDefault(false)
    internal fun parseGuide(body: String): List<Programme> {
        require(!body.contains("<!DOCTYPE", true) && !body.contains("<!ENTITY", true)) { "Guide contains unsupported declarations." }
        val parser = Xml.newPullParser(); parser.setInput(StringReader(body))
        val result = mutableListOf<Programme>(); var channel = ""; var start = 0L; var stop = 0L; var text = StringBuilder(); var field = ""
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT && result.size < 40_000) {
            if (event == XmlPullParser.START_TAG) {
                when (parser.name) {
                    "programme" -> { channel = parser.getAttributeValue(null, "channel").orEmpty(); start = SportsMatch.xmlTime(parser.getAttributeValue(null, "start").orEmpty()); stop = SportsMatch.xmlTime(parser.getAttributeValue(null, "stop").orEmpty()); text = StringBuilder() }
                    "title", "sub-title", "desc" -> field = parser.name
                }
            } else if (event == XmlPullParser.TEXT && field.isNotBlank() && text.length < 2500) text.append(' ').append(parser.text)
            else if (event == XmlPullParser.END_TAG) {
                if (parser.name in listOf("title", "sub-title", "desc")) field = ""
                if (parser.name == "programme" && start > 0 && stop > clock() - 6 * 60 * 60_000 && start < clock() + 14L * 24 * 60 * 60_000) result += Programme(channel, text.toString().take(2500), start, stop)
            }
            event = parser.next()
        }
        return result
    }
    internal fun close() { workers.shutdownNow(); directoryWorkers.shutdownNow(); probeWorkers.shutdownNow(); client.dispatcher.cancelAll(); probes.dispatcher.cancelAll() }
    fun invalidate() { directory = null }
    fun refresh(): JSONObject { synchronized(directoryLock) { directory = null; healthy.clear() }; loadDirectory(true); return json("ok" to true, "count" to directory?.channels?.size) }
    private fun loadDirectory(force: Boolean = false): Directory = synchronized(directoryLock) {
        directory?.let { if (!force && clock() - it.updated < 15 * 60_000) return it }
        val channels = mutableListOf<Channel>(); val programmes = mutableListOf<Programme>(); val errors = mutableListOf<String>()
        val configured = sources.filter { app.store.objectAt("sportsSources").optBoolean(id(it.url), true) }
        val tasks = configured.map { source -> directoryWorkers.submit(Callable {
            val localChannels = mutableListOf<Channel>(); val localProgrammes = mutableListOf<Programme>(); val localErrors = mutableListOf<String>()
            try {
                val file = File(files, "playlist-${id(source.url)}.m3u")
                val body = runCatching { text(source.url).also { file.writeText(it) } }.getOrElse { e -> if (file.isFile && clock() - file.lastModified() < 24 * 60 * 60_000) { localErrors += "${source.name}: using saved channels"; file.readText() } else if (source.fallbackAsset.isNotBlank()) app.assets.open(source.fallbackAsset).bufferedReader().use { it.readText() } else throw e }
                localChannels += parsePlaylist(body, source.name, false)
                val guide = source.guide.ifBlank { attr(body.lineSequence().firstOrNull().orEmpty(), "x-tvg-url").split(',').firstOrNull().orEmpty() }
                if (guide.startsWith("https://") || allowTestLocal && guide.startsWith("http://")) runCatching { validateUrl(guide, false); localProgrammes += parseGuide(text(guide, 10 * 1024 * 1024)) }.onFailure { localErrors += "${source.name}: programme guide unavailable" }
            } catch (_: Exception) { localErrors += "${source.name}: unavailable" }
            Triple(localChannels, localProgrammes, localErrors)
        }) }
        tasks.forEach { future ->
            runCatching { future.get(25, TimeUnit.SECONDS) }.onSuccess { (c, p, e) -> channels += c; programmes += p; errors += e }
                .onFailure { future.cancel(true); errors += "A channel source took too long." }
        }
        app.store.arrayAt("playlists").objects().forEach { playlist ->
            playlist.optJSONArray("channels")?.objects()?.forEach { c ->
                if (sportsName.containsMatchIn(c.optString("name")) && safePublicEntry(c.optString("url"), true)) channels += Channel(id(c.getString("url")), c.optString("guideId"), c.optString("name"), c.getString("url"), c.optString("logo"), playlist.optString("name", "Your playlist"), true, country = country(c.optString("country"), c.optString("guideId")))
            }
            val guide = playlist.optString("guide")
            if (guide.startsWith("https://") || guide.startsWith("http://")) runCatching { programmes += parseGuide(text(guide, 10 * 1024 * 1024)) }.onFailure { errors += "${playlist.optString("name")}: programme guide unavailable" }
        }
        val guideIds = channels.map { it.guideId.substringBefore('@').lowercase(java.util.Locale.ROOT) }.toSet()
        Directory(channels.distinctBy { it.id }, programmes.filter { it.channel.substringBefore('@').lowercase(java.util.Locale.ROOT) in guideIds }, clock(), errors).also { directory = it; trimFiles() }
    }
    private fun event(id: String): JSONObject {
        require(id.matches(Regex("[0-9]+")))
        events[id]?.let { return it }
        val d = data("all/summary?event=$id"); val h = d.getJSONObject("header")
        val e = parseEvents(json("events" to JSONArray(listOf(h)), "leagues" to JSONArray(listOf(h.optJSONObject("league") ?: JSONObject())))).firstOrNull() ?: error("Refresh Sports and choose this match again.")
        events[id] = e; return e
    }
    private fun matches(event: JSONObject, dir: Directory): List<Channel> {
        val home = event.getJSONObject("home"); val away = event.getJSONObject("away")
        val hn = SportsMatch.names(home.getString("name")); val an = SportsMatch.names(away.getString("name"))
        fun guideKey(id: String) = id.substringBefore('@').lowercase(java.util.Locale.ROOT)
        val gids = dir.programmes.filter { SportsMatch.programmeMatches(it.title, hn, an, event.getLong("start"), it.start, it.stop) }.map { guideKey(it.channel) }.toSet()
        return dir.channels.filter { it.guideId.isNotBlank() && guideKey(it.guideId) in gids }.sortedByDescending { c -> (if (healthy[c.id]?.second == true) 100 else 0) + if (Regex("(?i)\\.(uk|us)(@|$)").containsMatchIn(c.guideId)) 10 else 0 }
    }
    private fun country(value: String, guide: String): String {
        val code = value.split(';', ',', ' ').firstOrNull().orEmpty().ifBlank { guide.substringBefore('@').substringAfterLast('.', "") }.uppercase(java.util.Locale.ROOT)
        return (if (code == "UK") "GB" else code).takeIf { it.length == 2 && it.all(Char::isLetter) }.orEmpty()
    }
    private fun countryName(code: String) = if (code.isBlank()) "Country unknown" else java.util.Locale("", code).getDisplayCountry(java.util.Locale.UK)
    private fun channelKey(c: Channel): String = c.country + ":" + c.guideId.substringBefore('@').lowercase(java.util.Locale.ROOT).ifBlank {
        SportsMatch.normal(c.name).replace(Regex("\\b(?:2160p|1080p|720p|576p|480p|uhd|fhd|hd|sd|hevc|h264)\\b"), "").trim()
    }
    private fun channelJson(c: Channel, matched: Boolean = false) = json("id" to c.id, "name" to c.name, "logo" to c.logo, "source" to c.source, "guideId" to c.guideId, "country" to c.country, "countryName" to countryName(c.country), "matched" to matched, "checked" to healthy[c.id]?.first, "working" to healthy[c.id]?.second, "error" to failures[c.id])
    fun channels(args: JSONObject): JSONObject {
        val dir = loadDirectory(); val e = args.optString("event").takeIf { it.isNotBlank() }?.let(::event)
        val matched = if (e == null) emptyList() else matches(e, dir)
        val matchedIds = matched.map { it.id }.toSet(); val search = SportsMatch.normal(args.optString("query"))
        val groups = dir.channels.groupBy(::channelKey).values.map { variants ->
            val c = variants.firstOrNull { healthy[it.id]?.second == true && it.id in matchedIds } ?: variants.firstOrNull { healthy[it.id]?.second == true } ?: variants.firstOrNull { it.id in matchedIds } ?: variants.first()
            channelJson(c, variants.any { it.id in matchedIds }).put("streams", variants.size).put("variants", JSONArray(variants.map { it.id }))
        }.filter { search.isBlank() || SportsMatch.normal(it.optString("name") + " " + it.optString("countryName")).contains(search) }
            .sortedWith(compareByDescending<JSONObject> { it.optBoolean("matched") }.thenBy { if(it.optString("country") == "GB") "" else it.optString("countryName") }.thenBy { it.optString("name") })
        return json("event" to e, "channels" to JSONArray(groups), "matched" to groups.count { it.optBoolean("matched") }, "count" to groups.size, "streamCount" to dir.channels.size, "updated" to dir.updated, "errors" to JSONArray(dir.errors), "guides" to dir.programmes.size)
    }
    private fun validateUrl(url: String, local: Boolean) {
        val u = URI(url); require(u.scheme in listOf("http", "https") && !u.host.isNullOrBlank()) { "Unsupported channel address" }
        if (!local && !allowTestLocal) require(InetAddress.getAllByName(u.host).none { it.isLoopbackAddress || it.isSiteLocalAddress || it.isLinkLocalAddress || it.isAnyLocalAddress || it.isMulticastAddress }) { "This public channel points to a private address." }
    }
    private fun bytes(url: String, c: Channel, count: Int, cancelled: () -> Boolean): Pair<String, ByteArray> {
        var target = url
        repeat(4) {
            check(!cancelled()) { "Playback cancelled" }; validateUrl(target, c.local)
            val b = Request.Builder().url(target).header("User-Agent", c.agent.ifBlank { "Mozilla/5.0" }).header("Range", "bytes=0-${count - 1}")
            if (c.referrer.startsWith("https://") || c.referrer.startsWith("http://")) b.header("Referer", c.referrer)
            probes.newCall(b.build()).execute().use { r ->
                if (r.code in 300..399) { target = URI(target).resolve(r.header("Location") ?: error("Missing channel redirect")).toString() }
                else {
                    check(r.isSuccessful) { when(r.code) { 401,403 -> "The feed denied access (HTTP ${r.code})."; 404,410 -> "The feed is offline (HTTP ${r.code})."; else -> "The feed returned HTTP ${r.code}." } }; val input = r.body?.byteStream() ?: error("Empty channel")
                    val out = java.io.ByteArrayOutputStream(); val buffer = ByteArray(minOf(16384, count))
                    while (out.size() < count) { check(!cancelled()); val n = input.read(buffer, 0, minOf(buffer.size, count - out.size())); if (n < 0) break; out.write(buffer, 0, n) }
                    return target to out.toByteArray()
                }
            }
        }
        error("Too many channel redirects")
    }
    internal fun checkChannel(c: Channel, cancelled: () -> Boolean = { false }): Boolean {
        try {
            var target = c.url; var hls = false
            repeat(4) {
                val (base, data) = bytes(target, c, 64 * 1024, cancelled)
                val text = data.toString(Charsets.UTF_8).trimStart('\uFEFF', ' ', '\n', '\r')
                if (text.startsWith("#EXTM3U")) {
                    hls = true
                    val playlist = HlsPlaylist.parse(base, text)
                    target = playlist.variant ?: playlist.segments.first().url
                } else {
                    val ts = data.size > 376 && (0 until minOf(188, data.size - 376)).any { i -> data[i] == 0x47.toByte() && data[i + 188] == 0x47.toByte() && data[i + 376] == 0x47.toByte() }
                    val mp4 = data.take(256).toByteArray().toString(Charsets.ISO_8859_1).let { it.contains("ftyp") || it.contains("styp") || it.contains("moof") }
                    val good = ts || (!hls && mp4)
                    if (!good) error(if (text.startsWith("<") || text.contains("<!doctype", true)) "The feed returned a webpage instead of video." else "The feed did not return supported video.")
                    failures.remove(c.id)
                    if (good && hls && ts) hlsTs.add(c.id) else hlsTs.remove(c.id)
                    healthy[c.id] = clock() to good; return good
                }
            }
        } catch (error: Exception) {
            if (cancelled() || Thread.currentThread().isInterrupted) return false
            failures[c.id] = error.message?.take(180) ?: "The feed could not be reached."
        }
        healthy[c.id] = clock() to false; return false
    }
    internal fun relay(url: String, agent: String, referrer: String): HlsRelay {
        val c = directory?.channels?.firstOrNull { it.url == url } ?: error("Channel is no longer available")
        return HlsRelay(url, agent, referrer) { validateUrl(it, c.local) }
    }
    fun prepare(args: JSONObject, cancelled: () -> Boolean = { false }): JSONObject {
        val dir = loadDirectory(); val eventId = args.optString("event"); val e = if (eventId.isNotBlank()) event(eventId) else null
        val explicit = args.optString("channel")
        val excluded = args.optJSONArray("exclude")?.let { a -> (0 until a.length()).map { a.optString(it) }.toSet() }.orEmpty()
        if (explicit.isBlank() && e != null) {
            require(e.optString("state") != "post" && (e.optBoolean("timeConfirmed", true) || e.optString("state") == "in") && clock() in (e.getLong("start") - 30 * 60_000)..(e.getLong("start") + 4 * 60 * 60_000)) { "This match is not live yet. You can view its channel listings now." }
        }
        val chosen = dir.channels.firstOrNull { it.id == explicit }
        val candidates = if (explicit.isNotBlank()) chosen?.let { selected -> dir.channels.filter { channelKey(it) == channelKey(selected) } }.orEmpty() else if (e != null) matches(e, dir) else emptyList()
        val usable = candidates.filter { it.id !in excluded && (explicit.isNotBlank() || !(healthy[it.id]?.let { h -> !h.second && clock() - h.first < 60_000 } ?: false)) }
        require(usable.isNotEmpty()) { if (explicit.isNotBlank()) "This channel is no longer available. Refresh channels." else "No channel guide confirms this match yet. Browse channels to check alternatives." }
        val completion = ExecutorCompletionService<Channel?>(probeWorkers)
        val futures = usable.take(12).map { c -> completion.submit(Callable { if (!cancelled() && checkChannel(c, cancelled)) c else null }) }
        try {
            val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(18)
            var completed = 0
            while (completed < futures.size && System.nanoTime() < end) {
                check(!cancelled()) { "Playback cancelled" }; val left = end - System.nanoTime(); if (left <= 0) break
                val c = completion.poll(minOf(left, TimeUnit.MILLISECONDS.toNanos(200)), TimeUnit.NANOSECONDS)
                if (c == null) continue
                completed++
                val winner = c.get()
                if (winner != null) return json("url" to winner.url, "channel" to channelJson(winner, explicit.isBlank()), "event" to e,
                    "name" to (if (explicit.isNotBlank() && e != null && (clock() < e.getLong("start") || e.optString("state") == "post")) "${winner.name} · Channel preview" else e?.let { "${it.getJSONObject("home").getString("short")} v ${it.getJSONObject("away").getString("short")} · ${winner.name}" } ?: winner.name),
                    "relay" to (winner.id in hlsTs), "agent" to winner.agent, "referrer" to winner.referrer, "automatic" to explicit.isBlank())
            }
            error(if (explicit.isNotBlank()) "${chosen?.name ?: "This channel"}: ${failures[chosen?.id] ?: "No working feed is available right now."} Try Refresh channels or another channel." else "No working channel currently confirms this match. Open match channels to check alternatives.")
        } finally { futures.forEach { if (!it.isDone) it.cancel(true) } }
    }
}
