package app.yoink.tv

import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.libtorrent4j.SessionManager
import org.libtorrent4j.SettingsPack
import org.libtorrent4j.swig.settings_pack
import org.videolan.libvlc.MediaPlayer
import java.io.File
import java.security.MessageDigest

/** The fixture is a generated colour-bar video and tone, served by the test computer. */
@RunWith(AndroidJUnit4::class)
class StandalonePlaybackTest {
    @Test fun downloadsStreamsSeeksAndDecodesAudioOnDevice() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val args = InstrumentationRegistry.getArguments()
        val fixture = args.getString("fixtureUrl")
        assumeTrue("Run with -e fixtureUrl pointing to the local test .torrent", fixture != null)
        val activity = instrumentation.startActivitySync(Intent(instrumentation.targetContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
        val app = activity.application as YoinkApp
        val transfers = app.transfers
        // Production keeps libtorrent's SSRF mitigation. Only this test process permits its LAN web seed.
        val getter = Transfers::class.java.getDeclaredMethod("getSession").also { it.isAccessible = true }
        val session = getter.invoke(transfers) as SessionManager
        session.applySettings(SettingsPack().setBoolean(settings_pack.bool_types.ssrf_mitigation.swigValue(), false))
        val job = transfers.add(json("uri" to fixture, "name" to "Standalone playback test", "mode" to "download"))
        val id = job.getString("id")
        val stream = transfers.stream(id)
        assertTrue("Should use the piece-aware local streaming server", stream.getString("url").startsWith("http://127.0.0.1:"))
        assertTrue("Playback should begin before the complete file arrives", transfers.get(id)!!.snapshot().optDouble("progress") < 1)
        val range = app.catalog.http.newCall(okhttp3.Request.Builder().url(stream.getString("url")).header("Range", "bytes=0-1023").build()).execute()
        assertEquals(206, range.code)
        assertEquals(1024, range.body!!.bytes().size)
        range.close()
        val method = MainActivity::class.java.getDeclaredMethod("startPlayback", String::class.java, JSONObject::class.java).also { it.isAccessible = true }
        instrumentation.runOnMainSync { method.invoke(activity, stream.getString("url"), json("name" to "Video and audio test", "jobId" to id, "key" to "instrumented-fixture")) }
        val playerField = MainActivity::class.java.getDeclaredField("player").also { it.isAccessible = true }
        Thread.sleep(1000)
        val player = playerField.get(activity) as MediaPlayer
        val audioDeadline = System.currentTimeMillis() + 25_000
        while (System.currentTimeMillis() < audioDeadline) {
            val media = player.media!!
            val ready = media.stats.decodedAudio > 0 && media.stats.playedAbuffers > 0
            media.release()
            if (ready) break
            Thread.sleep(300)
        }
        assertTrue("Native video must be playing", player.isPlaying)
        assertTrue("An audio track must be selected", player.audioTrack >= 0)
        val playingMedia = player.media!!
        val stats = playingMedia.stats
        playingMedia.release()
        assertTrue("Audio samples must be decoded", stats.decodedAudio > 0)
        assertTrue("Decoded audio must reach the output", stats.playedAbuffers > 0)
        assertTrue("Video must support seeking", player.isSeekable)
        player.pause()
        Thread.sleep(300)
        assertFalse(player.isPlaying)
        player.setTime(15_000)
        player.play()
        Thread.sleep(5000)
        assertTrue("Seeked playback must advance", player.time >= 15_000)
        val mini = MainActivity::class.java.getDeclaredMethod("setMini", Boolean::class.javaPrimitiveType).also { it.isAccessible = true }
        instrumentation.runOnMainSync { mini.invoke(activity, true) }
        Thread.sleep(300)
        assertTrue(player.isPlaying)
        instrumentation.runOnMainSync { mini.invoke(activity, false) }
        val deadline = System.currentTimeMillis() + 90_000
        while (transfers.get(id)!!.snapshot().optString("state") != "complete" && System.currentTimeMillis() < deadline) Thread.sleep(500)
        val done = transfers.get(id)!!.snapshot()
        assertEquals("complete", done.optString("state"))
        val expected = args.getString("sha256")
        if (expected != null) {
            val digest = MessageDigest.getInstance("SHA-256")
            File(done.getString("file")).inputStream().use { input -> val buffer = ByteArray(65536); while (true) { val count = input.read(buffer); if (count < 0) break; digest.update(buffer, 0, count) } }
            assertEquals(expected, digest.digest().joinToString("") { "%02x".format(it) })
        }
        instrumentation.runOnMainSync { activity.finish() }
    }
}
