package app.yoink.tv

import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.videolan.libvlc.MediaPlayer

/** Isolates the device decoder from torrent and range-server behaviour. */
@RunWith(AndroidJUnit4::class)
class PlaybackProbeTest {
    @Test fun nativePlayerCanDecodeTheOriginalTestClip() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val source = InstrumentationRegistry.getArguments().getString("sourceUrl")
        assumeTrue(source != null)
        val activity = instrumentation.startActivitySync(Intent(instrumentation.targetContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
        val start = MainActivity::class.java.getDeclaredMethod("startPlayback", String::class.java, JSONObject::class.java).also { it.isAccessible = true }
        val field = MainActivity::class.java.getDeclaredField("player").also { it.isAccessible = true }
        try {
            instrumentation.runOnMainSync { start.invoke(activity, source, json("name" to "Native playback check", "key" to "probe-fixture")) }
            val player = field.get(activity) as MediaPlayer
            val deadline = System.currentTimeMillis() + 30_000
            var audible = false
            while (System.currentTimeMillis() < deadline) {
                val media = player.media
                if (media != null) { val stats = media.stats; audible = stats != null && stats.playedAbuffers > 0; media.release() }
                if (audible && player.time > 1000) break
                Thread.sleep(250)
            }
            assertTrue("Direct clip: audible=$audible state=${player.playerState} time=${player.time} length=${player.length} audio=${player.audioTrack}", audible && player.time > 1000)
        } finally { instrumentation.runOnMainSync { activity.finish() } }
    }
}
