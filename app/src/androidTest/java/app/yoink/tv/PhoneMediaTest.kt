package app.yoink.tv

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import fi.iki.elonen.NanoHTTPD
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.*
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class PhoneMediaTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val http = OkHttpClient.Builder().readTimeout(150, TimeUnit.SECONDS).callTimeout(160, TimeUnit.SECONDS).build()
    private fun activity() = instrumentation.startActivitySync(Intent(instrumentation.targetContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
    private fun until(timeout: Long = 30_000, check: () -> Boolean) { val end = System.currentTimeMillis() + timeout; while (System.currentTimeMillis() < end) { if (check()) return; Thread.sleep(100) }; assertTrue("Timed out waiting for media", check()) }
    private fun disk(file: File): Long = file.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    @Test fun phoneDownloadServesRealResumableBytesWithoutSavingWholeFilm() {
        val fixture = InstrumentationRegistry.getArguments().getString("fixtureUrl")
        val source = InstrumentationRegistry.getArguments().getString("sourceUrl")
        assumeTrue(fixture != null && source != null)
        val activity = activity(); val app = activity.application as YoinkApp
        app.transfers.testAllowLocalStreamSeeds = true
        val tvJob = app.transfers.add(json("uri" to fixture, "name" to "Concurrent TV fixture", "mode" to "stream"))
        val tvStream = app.transfers.stream(tvJob.getString("id"))
        activity.performAction("play", json("url" to tvStream.getString("url"), "name" to "Concurrent TV fixture", "jobId" to tvJob.getString("id"), "key" to "phone-concurrent-fixture"))
        until { (activity.performAction("playback", JSONObject()) as JSONObject).optLong("time") > 1000 }
        val manager = PhoneDownloads(app).also { it.testAllowLocalSeeds = true }
        val server = object : NanoHTTPD("127.0.0.1", 0) { override fun serve(session: IHTTPSession) = manager.serve(session) }.also { it.start(60_000, true) }
        try {
            val job = manager.create(json("uri" to fixture, "meta" to json("name" to "Generated fixture")))
            until(130_000) { val d = manager.list().getJSONObject(0); if (d.optString("state") == "failed") error(d.optString("error")); d.optBoolean("downloadReady") }
            val ready = manager.list().getJSONObject(0)
            val total = ready.getLong("size")
            assertTrue(total > app.cacheDir.usableSpace)
            val url = "http://127.0.0.1:${server.listeningPort}${ready.getString("url")}"
            http.newCall(Request.Builder().url(url).head().build()).execute().use {
                assertEquals(200, it.code); assertEquals(total.toString(), it.header("Content-Length")); assertTrue(it.header("Content-Disposition")!!.contains(".mp4")); assertEquals("video/mp4", it.header("Content-Type")); assertEquals(0, it.body!!.bytes().size)
            }
            for (range in listOf(0L..4095L, (70L * 1024 * 1024)..(70L * 1024 * 1024 + 4095), (total - 4096)..(total - 1), 4096L..8191L, (31L * 1024 * 1024)..(33L * 1024 * 1024 - 1))) {
                fun get(address: String) = http.newCall(Request.Builder().url(address).header("Range", "bytes=${range.first}-${range.last}").build()).execute().use {
                    assertEquals(206, it.code); assertEquals("bytes ${range.first}-${range.last}/$total", it.header("Content-Range")); it.body!!.bytes()
                }
                assertArrayEquals(get(source!!), get(url))
                assertTrue("Download storage must remain bounded", disk(File(app.cacheDir, "PhoneDownloads")) <= StreamWindow.DISK_BYTES + 4 * 1024 * 1024)
            }
            val progress = manager.list().getJSONObject(0)
            assertEquals("An end-of-file probe must not report the whole film downloaded", 16384L + 2 * 1024 * 1024, progress.getLong("delivered"))
            http.newCall(Request.Builder().url(url.replace(Regex("/download/([^/]+)/[^/]+/"), "/download/$1/wrong/")).build()).execute().use { assertEquals(404, it.code) }
            assertTrue("Phone download must not replace the TV stream", (activity.performAction("playback", JSONObject()) as JSONObject).getBoolean("playing"))
            manager.cancel(job.getString("id")); until { disk(File(app.cacheDir, "PhoneDownloads")) == 0L }
            activity.performAction("control", json("action" to "stop"))
            val smallArgs = json("uri" to fixture!!.replace("/fixture.torrent", "/clip.torrent"), "meta" to json("name" to "Completed phone fixture"))
            val small = manager.create(smallArgs)
            until { manager.list().getJSONObject(0).optBoolean("downloadReady") }
            val smallReady = manager.list().getJSONObject(0)
            val actual = http.newCall(Request.Builder().url("http://127.0.0.1:${server.listeningPort}${smallReady.getString("url")}").build()).execute().use { assertEquals(200, it.code); it.body!!.bytes() }
            val expected = http.newCall(Request.Builder().url(source!!.replace("/video.mp4", "/clip.mp4")).build()).execute().use { it.body!!.bytes() }
            assertArrayEquals("The complete phone file, including audio, must remain unchanged", expected, actual)
            until { !manager.list().getJSONObject(0).getBoolean("receiving") }
            assertEquals(1.0, manager.list().getJSONObject(0).getDouble("progress"), .00001)
            val next = manager.create(smallArgs)
            assertNotEquals("A completed transfer must never block the next download", small.getString("id"), next.getString("id"))
            manager.cancel(next.getString("id"))
        } finally { manager.close(); server.stop(); activity.performAction("control", json("action" to "stop")); app.transfers.remove(tvJob.getString("id")); app.store.update("progress", "phone-concurrent-fixture", null); instrumentation.runOnMainSync { activity.finish() } }
    }
    @Test fun nativeAirPlayLoadsAndAdvertisesARealReceiverAndPhotoRotationWorks() {
        val activity = activity()
        val watchdog = java.util.Timer(true)
        watchdog.schedule(object : java.util.TimerTask() { override fun run() {
            Thread.getAllStackTraces().filter { (thread, _) -> thread.name == "main" || thread.name.contains("Instr") || thread.name.contains("Thread-") }.forEach { (thread, stack) -> android.util.Log.w("YoinkTest", "AirPlay wait ${thread.name}: ${stack.joinToString("\n")}") }
        } }, 20_000)
        try {
            val result = activity.performAction("castInfo", JSONObject()) as JSONObject
            assertTrue(result.getBoolean("airplay"))
            assertTrue("The paired phone must receive its actual AirPlay code", result.getString("code").matches(Regex("[0-9]{4}")))
            val field = MainActivity::class.java.getDeclaredField("airplay").also { it.isAccessible = true }
            val receiver = field.get(activity) as AirPlayReceiver
            assertTrue(receiver.enabled); assertTrue(receiver.port > 0)
            http.newBuilder().callTimeout(5, TimeUnit.SECONDS).build().newCall(Request.Builder().url("http://127.0.0.1:${receiver.port}/server-info").header("User-Agent", "AirPlay/550.10").header("Connection", "close").header("X-Apple-Session-ID", java.util.UUID.randomUUID().toString()).build()).execute().use {
                assertEquals(200, it.code); val body = it.body!!.bytes(); assertTrue("Actual AirPlay protocol server must answer with a property list", body.size > 100 && (body.copyOfRange(0, minOf(8, body.size)).toString(Charsets.US_ASCII).startsWith("bplist") || body.toString(Charsets.UTF_8).contains("features")))
            }
            receiver.onConnectionInit(); receiver.onConnectionDestroy()
            var pinVisible = false
            instrumentation.runOnMainSync { pinVisible = (AirPlayReceiver::class.java.getDeclaredField("pinDialog").also { it.isAccessible = true }.get(receiver) as android.app.AlertDialog).isShowing }
            assertTrue("Disconnecting the discovery connection must not hide the pairing code", pinVisible)
            val source = InstrumentationRegistry.getArguments().getString("sourceUrl")?.replace("/video.mp4", "/clip.mp4")
            if (source != null) {
                receiver.onVideoPlay(source, 1f)
                until { (activity.performAction("playback", JSONObject()) as JSONObject).optLong("time") > 1000 }
                receiver.onVideoRate(0f); until { !(activity.performAction("playback", JSONObject()) as JSONObject).optBoolean("playing") }
                receiver.onVideoStop(); until { !(activity.performAction("playback", JSONObject()) as JSONObject).optBoolean("open") }
                // Exercise the separate hardware mirror decoder and GL display, not only VLC.
                val extractor = android.media.MediaExtractor()
                try {
                    extractor.setDataSource(source)
                    val index = (0 until extractor.trackCount).first { extractor.getTrackFormat(it).getString(android.media.MediaFormat.KEY_MIME) == "video/avc" }
                    val format = extractor.getTrackFormat(index); extractor.selectTrack(index)
                    val width = format.getInteger(android.media.MediaFormat.KEY_WIDTH); val height = format.getInteger(android.media.MediaFormat.KEY_HEIGHT)
                    receiver.onVideoSize(width.toFloat(), height.toFloat(), width.toFloat(), height.toFloat()); receiver.onMirrorRunning(true)
                    Thread.sleep(500)
                    val config = ByteArrayOutputStream()
                    for (key in listOf("csd-0", "csd-1")) format.getByteBuffer(key)?.let { buffer -> val data = ByteArray(buffer.remaining()); buffer.get(data); config.write(data) }
                    val buffer = java.nio.ByteBuffer.allocate(2 * 1024 * 1024)
                    repeat(40) { n ->
                        buffer.clear(); val count = extractor.readSampleData(buffer, 0)
                        if (count > 0) { val data = ByteArray(count); buffer.get(data); val packet = if (n == 0) config.toByteArray() + data else data; receiver.onVideoData(packet, System.nanoTime(), false); extractor.advance(); Thread.sleep(25) }
                    }
                    val texture = AirPlayReceiver::class.java.getDeclaredField("texture").also { it.isAccessible = true }.get(receiver) as android.view.TextureView
                    Thread.sleep(400)
                    var colours = 0
                    instrumentation.runOnMainSync { texture.getBitmap(64, 36)?.let { frame -> colours = (0 until frame.width step 5).map { frame.getPixel(it, frame.height / 2) }.distinct().size; frame.recycle() } }
                    assertTrue("Hardware mirrored colour bars must reach the TV picture", colours > 3)
                    receiver.onMirrorRunning(false)
                } finally { extractor.release() }
            }
            val bitmap = Bitmap.createBitmap(80, 40, Bitmap.Config.ARGB_8888).also { it.eraseColor(Color.CYAN) }
            val bytes = ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray(); bitmap.recycle()
            activity.performAction("castPhoto", json("bytes" to bytes))
            assertTrue((activity.performAction("playback", JSONObject()) as JSONObject).getBoolean("mirroring"))
            repeat(4) { activity.performAction("rotateCast", JSONObject()); val r = AirPlayReceiver::class.java.getDeclaredField("rotation").also { it.isAccessible = true }.getInt(receiver); assertEquals(((it + 1) * 90) % 360, r) }
            activity.performAction("stopCast", JSONObject())
            assertFalse((activity.performAction("playback", JSONObject()) as JSONObject).getBoolean("open"))
        } finally { watchdog.cancel(); instrumentation.runOnMainSync { activity.finish() } }
    }
    @Test fun selectedPhoneVideoStreamsThroughMemoryAndControlsStayResponsive() {
        val source = InstrumentationRegistry.getArguments().getString("sourceUrl")?.replace("/video.mp4", "/clip.mp4")
        assumeTrue(source != null)
        val activity = activity(); val app = activity.application as YoinkApp
        val remote = PhoneRemote(app, "127.0.0.1", 0) { method, args -> activity.performAction(method, args) }.also { it.start(30_000, true) }
        val origin = remote.origin
        val key = app.store.objectAt("phoneRemote").getString("key")
        // Keep a separate client for protocol requests; consume each body exactly once.
        fun call(method: String, args: JSONObject = JSONObject()): JSONObject = http.newCall(Request.Builder().url("$origin/api").header("X-Yoink-Key", key).post(json("method" to method, "args" to args).toString().toRequestBody("application/json".toMediaType())).build()).execute().use { val body = it.body!!.string(); assertEquals(body, 200, it.code); JSONObject(body).getJSONObject("result") }
        var running = true
        var worker: Thread? = null
        try {
            val file = http.newCall(Request.Builder().url(source!!).build()).execute().use { it.body!!.bytes() }
            val startAt = System.nanoTime()
            val cast = call("castBegin", json("name" to "Phone video fixture", "size" to file.size, "mime" to "video/mp4"))
            val id = cast.getString("id")
            worker = Thread {
                while (running) {
                    runCatching {
                        val r = call("castNext", json("id" to id))
                        if (r.has("id")) http.newCall(Request.Builder().url("$origin/cast/$id/${r.getString("id")}").header("X-Yoink-Key", key).post(file.copyOfRange(r.getInt("offset"), r.getInt("offset") + r.getInt("length")).toRequestBody("application/octet-stream".toMediaType())).build()).execute().use { check(it.code == 200) }
                    }.onFailure { if (running) android.util.Log.e("YoinkTest", "Phone range bridge", it) }
                }
            }.also { it.start() }
            until(40_000) { call("playback").optLong("time") > 1000 }
            val startupMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startAt)
            val p = MainActivity::class.java.getDeclaredField("player").also { it.isAccessible = true }.get(activity) as org.videolan.libvlc.MediaPlayer
            p.media?.let { media -> assertTrue("Cast video must retain working audio", media.stats.playedAbuffers > 0); media.release() }
            val badge = MainActivity::class.java.getDeclaredField("shownResolution").also { it.isAccessible = true }.get(activity) as String
            assertTrue("Actual decoded resolution must be shown", badge.contains(" × "))
            val started = System.nanoTime(); call("control", json("action" to "pause"))
            assertTrue("Controls must remain responsive while phone chunks are in flight", TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started) < 1500)
            android.util.Log.i("YoinkTest", "Phone casting startup=${startupMs}ms control=${TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started)}ms")
            assertFalse(call("playback").getBoolean("playing"))
            call("rotateCast")
            assertTrue(MainActivity::class.java.getDeclaredField("usingTexture").also { it.isAccessible = true }.getBoolean(activity))
            val video = MainActivity::class.java.getDeclaredField("video").also { it.isAccessible = true }.get(activity) as android.view.View
            assertEquals(90f, video.rotation, .01f)
            call("control", json("action" to "seek", "fraction" to .5)); call("control", json("action" to "play")); until { call("playback").optLong("time") > 12000 }
            call("castStop"); assertFalse(call("playback").getBoolean("open"))
        } finally { running = false; remote.stop(); worker?.join(3000); instrumentation.runOnMainSync { activity.finish() } }
    }
}
