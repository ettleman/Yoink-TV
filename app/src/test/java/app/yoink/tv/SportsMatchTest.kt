package app.yoink.tv

import org.junit.Assert.*
import org.junit.Test

class SportsMatchTest {
    private val kickoff = 1_800_000_000_000L
    @Test fun europeanAndLowerLeagueClubAliasesMatchBothOpponents() {
        fun match(text:String,a:String,b:String)=SportsMatch.programmeMatches(text,SportsMatch.names(a),SportsMatch.names(b),1_000_000,1_000_000,8_000_000)
        assertTrue(match("Bayern München vs PSG","Bayern Munich","Paris Saint-Germain"))
        assertTrue(match("QPR v West Brom","Queens Park Rangers","West Bromwich Albion"))
        assertFalse(match("Bayern München vs Inter","Bayern Munich","Paris Saint-Germain"))
    }

    @Test fun guideMustContainBothClubsIncludingCommonAliases() {
        val united = SportsMatch.names("Manchester United")
        val city = SportsMatch.names("Manchester City")
        assertTrue(SportsMatch.programmeMatches("Man Utd vs Man City · En vivo", united, city, kickoff, kickoff-300000, kickoff+7200000))
        assertFalse(SportsMatch.programmeMatches("Newcastle United v Manchester City", united, city, kickoff, kickoff-300000, kickoff+7200000))
        assertFalse(SportsMatch.programmeMatches("Manchester United v Leicester City", united, city, kickoff, kickoff-300000, kickoff+7200000))
    }
    @Test fun wrongDayReplaysAndHighlightShowsAreNeverAutoplayCandidates() {
        val a = SportsMatch.names("Arsenal"); val b = SportsMatch.names("Chelsea")
        for (text in listOf("Arsenal v Chelsea highlights", "Resumen Arsenal Chelsea", "Replay Arsenal Chelsea")) assertFalse(SportsMatch.programmeMatches(text,a,b,kickoff,kickoff-300000,kickoff+7200000))
        assertFalse(SportsMatch.programmeMatches("Arsenal Chelsea",a,b,kickoff,kickoff+86400000,kickoff+93600000))
        assertTrue(SportsMatch.programmeMatches("Arsenal vs. Chelsea",a,b,kickoff,kickoff-1800000,kickoff+10800000))
    }
    @Test fun fixtureTimesAcceptTheMinutePrecisionUsedByTheLiveSchedule() {
        assertEquals(SportsMatch.eventTime("2026-11-28T15:00:00Z"), SportsMatch.eventTime("2026-11-28T15:00Z"))
        assertTrue(SportsMatch.eventTime("2026-11-28T15:00Z") > 0)
    }
    @Test fun xmltvOffsetsResolveToTheSameInstant() {
        assertEquals(SportsMatch.xmlTime("20261128150000 +0000"), SportsMatch.xmlTime("20261128120000 -0300"))
        assertEquals(0L,SportsMatch.xmlTime("invalid"))
        assertTrue(SportsMatch.mentions("Brighton & Hove Albion v Bournemouth",SportsMatch.names("AFC Bournemouth")))
    }
    @Test fun internationalDescriptionsAndChampionshipAbbreviationsWorkWithoutAcceptingReplays() {
        fun match(text: String, duration: Long = 7200000L) = SportsMatch.programmeMatches(text,
            SportsMatch.names("Preston North End"), SportsMatch.names("Norwich City"), kickoff, kickoff - 300000, kickoff + duration)
        assertTrue(match("Retransmission en direct : Preston - Norwich"))
        assertFalse(match("Rediffusion Preston - Norwich"))
        assertFalse(match("Preston - Norwich", 600000))
        assertTrue(SportsMatch.programmeMatches("Bayern München - Francfort", SportsMatch.names("Bayern Munich"), SportsMatch.names("Eintracht Frankfurt"), kickoff, kickoff, kickoff + 7200000))
        assertFalse(SportsMatch.mentions("Paris FC vs Lille", SportsMatch.names("Paris Saint-Germain", listOf("Paris"))))
    }
}
