package app.yoink.tv

import java.text.Normalizer
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Match identity is based on both clubs and kickoff time, never on a league/channel name alone. */
object SportsMatch {
    fun normal(value: String) = Normalizer.normalize(value, Normalizer.Form.NFD).replace(Regex("\\p{M}"), "")
        .lowercase(Locale.ROOT).replace("&", " and ").replace(Regex("[^a-z0-9]+"), " ").trim().replace(Regex("\\s+"), " ")
    private val aliases = mapOf(
        "queens park rangers" to listOf("qpr"), "west bromwich albion" to listOf("west brom", "wba"),
        "sheffield united" to listOf("sheffield utd", "sheff utd"), "sheffield wednesday" to listOf("sheff wed", "sheff weds"),
        "bayern munich" to listOf("bayern munchen", "bayern"), "internazionale" to listOf("inter milan", "inter"),
        "paris saint germain" to listOf("psg", "paris sg"), "athletic club" to listOf("athletic bilbao"),
        "atletico madrid" to listOf("atletico de madrid"), "rb leipzig" to listOf("leipzig"),
        "tsg hoffenheim" to listOf("hoffenheim"), "1 fc union berlin" to listOf("union berlin"),
        "manchester united" to listOf("manchester utd", "man united", "man utd", "manchester u"),
        "manchester city" to listOf("man city"), "tottenham hotspur" to listOf("tottenham", "spurs"),
        "brighton and hove albion" to listOf("brighton", "brighton hove albion"),
        "afc bournemouth" to listOf("bournemouth"), "nottingham forest" to listOf("nott m forest", "nottm forest", "nott forest", "nottingham"),
        "newcastle united" to listOf("newcastle"), "leeds united" to listOf("leeds"),
        "ipswich town" to listOf("ipswich"), "hull city" to listOf("hull"), "coventry city" to listOf("coventry"),
        "blackburn rovers" to listOf("blackburn"), "preston north end" to listOf("preston"),
        "charlton athletic" to listOf("charlton"), "lincoln city" to listOf("lincoln"),
        "birmingham city" to listOf("birmingham"), "bolton wanderers" to listOf("bolton"),
        "derby county" to listOf("derby"), "norwich city" to listOf("norwich"),
        "stoke city" to listOf("stoke"), "bristol city" to listOf("bristol city"),
        "ac milan" to listOf("milan"), "as roma" to listOf("roma", "rome"), "torino" to listOf("turin"),
        "napoli" to listOf("naples"), "fiorentina" to listOf("florence"), "genoa" to listOf("genes"),
        "bayer leverkusen" to listOf("leverkusen"), "eintracht frankfurt" to listOf("frankfurt", "francfort"),
        "borussia monchengladbach" to listOf("monchengladbach", "gladbach"), "vfl wolfsburg" to listOf("wolfsburg"),
        "olympique marseille" to listOf("marseille"), "olympique lyonnais" to listOf("lyon"),
        "stade rennais" to listOf("rennes"), "lille" to listOf("lille osc"), "nice" to listOf("ogc nice"),
        "sevilla" to listOf("seville"), "real betis" to listOf("betis"), "villarreal" to listOf("villarreal cf"),
        "wolverhampton wanderers" to listOf("wolves", "wolverhampton"), "west ham united" to listOf("west ham"),
        "crystal palace" to listOf("crystal palace"), "borussia dortmund" to listOf("dortmund"),
        "sporting cp" to listOf("sporting lisbon", "sporting lisboa"))
    fun names(team: String, extra: List<String> = emptyList()): List<String> {
        val canonical = normal(team).removeSuffix(" fc").removePrefix("fc ")
        return (listOf(canonical) + aliases[canonical].orEmpty() + extra.map(::normal))
            .filter { (it.length >= 4 || it in setOf("psg", "qpr", "wba")) && it !in setOf("united", "city", "town", "football", "albion", "paris", "bristol", "sheffield", "manchester", "athletic", "racing", "real", "sporting") }.distinct()
    }
    fun mentions(text: String, names: List<String>) = names.any { (" ${normal(text)} ").contains(" $it ") }
    fun programmeMatches(text: String, home: List<String>, away: List<String>, kickoff: Long, start: Long, stop: Long): Boolean {
        if (stop - start < 60 * 60_000 || kickoff < start - 30 * 60_000 || kickoff > stop || start < kickoff - 3 * 60 * 60_000 || start > kickoff + 30 * 60_000) return false
        val normalized = normal(text)
        if (Regex("\\b(replay|re run|repeat|highlights|resumen|resumo|repeticion|reprise|rediffusion|wiederholung|highlights|classic|classics|clasicos|retro|relive)\\b").containsMatchIn(normalized)) return false
        val padded = " $normalized "
        return home.any { padded.contains(" $it ") } && away.any { padded.contains(" $it ") }
    }
    fun eventTime(value: String): Long = runCatching { OffsetDateTime.parse(value).toInstant().toEpochMilli() }.getOrDefault(0)
    fun xmlTime(value: String): Long = runCatching {
        val compact = value.trim().replace(" ", "")
        OffsetDateTime.parse(if (compact.length == 14) compact + "+0000" else compact,
            DateTimeFormatter.ofPattern("yyyyMMddHHmmssZ")).toInstant().toEpochMilli()
    }.getOrDefault(0)
}
