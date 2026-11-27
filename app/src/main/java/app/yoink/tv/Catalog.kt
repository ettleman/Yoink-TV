package app.yoink.tv

import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import java.net.URLEncoder
import java.time.Instant
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class Catalog(private val store: Store) {
    val http = OkHttpClient.Builder().connectTimeout(12, TimeUnit.SECONDS).readTimeout(22, TimeUnit.SECONDS).callTimeout(30, TimeUnit.SECONDS).build()
    private val workers = Executors.newFixedThreadPool(5)
    private val sourceWorkers = Executors.newFixedThreadPool(8)
    private val cache = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, JSONObject>>()
    fun text(url: String): String {
        require(url.startsWith("https://") || url.startsWith("http://")) { "Enter an HTTP or HTTPS address." }
        return http.newCall(Request.Builder().url(url).header("User-Agent", "YoinkTV/0.1").build()).execute().use {
            check(it.isSuccessful) { "Source returned HTTP ${it.code}. Try another source." }
            val body = it.body ?: error("Empty response")
            require(body.contentLength() <= 12_000_000) { "Response is too large." }
            body.byteStream().use { stream ->
                val output = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(16_384)
                while (output.size() <= 12_000_000) {
                    val count = stream.read(buffer)
                    if (count < 0) break
                    output.write(buffer, 0, count)
                }
                val bytes = output.toByteArray()
                require(bytes.size <= 12_000_000) { "Response is too large." }
                String(bytes)
            }
        }
    }
    private fun data(path: String): JSONObject {
        cache[path]?.let { if (System.currentTimeMillis() - it.first < 15 * 60_000) return JSONObject(it.second.toString()) }
        val result = JSONObject(text("https://v3-cinemeta.strem.io/$path.json"))
        cache[path] = System.currentTimeMillis() to result
        return result
    }
    fun browse(args: JSONObject): JSONObject {
        val type = if (args.optString("type") == "series") "series" else "movie"
        val query = args.optString("query").trim().take(200)
        val genre = args.optString("genre")
        val year = args.optInt("year")
        val order = args.optString("order")
        val id = if (year > 1900) "year" else if (order == "rating") "imdbRating" else "top"
        val extras = mutableListOf<String>()
        if (query.isNotEmpty()) extras += "search=${enc(query)}"
        if (year > 1900) extras += "genre=$year" else if (genre.isNotEmpty()) extras += "genre=${enc(genre)}"
        val skip = args.optInt("skip").coerceIn(0, 1000)
        if (skip > 0) extras += "skip=$skip"
        var items = data("catalog/$type/$id" + if (extras.isEmpty()) "" else "/${extras.joinToString("&")}").optJSONArray("metas")?.objects() ?: emptyList()
        items = items.filter { it.optString("id").matches(Regex("tt[0-9]+")) }
        if (genre.isNotEmpty() && year > 1900) items = items.filter { it.optJSONArray("genres")?.toString()?.contains(genre, true) == true }
        items = when (order) { "title" -> items.sortedBy { it.optString("name") }; "newest" -> items.sortedByDescending { it.optString("releaseInfo") }; else -> items }
        return json("items" to JSONArray(items.take(60)))
    }
    fun search(args: JSONObject): JSONObject {
        val types = args.optString("type").takeIf { it in listOf("movie", "series") }?.let { listOf(it) } ?: listOf("movie", "series")
        val tasks = types.map { type -> workers.submit(Callable { runCatching { browse(JSONObject(args.toString()).put("type", type)).getJSONArray("items").objects() }.getOrElse { emptyList() } }) }
        val items = tasks.flatMap { it.get(35, TimeUnit.SECONDS) }.distinctBy { it.optString("id") }
        return json("items" to JSONArray(items))
    }
    fun detail(args: JSONObject): JSONObject {
        val id = args.getString("id")
        require(id.matches(Regex("tt[0-9]+"))) { "Invalid title." }
        val type = if (args.optString("type") == "series") "series" else "movie"
        return data("meta/$type/$id").getJSONObject("meta")
    }
    fun sources(args: JSONObject): JSONObject {
        val meta = args.optJSONObject("meta") ?: args
        val title = meta.optString("name").trim()
        val season = args.optInt("season")
        val episode = args.optInt("episode")
        val query = args.optString("query").ifBlank {
            title + if (season > 0 && episode > 0) " S%02dE%02d".format(season, episode) else " " + meta.optString("releaseInfo").take(4)
        }.trim().take(200)
        require(query.isNotEmpty()) { "Enter a title to find sources." }
        val settings = store.settings()
        val cacheKey = "sources:$query:${settings}:${args.optInt("quality", settings.optInt("quality", 1080))}"
        if (!args.optBoolean("refresh")) cache[cacheKey]?.let { if (System.currentTimeMillis() - it.first < 90_000) return JSONObject(it.second.toString()) }
        val providers = listOf("pirateBay", "yts", "x1337", "kickass").filter { settings.optBoolean("${it}Enabled", true) }
        val completed = java.util.concurrent.ExecutorCompletionService<Pair<JSONObject, List<JSONObject>>>(sourceWorkers)
        providers.forEach { provider -> completed.submit(Callable {
            try {
                val results = provider(provider, query)
                Pair(json("name" to providerName(provider), "count" to results.size), results)
            } catch (e: Exception) { Pair(json("name" to providerName(provider), "count" to 0, "error" to (e.message ?: "Unavailable")), emptyList()) }
        }) }
        val responses = mutableListOf<Pair<JSONObject, List<JSONObject>>>()
        fun matching(row: JSONObject) = title.isBlank() || ReleaseMatcher.matches(row.optString("name"), title, season, episode, meta.optString("releaseInfo").take(4))
        fun result(complete: Boolean): JSONObject {
            val maxHeight = args.optInt("quality", settings.optInt("quality", 1080))
            val rows = responses.flatMap { it.second }.distinctBy { it.optString("hash").ifBlank { it.optString("detail") } }.filter(::matching)
                .sortedByDescending { ReleaseMatcher.score(it.optString("name"), it.optInt("seeds"), maxHeight, it.optLong("size"), Regex("[0-9]+").find(meta.optString("runtime"))?.value?.toIntOrNull()?.let { minutes -> if (season > 0) maxOf(45, minutes) else minutes } ?: if (season > 0) 45 else 100) }
            val status = responses.map { it.first } + if (complete) emptyList() else providers.map(::providerName).filter { name -> responses.none { it.first.optString("name") == name } }.map { json("name" to it, "count" to 0, "pending" to true) }
            return json("items" to JSONArray(rows), "providers" to JSONArray(status), "query" to query)
        }
        // Return healthy matches promptly. Slow providers continue warming the cache.
        val started = System.nanoTime()
        var deadline = started + TimeUnit.SECONDS.toNanos(12)
        var healthy = false
        while (responses.size < providers.size) {
            val left = deadline - System.nanoTime()
            if (left <= 0) break
            val future = completed.poll(left, TimeUnit.NANOSECONDS) ?: break
            val response = future.get(); responses += response
            if (!healthy && response.second.any { it.optInt("seeds") > 0 && matching(it) }) {
                healthy = true; deadline = minOf(deadline, System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(750))
            }
        }
        val immediate = result(responses.size == providers.size)
        cache[cacheKey] = System.currentTimeMillis() to immediate
        if (responses.size < providers.size) java.util.concurrent.CompletableFuture.runAsync {
            val limit = started + TimeUnit.SECONDS.toNanos(35)
            while (responses.size < providers.size) {
                val left = limit - System.nanoTime(); if (left <= 0) break
                val next = completed.poll(left, TimeUnit.NANOSECONDS) ?: break
                responses += next.get()
            }
            cache[cacheKey] = System.currentTimeMillis() to result(responses.size == providers.size)
        }
        return immediate
    }
    fun resolve(source: JSONObject): String {
        val magnet = source.optString("magnet")
        if (magnet.startsWith("magnet:?")) return magnet
        val detail = source.optString("detail")
        require(detail.startsWith("https://")) { "This source has no available link." }
        return Jsoup.parse(text(detail), detail).select("a[href^=magnet:]").firstOrNull()?.attr("href") ?: error("No torrent link was found. Try another source.")
    }
    private fun provider(provider: String, query: String): List<JSONObject> {
        val settings = store.settings()
        val base = settings.optString("${provider}URL", when (provider) { "pirateBay" -> "https://apibay.org"; "yts" -> "https://movies-api.accel.li"; "x1337" -> "https://1337x.to"; else -> "https://kickasstorrents.to" }).trimEnd('/')
        require(base.startsWith("https://")) { "Provider address must use HTTPS." }
        if (provider == "pirateBay") {
            val rows = JSONArray(text("$base/q.php?q=${enc(query)}&cat=200"))
            return rows.objects().filter { it.optString("info_hash").matches(Regex("[a-fA-F0-9]{40}")) && it.optString("id") != "0" }.map {
                source(it.optString("name"), it.optString("info_hash"), it.optInt("seeders"), it.optLong("size"), provider)
            }
        }
        if (provider == "yts") {
            return JSONObject(text("$base/api/v2/list_movies.json?query_term=${enc(query)}&limit=30&sort_by=seeds"))
                .optJSONObject("data")?.optJSONArray("movies")?.objects()?.flatMap { film ->
                    film.optJSONArray("torrents")?.objects()?.map { item ->
                        source("${film.optString("title")} ${film.optInt("year")} ${item.optString("quality")} ${item.optString("type")} ${item.optString("video_codec")}", item.optString("hash"), item.optInt("seeds"), item.optLong("size_bytes"), provider)
                    } ?: emptyList()
                }?.filter { it.optString("hash").matches(Regex("[a-fA-F0-9]{40}")) } ?: emptyList()
        }
        val doc = Jsoup.parse(text(base + (if (provider == "x1337") "/search/" else "/usearch/") + enc(query) + "/1/"), base)
        if (doc.title().contains("just a moment", true) || doc.select("#challenge-form").isNotEmpty()) error("Provider is blocking requests.")
        return doc.select(if (provider == "x1337") "tbody tr" else "tr.odd, tr.even").mapNotNull { row ->
            val cells = row.select("td")
            val anchor = row.select(if (provider == "x1337") "td:first-child a[href*=/torrent/]" else "a.cellMainLink").last() ?: return@mapNotNull null
            if (cells.size < 6) return@mapNotNull null
            val link = anchor.absUrl("href")
            if (android.net.Uri.parse(link).host != android.net.Uri.parse(base).host) return@mapNotNull null
            json("name" to anchor.text().take(350), "detail" to link, "provider" to providerName(provider), "seeds" to cells[if (provider == "x1337") 1 else 4].text().filter(Char::isDigit).toIntOrNull(), "sizeLabel" to cells[if (provider == "x1337") 4 else 1].text())
        }
    }
    private fun source(name: String, hash: String, seeds: Int, size: Long, provider: String) = json("name" to name, "hash" to hash.lowercase(), "seeds" to seeds, "size" to size, "provider" to providerName(provider), "magnet" to "magnet:?xt=urn:btih:$hash&dn=${enc(name)}&tr=${enc("udp://tracker.opentrackr.org:1337/announce")}&tr=${enc("udp://open.stealth.si:80/announce")}")
    private fun providerName(id: String) = when (id) { "pirateBay" -> "The Pirate Bay"; "yts" -> "YTS"; "x1337" -> "1337x"; else -> "KickassTorrents" }
    companion object { fun enc(value: String) = URLEncoder.encode(value, "UTF-8").replace("+", "%20") }
}

/** Never autoplay a different episode, a season pack, a remake, or a camera release. */
object ReleaseMatcher {
    private fun words(value: String) = java.text.Normalizer.normalize(value, java.text.Normalizer.Form.NFD).replace(Regex("\\p{M}"), "").lowercase().replace(Regex("[^a-z0-9]+"), " ").trim()
    fun matches(release: String, title: String, season: Int, episode: Int, year: String): Boolean {
        val clean = words(release)
        val wanted = words(title)
        if (!(" $clean ").contains(" $wanted ")) return false
        if (season > 0 && episode > 0) {
            val match = Regex("(?i)\\bS(\\d{1,2})E(\\d{1,3})(?![0-9])|\\b(\\d{1,2})x(\\d{1,3})(?![0-9])").find(release) ?: return false
            val s = (match.groups[1]?.value ?: match.groups[3]?.value)?.toIntOrNull()
            val e = (match.groups[2]?.value ?: match.groups[4]?.value)?.toIntOrNull()
            if (s != season || e != episode || Regex("(?i)E\\d{1,3}(?:\\s*-\\s*E?|\\s*E)\\d{1,3}").containsMatchIn(release)) return false
        } else {
            if (Regex("(?i)\\bS\\d{1,2}\\b|\\bS\\d{1,2}E\\d+|\\bseason\\b").containsMatchIn(release)) return false
            val years = Regex("\\b(?:19|20)\\d{2}\\b").findAll(release).map { it.value }.toList()
            if (year.matches(Regex("(?:19|20)\\d{2}")) && years.isNotEmpty() && year !in years) return false
        }
        return true
    }
    fun score(name: String, seeds: Int, ceiling: Int, bytes: Long = 0, runtimeMinutes: Int = 0): Int {
        if (seeds <= 0 || Regex("(?i)\\b(?:cam|hdcam|telesync|hdts|tsrip)\\b").containsMatchIn(name)) return -10000
        val height = Regex("(?i)\\b(2160|1080|720|480)p\\b").find(name)?.groupValues?.get(1)?.toInt() ?: 720
        val quality = if (height > ceiling) -2000 else when (height) { 2160 -> 420; 1080 -> 300; 720 -> 200; else -> 80 }
        val availability = (Math.log10(seeds.toDouble() + 1) * 320).toInt()
        val mbps = if (bytes > 0 && runtimeMinutes > 0) bytes * 8.0 / (runtimeMinutes * 60.0 * 1_000_000) else 0.0
        val bandwidthCost = ((mbps - 5).coerceAtLeast(0.0) * 30).toInt().coerceAtMost(300)
        val compatibility = if (Regex("(?i)\\bav1\\b").containsMatchIn(name)) -350 else 0
        return quality + availability - bandwidthCost + compatibility + if (Regex("(?i)web.?dl|bluray|blu.ray").containsMatchIn(name)) 80 else 0
    }
}
