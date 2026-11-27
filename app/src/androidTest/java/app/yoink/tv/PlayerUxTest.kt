package app.yoink.tv

import android.app.AlertDialog
import android.content.Intent
import android.view.KeyEvent
import android.view.View
import android.webkit.WebView
import android.widget.ImageButton
import android.widget.LinearLayout
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.videolan.libvlc.MediaPlayer
import java.io.File
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class PlayerUxTest {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private fun activity() = instrumentation.startActivitySync(Intent(instrumentation.targetContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
    @Suppress("UNCHECKED_CAST") private fun <T> field(activity: MainActivity, name: String): T = MainActivity::class.java.getDeclaredField(name).also { it.isAccessible = true }.get(activity) as T
    private fun key(code: Int) { instrumentation.sendKeyDownUpSync(code); Thread.sleep(120) }
    private fun waitUntil(message: String, timeout: Long = 20_000, test: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeout
        while (!test() && System.currentTimeMillis() < deadline) Thread.sleep(100)
        assertTrue(message, test())
    }
    private fun javascript(activity: MainActivity, code: String): String {
        val result = CompletableFuture<String>()
        instrumentation.runOnMainSync { field<WebView>(activity,"web").evaluateJavascript(code, result::complete) }
        return result.get(5,TimeUnit.SECONDS)
    }
    private fun start(activity: MainActivity, url: String, info: JSONObject) {
        val method = MainActivity::class.java.getDeclaredMethod("startPlayback", String::class.java, JSONObject::class.java).also { it.isAccessible = true }
        instrumentation.runOnMainSync { method.invoke(activity, url, info) }
        waitUntil("Native playback must start") { val p = field<MediaPlayer>(activity, "player"); p.isPlaying && p.time > 500 }
    }
    @Test fun sixIconsScanSpeedsCaptionsAndBackChoicesWorkWithTheKeypad() {
        val args = InstrumentationRegistry.getArguments()
        val fixture = args.getString("fixtureUrl"); assumeTrue(fixture != null)
        val activity = activity(); val app = activity.application as YoinkApp
        app.store.update("progress", "ux-player-test", null)
        app.transfers.testAllowLocalStreamSeeds = true
        val job = app.transfers.add(json("uri" to fixture, "name" to "Player UX fixture", "mode" to "stream")); val id = job.getString("id")
        try {
            val url = app.transfers.stream(id).getString("url")
            start(activity, url, json("jobId" to id, "name" to "Player UX test", "key" to "ux-player-test"))
            val p = field<MediaPlayer>(activity, "player")
            val controls = field<LinearLayout>(activity, "controls")
            waitUntil("Play icon must reflect playing state") { field<ImageButton>(activity,"playButton").contentDescription == "Pause" }
            File(activity.getExternalFilesDir(null), "player-ux-controls.png").outputStream().use { instrumentation.uiAutomation.takeScreenshot().compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
            val row = controls.getChildAt(controls.childCount - 1) as LinearLayout
            assertEquals(6, row.childCount)
            assertEquals(listOf("Rewind", "Pause", "Fast forward", "Captions", "Mini player", "Stop stream"), (0 until row.childCount).map { row.getChildAt(it).contentDescription.toString() })
            assertTrue((0 until row.childCount).all { row.getChildAt(it) is ImageButton })
            assertEquals("player-pause", activity.currentFocus?.tag)
            instrumentation.runOnMainSync { p.setTime(10_000) }; Thread.sleep(400)
            key(KeyEvent.KEYCODE_DPAD_RIGHT); assertEquals("player-forward", activity.currentFocus?.tag)
            for (speed in listOf(2,4,8)) { key(KeyEvent.KEYCODE_DPAD_CENTER); assertEquals(speed, activity.performAction("playback", JSONObject()).let { it as JSONObject }.getInt("scanSpeed")) }
            Thread.sleep(650); val forward = p.time; assertTrue("Forward scanning must move the playhead", forward > 10_000)
            key(KeyEvent.KEYCODE_DPAD_LEFT); key(KeyEvent.KEYCODE_DPAD_LEFT); assertEquals("player-rewind", activity.currentFocus?.tag)
            val rewindStart = field<Long>(activity, "scanPosition")
            for (speed in listOf(-2,-4,-8)) { key(KeyEvent.KEYCODE_DPAD_CENTER); assertEquals(speed, (activity.performAction("playback", JSONObject()) as JSONObject).getInt("scanSpeed")) }
            waitUntil("Rewind must move backwards from the position where reverse was selected: start=$rewindStart time=${p.time}", 4000) { p.time < rewindStart - 500 }
            key(KeyEvent.KEYCODE_DPAD_RIGHT); key(KeyEvent.KEYCODE_DPAD_CENTER)
            waitUntil("Play must return to normal playback") { p.isPlaying }
            assertEquals(0, (activity.performAction("playback", JSONObject()) as JSONObject).getInt("scanSpeed"))
            key(KeyEvent.KEYCODE_DPAD_RIGHT); key(KeyEvent.KEYCODE_DPAD_RIGHT); key(KeyEvent.KEYCODE_DPAD_CENTER)
            waitUntil("Captions icon must open captions") { instrumentation.uiAutomation.rootInActiveWindow?.findAccessibilityNodeInfosByText("Captions")?.isNotEmpty() == true }
            key(KeyEvent.KEYCODE_BACK); assertEquals("player-captions", activity.currentFocus?.tag)
            key(KeyEvent.KEYCODE_BACK)
            val dialog = field<AlertDialog>(activity, "leaveDialog")
            assertTrue(dialog.isShowing); assertTrue("Minimise must be the safe default", dialog.getButton(AlertDialog.BUTTON_NEGATIVE).hasFocus())
            key(KeyEvent.KEYCODE_BACK); waitUntil("Cancelling Back keeps watching") { p.isPlaying }
            key(KeyEvent.KEYCODE_BACK); key(KeyEvent.KEYCODE_DPAD_CENTER)
            waitUntil("Minimise keeps the stream alive") { (activity.performAction("playback", JSONObject()) as JSONObject).optBoolean("mini") && p.isPlaying }
            assertNotNull(app.transfers.get(id)); assertEquals(View.GONE, controls.visibility)
            activity.performAction("maximize", JSONObject()); Thread.sleep(200)
            key(KeyEvent.KEYCODE_BACK); key(KeyEvent.KEYCODE_DPAD_RIGHT)
            assertTrue(field<AlertDialog>(activity,"leaveDialog").getButton(AlertDialog.BUTTON_POSITIVE).hasFocus())
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            waitUntil("Stop must close playback and remove the stream") { !(activity.performAction("playback", JSONObject()) as JSONObject).optBoolean("open") && app.transfers.get(id) == null }
            waitUntil("Stop must clear the streaming buffer") { !File(app.cacheDir, "Streams/$id").exists() }
        } finally { app.transfers.remove(id); app.store.update("progress", "ux-player-test", null); instrumentation.runOnMainSync { activity.finish() } }
    }
    @Test fun naturalEndingMarksCompleteAndDeliversTheAutoplayEvent() {
        val source = InstrumentationRegistry.getArguments().getString("sourceUrl"); assumeTrue(source != null)
        val activity = activity(); val app = activity.application as YoinkApp
        app.store.update("progress", "ux-end-test", null)
        val web = field<WebView>(activity, "web")
        try {
            waitUntil("TV interface must load") { javascript(activity,"typeof window.onNative") == "\"function\"" }
            val ready = CompletableFuture<String>()
            instrumentation.runOnMainSync { web.evaluateJavascript("window.uxEnded=null;const original=window.onNative;window.onNative=(name,data)=>{if(name==='ended')window.uxEnded=data;else original(name,data);};", ready::complete) }
            ready.get(5, TimeUnit.SECONDS)
            start(activity, source!!, json("name" to "Ending fixture", "key" to "ux-end-test"))
            val p=field<MediaPlayer>(activity,"player")
            instrumentation.runOnMainSync { p.setTime(p.length-1200) }
            waitUntil("A natural ending must close the player", 15_000) { !(activity.performAction("playback", JSONObject()) as JSONObject).getBoolean("open") }
            assertEquals(1.0, app.store.objectAt("progress").getJSONObject("ux-end-test").getDouble("fraction"), 0.0001)
            val event = CompletableFuture<String>()
            instrumentation.runOnMainSync { web.evaluateJavascript("window.uxEnded&&window.uxEnded.key", event::complete) }
            assertEquals("\"ux-end-test\"",event.get(5,TimeUnit.SECONDS))
        } finally { app.store.update("progress", "ux-end-test", null); instrumentation.runOnMainSync { activity.finish() } }
    }
    @Test fun movieDetailsSelectPlayAndBackRestoresTheCatalogueOnTheTv() {
        val activity = activity()
        try {
            waitUntil("TV interface must load") { javascript(activity,"typeof window.onNative") == "\"function\"" }
            javascript(activity,"navigate('explore');")
            waitUntil("A catalogue title must receive focus", 40_000) { javascript(activity,"document.activeElement.dataset.key||''").startsWith("\"title-") }
            val original = javascript(activity,"document.activeElement.dataset.key")
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            waitUntil("Opening a movie must highlight Play without arrows",40_000) { javascript(activity,"document.activeElement.dataset.key") == "\"detail-play\"" }
            // Capture this Select rather than requesting any real film sources.
            javascript(activity,"window.uxPlaySelected=false;document.addEventListener('click',e=>{if(e.target.closest('[data-key=detail-play]')){e.stopImmediatePropagation();e.preventDefault();window.uxPlaySelected=true;}},true);")
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            assertEquals("true",javascript(activity,"window.uxPlaySelected"))
            key(KeyEvent.KEYCODE_BACK)
            waitUntil("Back must restore the original catalogue title") { javascript(activity,"document.activeElement.dataset.key") == original }
        } finally { instrumentation.runOnMainSync { activity.finish() } }
    }

}
