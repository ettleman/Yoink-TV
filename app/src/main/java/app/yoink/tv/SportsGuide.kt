package app.yoink.tv

import java.io.FilterInputStream
import java.io.InputStream
import java.io.IOException
import java.io.ByteArrayInputStream
import java.io.SequenceInputStream
import javax.xml.parsers.SAXParserFactory
import org.xml.sax.Attributes
import org.xml.sax.SAXException
import org.xml.sax.InputSource
import org.xml.sax.ext.DefaultHandler2

/** XMLTV is streamed, filtered and bounded; large country guides never become a giant String. */
internal object SportsGuide {
    data class Entry(val channel: String, val title: String, val start: Long, val stop: Long)
    fun read(input: InputStream, now: Long, resolve: (String, List<String>) -> Set<String>): List<Entry> {
        val result = mutableListOf<Entry>(); val mapped = mutableMapOf<String, Set<String>>(); var keptText = 0
        val factory = SAXParserFactory.newInstance().also { it.isNamespaceAware = false }
        // Disable external content; also reject declarations, including internal entity expansion.
        factory.setFeature("http://xml.org/sax/features/external-general-entities", false)
        factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false)
        val handler = object : DefaultHandler2() {
            override fun startDTD(name: String?, publicId: String?, systemId: String?) { throw SAXException("Guide declarations are unsupported") }
            override fun resolveEntity(publicId: String?, systemId: String?): InputSource { throw SAXException("External guide entities are unsupported") }
            var channelId = ""; var channelNames = mutableListOf<String>(); var channelCount = 0
            var programmeId = ""; var start = 0L; var stop = 0L; var repeated = false; var eligible = false
            var field = ""; var text = StringBuilder(); var programme = StringBuilder(); var programmeCount = 0
            override fun startElement(uri: String?, local: String?, name: String, attrs: Attributes) {
                if (Thread.currentThread().isInterrupted) throw SAXException("Guide cancelled")
                when (name) {
                    "channel" -> { if (++channelCount > 12_000) throw SAXException("Too many guide channels"); channelId = attrs.getValue("id").orEmpty(); channelNames = mutableListOf() }
                    "programme" -> {
                        if (++programmeCount > 350_000) throw SAXException("Too many guide programmes")
                        programmeId = attrs.getValue("channel").orEmpty()
                        val relevant = mapped.getOrPut(programmeId) { resolve(programmeId, emptyList()) }.isNotEmpty()
                        start = if (relevant) SportsMatch.xmlTime(attrs.getValue("start").orEmpty()) else 0
                        stop = if (relevant) SportsMatch.xmlTime(attrs.getValue("stop").orEmpty()) else 0
                        eligible = relevant && start > 0 && stop > now - 6 * 60 * 60_000 && start < now + 14L * 24 * 60 * 60_000
                        repeated = false; programme = StringBuilder()
                    }
                    "previously-shown" -> repeated = true
                    "display-name", "title", "sub-title", "desc" -> { field = name; text = StringBuilder() }
                }
            }
            override fun characters(chars: CharArray, offset: Int, count: Int) {
                if ((field == "display-name" || eligible && field.isNotBlank()) && text.length < 2500) text.append(chars, offset, minOf(count, 2500 - text.length))
            }
            override fun endElement(uri: String?, local: String?, name: String) {
                if (name == field) {
                    if (name == "display-name" && channelNames.size < 16) channelNames.add(text.toString().take(180))
                    else if (eligible && programme.length < 2500) programme.append(' ').append(text.toString().take(2500 - programme.length))
                    field = ""
                }
                if (name == "channel") mapped[channelId] = resolve(channelId, channelNames)
                if (name == "programme" && eligible && !repeated) {
                    for (id in mapped[programmeId].orEmpty()) {
                        val title = programme.toString().take(1200); keptText += title.length
                        if (result.size >= 20_000 || keptText > 4 * 1024 * 1024) throw SAXException("Too many matching programmes")
                        result += Entry(id, title, start, stop)
                    }
                }
            }
        }
        val reader = factory.newSAXParser().xmlReader
        reader.contentHandler = handler; reader.entityResolver = handler; reader.errorHandler = handler
        reader.setProperty("http://xml.org/sax/properties/lexical-handler", handler)
        reader.parse(InputSource(withoutStandardDtd(bounded(input, 48L * 1024 * 1024))))
        return result
    }
    private fun withoutStandardDtd(input: InputStream): InputStream {
        val prefix = ByteArray(4096); var size = 0
        while (size < prefix.size) { val n = input.read(prefix, size, prefix.size - size); if (n < 0) break; size += n }
        // XMLTV commonly declares its public schema. Remove only this exact inert declaration;
        // no DTD is fetched, and every other DTD/internal entity is still rejected by SAX.
        // ISO-8859-1 is used only for one-byte offsets: original UTF-8 bytes remain untouched.
        val header = String(prefix, 0, size, Charsets.ISO_8859_1)
        val declaration = Regex("<!DOCTYPE\\s+tv\\s+SYSTEM\\s+([\"'])xmltv\\.dtd\\1\\s*>").find(header)
        val tv = Regex("<tv(?:\\s|>)").find(header)?.range?.first ?: size
        val bytes = if (declaration != null && declaration.range.first < tv) {
            prefix.copyOfRange(0, declaration.range.first) + prefix.copyOfRange(declaration.range.last + 1, size)
        } else prefix.copyOf(size)
        return SequenceInputStream(ByteArrayInputStream(bytes), input)
    }
    fun bounded(input: InputStream, limit: Long): InputStream = object : FilterInputStream(input) {
        var total = 0L
        fun count(n: Int): Int { if (n > 0) { total += n; if (total > limit) throw IOException("Guide exceeds its size limit") }; return n }
        override fun read(): Int = super.read().also { if (it >= 0) count(1) }
        override fun read(b: ByteArray, off: Int, len: Int): Int = count(`in`.read(b, off, len))
    }
}
