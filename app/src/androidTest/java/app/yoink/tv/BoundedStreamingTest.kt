package app.yoink.tv

import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import okhttp3.Request
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.videolan.libvlc.MediaPlayer
import java.io.File

@RunWith(AndroidJUnit4::class)
class BoundedStreamingTest {
    @Test fun hugeFilmPlaysWithinABoundedBufferAndSeeksBothWays() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val args = InstrumentationRegistry.getArguments()
        val fixture = args.getString("fixtureUrl")
        val source = args.getString("sourceUrl")
        assumeTrue(fixture != null && source != null)
        val activity = instrumentation.startActivitySync(Intent(instrumentation.targetContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
        val app = activity.application as YoinkApp
        app.transfers.testAllowLocalStreamSeeds = true
        val job = app.transfers.add(json("uri" to fixture, "name" to "Bounded streaming test", "mode" to "stream"))
        val id = job.getString("id")
        try {
            val response = app.transfers.stream(id)
            val url = response.getString("url")
            val size = app.transfers.get(id)!!.snapshot().getLong("size")
            assertTrue("Fixture must exceed the TV's available storage", size > app.transfers.directory.usableSpace)
            fun bytes(address: String, first: Long, last: Long): ByteArray = app.catalog.http.newCall(Request.Builder().url(address).header("Range", "bytes=$first-$last").build()).execute().use {
                assertEquals(206, it.code); it.body!!.bytes()
            }
            fun compare(first: Long) {
                assertArrayEquals("Seek must return the source bytes, never empty evicted pieces", bytes(source!!, first, first + 65535), bytes(url, first, first + 65535))
                val cache = File(app.cacheDir, "Streams/$id")
                val onDisk = cache.walkTopDown().filter { it.isFile }.sumOf { it.length() }
                assertTrue("Temporary native storage must stay bounded: $onDisk", onDisk <= StreamWindow.DISK_BYTES + 4 * 1024 * 1024)
                assertFalse("Streaming must not create a saved media file", File(app.transfers.directory, id).walkTopDown().any { it.isFile && !it.name.endsWith(".torrent") })
            }
            compare(0)
            compare(70L * 1024 * 1024)
            compare(size - 65536)
            compare(2L * 1024 * 1024)
            val start = MainActivity::class.java.getDeclaredMethod("startPlayback", String::class.java, JSONObject::class.java).also { it.isAccessible = true }
            instrumentation.runOnMainSync { start.invoke(activity, url, json("name" to "Streaming buffer test", "jobId" to id, "key" to "bounded-fixture")) }
            val playerField = MainActivity::class.java.getDeclaredField("player").also { it.isAccessible = true }
            val player = playerField.get(activity) as MediaPlayer
            val deadline = System.currentTimeMillis() + 35_000
            var audible = false
            while (System.currentTimeMillis() < deadline) {
                val media = player.media
                if (media != null) { val stats = media.stats; audible = stats != null && stats.decodedAudio > 0 && stats.playedAbuffers > 0; media.release() }
                if (audible && player.time > 1000) break
                Thread.sleep(250)
            }
            assertTrue("Video and audio must play on the device: audible=$audible state=${player.playerState} time=${player.time} length=${player.length} audio=${player.audioTrack}", audible && player.time > 1000)
            player.pause(); Thread.sleep(200); assertFalse(player.isPlaying)
            player.setTime(15_000); player.play(); Thread.sleep(3000)
            assertTrue("Playback must seek", player.time >= 15_000)
            app.transfers.pause(id)
            val cleanup = System.currentTimeMillis() + 20_000
            while (File(app.cacheDir, "Streams/$id").exists() && System.currentTimeMillis() < cleanup) Thread.sleep(100)
            assertFalse("Stop must delete the transient buffer", File(app.cacheDir, "Streams/$id").exists())
            assertNull("A stream must not remain as a saved download", app.transfers.get(id))
        } finally {
            app.transfers.remove(id)
            app.store.update("progress", "bounded-fixture", null)
            instrumentation.runOnMainSync { activity.finish() }
        }
    }
}
