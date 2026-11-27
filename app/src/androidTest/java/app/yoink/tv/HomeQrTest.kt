package app.yoink.tv

import android.content.Intent
import android.view.KeyEvent
import android.webkit.WebView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class HomeQrTest {
    @Test fun homeQrStaysPinnedEnlargesWithTheKeypadAndScans() {
        val i = InstrumentationRegistry.getInstrumentation()
        val activity = i.startActivitySync(Intent(i.targetContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
        val web = MainActivity::class.java.getDeclaredField("web").also { it.isAccessible = true }.get(activity) as WebView
        fun js(code: String): String { val result = CompletableFuture<String>(); i.runOnMainSync { web.evaluateJavascript(code, result::complete) }; return result.get(5, TimeUnit.SECONDS) }
        fun waitFor(check: () -> Boolean) { val end = System.currentTimeMillis() + 20_000; while (System.currentTimeMillis() < end) { if (check()) return; Thread.sleep(100) }; assertTrue("Home QR did not reach its expected state", check()) }
        try {
            waitFor { js("Boolean(document.querySelector('#homeRemoteQrImage')?.naturalWidth&& !document.querySelector('#homeRemoteQr').hidden)") == "true" }
            assertEquals("66", js("document.querySelector('#homeRemoteQrCard').getBoundingClientRect().width"))
            js("document.querySelector('[data-tab=home]').focus()")
            i.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_LEFT)
            waitFor { js("document.activeElement.id") == "\"homeRemoteQr\"" }
            waitFor { js("document.querySelector('#homeRemoteQrCard').getBoundingClientRect().width>=219") == "true" }
            Thread.sleep(300) // Allow the final enlarged QR to reach the display compositor.
            val bitmap = i.uiAutomation.takeScreenshot()
            val pixels = IntArray(bitmap.width * bitmap.height)
            bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            val source = com.google.zxing.RGBLuminanceSource(bitmap.width, bitmap.height, pixels)
            val decoded = com.google.zxing.qrcode.QRCodeReader().decode(com.google.zxing.BinaryBitmap(com.google.zxing.common.HybridBinarizer(source)), mapOf(com.google.zxing.DecodeHintType.TRY_HARDER to true))
            bitmap.recycle()
            assertEquals("The persistent Home QR must pair with this TV", activity.remoteInfo().getString("url"), decoded.text)
            i.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_RIGHT)
            waitFor { js("document.activeElement.dataset.tab") == "\"home\"" }
            waitFor { js("document.querySelector('#homeRemoteQrCard').getBoundingClientRect().width<=67") == "true" }
            js("document.querySelector('main').scrollTop=99999")
            assertEquals("true", js("document.querySelector('#homeRemoteQr').getBoundingClientRect().top<=10"))
            waitFor { js("Boolean(document.querySelector('#homeSearch'))") == "true" }
            js("focusElement(document.querySelector('#homeSearch'))")
            assertEquals("0", js("main.scrollTop"))
            i.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_UP)
            assertEquals("0", js("main.scrollTop"))
            assertEquals("The entire logo must be visible after returning to the top", "true", js("document.querySelector('.brand').getBoundingClientRect().top>=main.getBoundingClientRect().top"))
            js("navigate('explore')")
            waitFor { js("document.querySelector('#homeRemoteQr').hidden") == "true" }
            js("navigate('home')")
            waitFor { js("document.querySelector('#homeRemoteQr').hidden") == "false" }
        } finally { i.runOnMainSync { activity.finish() } }
    }
}
