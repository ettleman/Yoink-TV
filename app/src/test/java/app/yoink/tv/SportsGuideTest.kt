package app.yoink.tv

import org.junit.Assert.*
import org.junit.Test

class SportsGuideTest {
    private val now = SportsMatch.xmlTime("20261128120000 +0000")
    private val programme = "<programme channel=\"123\" start=\"20261128120000 +0000\" stop=\"20261128143000 +0000\"><title>Preston v Norwich</title><desc>Live football</desc></programme>"
    @Test fun mapsNumericCountryGuideIdsAndSkipsUnrelatedChannelsAndReplays() {
        val xml = "<tv><channel id=\"123\"><display-name>SkySp Fball HD</display-name></channel>" + programme + programme.replace("123", "999") + programme.replace("</programme>", "<previously-shown/></programme>") + "</tv>"
        val rows = SportsGuide.read(xml.byteInputStream(), now) { _, labels -> if ("SkySp Fball HD" in labels) setOf("skysportsfootball.uk") else emptySet() }
        assertEquals(1, rows.size); assertEquals("skysportsfootball.uk", rows[0].channel)
        assertTrue(rows[0].title.contains("Preston v Norwich")); assertTrue(rows[0].title.contains("Live football"))
    }
    @Test fun qualityAlternativesShareIdentityButLanguagesAndRegionsStaySeparate() {
        assertEquals(SportsIdentity.guide("Test.us@HD"), SportsIdentity.guide("Test.us@SD"))
        assertNotEquals(SportsIdentity.guide("Test.us@French"), SportsIdentity.guide("Test.us@English"))
        assertNotEquals(SportsIdentity.guide("Test.uk"), SportsIdentity.guide("Test.de"))
        assertEquals("skysp fball", SportsIdentity.name("SkySp Fball HD [Not 24/7]"))
    }
    @Test fun rejectsExternalAndInternalEntitiesBeforeTheyCanBeExpanded() {
        val xml = "<!DOCTYPE tv [<!ENTITY x SYSTEM 'file:///etc/passwd'>]><tv>$programme</tv>"
        assertTrue(runCatching { SportsGuide.read(xml.byteInputStream(), now) { _, _ -> setOf("test") } }.isFailure)
        assertTrue(runCatching { SportsGuide.read("<!DOCTYPE tv [<!ENTITY x 'boom'>]><tv/>".byteInputStream(), now) { _, _ -> emptySet() } }.isFailure)
    }
    @Test fun enforcesTheUncompressedInputLimit() {
        assertTrue(runCatching { SportsGuide.bounded(ByteArray(500).inputStream(), 128).readBytes() }.isFailure)
    }
    @Test fun canonicalGuidesWorkWithoutDisplayNameDeclarationsAndOldListingsAreIgnored() {
        val old = programme.replace("20261128", "20261120")
        val rows = SportsGuide.read("<tv>$old$programme</tv>".byteInputStream(), now) { id, _ -> setOf(id) }
        assertEquals(1, rows.size); assertEquals("123", rows[0].channel)
    }
    @Test fun serviceRightsDoNotIdentifyALinearChannel() {
        for (name in listOf("Paramount+", "Sky+", "Sky Sports", "DAZN", "ESPN+", "Peacock", "Viaplay", "Discovery Plus"))
            assertFalse(name, SportsIdentity.isLinearListing(name, "US"))
        assertTrue(SportsIdentity.isLinearListing("CBS Sports Golazo Network", "US"))
        assertTrue(SportsIdentity.isLinearListing("Sky Sports Premier League", "UK"))
        assertFalse(SportsIdentity.isLinearListing("CBS Sports Network", "national"))
    }
    @Test fun standardXmltvSchemaHeaderNeedsNoExternalFileAndDoesNotEnableEntities() {
        val prefix = "<?xml version=\"1.0\"?><!DOCTYPE tv SYSTEM \"xmltv.dtd\">"
        val rows = SportsGuide.read("$prefix<tv>$programme</tv>".byteInputStream(), now) { id, _ -> setOf(id) }
        assertEquals(1, rows.size)
        assertTrue(runCatching { SportsGuide.read("<!DOCTYPE tv SYSTEM 'xmltv.dtd' [<!ENTITY x 'boom'>]><tv/>".byteInputStream(), now) { _, _ -> emptySet() } }.isFailure)
    }
}
