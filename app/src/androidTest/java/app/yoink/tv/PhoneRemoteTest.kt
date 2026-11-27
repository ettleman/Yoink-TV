package app.yoink.tv

import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class PhoneRemoteTest {
    @Test fun pairedRemoteControlsNativePlaybackAndRejectsUnpairedActions() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val activity = instrumentation.startActivitySync(Intent(instrumentation.targetContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
        val app = activity.application as YoinkApp
        val info = activity.remoteInfo()
        val origin = info.getString("address")
        val key = info.getString("url").substringAfter('#')
        val http = app.catalog.http
        fun request(method: String, args: JSONObject = JSONObject(), token: String? = key, otherOrigin: String? = null): Pair<Int, JSONObject> {
            val req = Request.Builder().url("$origin/api").post(json("method" to method, "args" to args).toString().toRequestBody("application/json".toMediaType()))
            if (token != null) req.header("X-Yoink-Key", token)
            if (otherOrigin != null) req.header("Origin", otherOrigin)
            return http.newCall(req.build()).execute().use { it.code to JSONObject(it.body!!.string()) }
        }
        try {
            assertEquals(401, request("state", token = null).first)
            assertEquals(401, request("state", token = "incorrect").first)
            assertEquals(403, request("state", otherOrigin = "https://unrelated.example").first)
            assertEquals(403, request("quit").first)
            assertEquals(400, request("add", json("mode" to "download", "uri" to "https://example.invalid/fixture.torrent")).first)
            assertEquals(200, request("state").first)
            http.newCall(Request.Builder().url("$origin/video/private-file").build()).execute().use { assertEquals(404, it.code) }
            http.newCall(Request.Builder().url(origin).build()).execute().use { assertEquals(200, it.code); assertTrue(it.body!!.string().contains("phone-remote")) }
            val source = InstrumentationRegistry.getArguments().getString("sourceUrl")
            if (source != null) {
                assertEquals(200, request("play", json("url" to source, "name" to "Phone remote playback test", "key" to "remote-test-fixture")).first)
                val deadline = System.currentTimeMillis() + 30_000
                var playback = JSONObject()
                while (System.currentTimeMillis() < deadline) {
                    playback = request("playback").second.getJSONObject("result")
                    if (playback.optBoolean("playing") && playback.optLong("time") > 1000) break
                    Thread.sleep(250)
                }
                assertTrue("Phone play must reach the native TV player", playback.optBoolean("playing") && playback.optLong("time") > 1000)
                request("control", json("action" to "pause")); Thread.sleep(300)
                assertFalse(request("playback").second.getJSONObject("result").getBoolean("playing"))
                val native = MainActivity::class.java.getDeclaredField("player").also { it.isAccessible = true }.get(activity) as org.videolan.libvlc.MediaPlayer
                val pausedBy = System.currentTimeMillis() + 2000
                while (native.isPlaying && System.currentTimeMillis() < pausedBy) Thread.sleep(50)
                assertFalse("A late saved-position seek must not undo pause", native.isPlaying)
                request("control", json("action" to "seek", "fraction" to .5))
                request("control", json("action" to "play")); Thread.sleep(2000)
                assertTrue(request("playback").second.getJSONObject("result").getLong("time") > 10_000)
                request("control", json("action" to "stop")); Thread.sleep(200)
                assertFalse(request("playback").second.getJSONObject("result").getBoolean("open"))
            }
            // Temporary development handoff for browser QA. Never shipped or logged.
            File(activity.getExternalFilesDir(null), "remote-test.json").writeText(info.toString())
        } finally { instrumentation.runOnMainSync { activity.finish() } }
    }
    @Test fun displayedQrCanBeDecodedAndLegacyMediaIsRemovedWithoutLosingLibrary() {
        val cleanupApp = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as YoinkApp
        listOf("bounded-fixture", "remote-test-fixture", "phone-concurrent-fixture").forEach { cleanupApp.store.update("progress", it, null) }
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val activity = instrumentation.startActivitySync(Intent(instrumentation.targetContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
        val app = activity.application as YoinkApp
        val id = java.util.UUID.randomUUID().toString()
        val folder = File(app.transfers.directory, id).also { it.mkdirs() }
        File(folder, "old-saved-film.mp4").writeBytes(ByteArray(4096))
        val progress = app.store.objectAt("progress").toString()
        val favorites = app.store.objectAt("favorites").toString()
        val oldTransfers = app.store.arrayAt("transfers")
        try {
            app.store.put("transfers", org.json.JSONArray().put(json("id" to id, "mode" to "download", "state" to "complete")))
            val migrated = Transfers(app)
            assertFalse("Saved media must be reclaimed", folder.exists())
            assertEquals(0, migrated.list().length())
            assertEquals(progress, app.store.objectAt("progress").toString())
            assertEquals(favorites, app.store.objectAt("favorites").toString())
            migrated.close()
            activity.performAction("phoneRemote", JSONObject())
            Thread.sleep(1800)
            val bitmap = instrumentation.uiAutomation.takeScreenshot()
            val pixels = IntArray(bitmap.width * bitmap.height)
            bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            val luminance = com.google.zxing.RGBLuminanceSource(bitmap.width, bitmap.height, pixels)
            val decoded = com.google.zxing.qrcode.QRCodeReader().decode(com.google.zxing.BinaryBitmap(com.google.zxing.common.HybridBinarizer(luminance)), mapOf(com.google.zxing.DecodeHintType.TRY_HARDER to true))
            assertEquals("QR must open this TV's controller", activity.remoteInfo().getString("url"), decoded.text)
        } finally {
            app.store.put("transfers", oldTransfers)
            folder.deleteRecursively()
            instrumentation.runOnMainSync { activity.finish() }
        }
    }

}
