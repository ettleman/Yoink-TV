package app.yoink.tv

import android.app.AlertDialog
import android.graphics.Color
import android.graphics.SurfaceTexture
import android.media.AudioManager
import android.view.*
import android.widget.*
import io.github.jqssun.airplay.bridge.LogListener
import io.github.jqssun.airplay.bridge.NativeBridge
import io.github.jqssun.airplay.bridge.RaopCallbackHandler
import io.github.jqssun.airplay.discovery.*
import io.github.jqssun.airplay.renderer.VideoRenderer
import java.io.File
import kotlin.math.pow

/** PIN-protected AirPlay, with no saved copies or external companion app. */
class AirPlayReceiver(
    private val activity: MainActivity,
    root: FrameLayout,
    private val play: (String, Float) -> Unit,
    private val control: (String, Float) -> Unit,
    private val mirrorStarted: () -> Unit
) : RaopCallbackHandler, LogListener {
    private val renderer = VideoRenderer(activity)
    private val discovery = NsdServiceManager(activity)
    private val overlay = FrameLayout(activity).also { it.setBackgroundColor(Color.BLACK); it.visibility = View.GONE }
    private val texture = TextureView(activity)
    private val photo = ImageView(activity).also { it.scaleType = ImageView.ScaleType.FIT_CENTER; it.visibility = View.GONE }
    private var surface: Surface? = null
    private var pinDialog: AlertDialog? = null
    @Volatile private var handle = 0L
    @Volatile var port = 0; private set
    @Volatile var pairingCode = ""; private set
    @Volatile var enabled = false; private set
    @Volatile var mirroring = false; private set
    @Volatile private var closed = false
    private var rotation = 0
    private var localPhoto = false
    private var sourceWidth = 1920f
    private var sourceHeight = 1080f
    private val connections = java.util.concurrent.atomic.AtomicInteger()
    init {
        overlay.addView(texture, FrameLayout.LayoutParams(-1, -1))
        overlay.addView(photo, FrameLayout.LayoutParams(-1, -1))
        val buttons = LinearLayout(activity)
        listOf("rotate" to "Rotate picture", "close" to "Stop casting").forEach { (kind, name) ->
            buttons.addView(ImageButton(activity).also { b ->
                b.contentDescription = name; b.setImageDrawable(PlayerGlyph(kind)); b.setPadding(18, 18, 18, 18)
                b.backgroundTintList = android.content.res.ColorStateList.valueOf(0xB0333540.toInt())
                b.setOnClickListener { if (kind == "rotate") rotate() else activity.stopCasting() }
            }, LinearLayout.LayoutParams(64, 64).also { it.setMargins(8, 8, 8, 8) })
        }
        overlay.addView(buttons, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.RIGHT))
        texture.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(st: SurfaceTexture, width: Int, height: Int) { surface = Surface(st).also(renderer::setSurface); fit() }
            override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, width: Int, height: Int) = fit()
            override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean { surface?.let { renderer.clearSurface(it); it.release() }; surface = null; return true }
            override fun onSurfaceTextureUpdated(st: SurfaceTexture) = Unit
        }
        overlay.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> fit() }
        root.addView(overlay, FrameLayout.LayoutParams(-1, -1))
    }
    @Synchronized fun enable() {
        check(!closed)
        if (enabled) { if (!mirroring) onDisplayPin(pairingCode); return }
        val app = activity.application as YoinkApp
        val stored = app.store.objectAt("airplay")
        val mac = stored.optString("device").takeIf { it.length == 12 } ?: ByteArray(6).also { java.security.SecureRandom().nextBytes(it); it[0] = (it[0].toInt() and 0xFE or 2).toByte() }.joinToString("") { "%02x".format(it) }.also { app.store.put("airplay", json("device" to it)) }
        val hw = mac.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        val audio = activity.getSystemService(AudioManager::class.java)
        NativeBridge.nativeSetDefaultStreamValues(audio.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)?.toIntOrNull() ?: 48000, audio.getProperty(AudioManager.PROPERTY_OUTPUT_FRAMES_PER_BUFFER)?.toIntOrNull() ?: 192)
        val h = NativeBridge.nativeInit(this, hw, "Yoink TV", File(app.filesDir, "airplay.pem").path, false, true)
        check(h != 0L) { "AirPlay could not start." }
        handle = h
        try {
            // H.264 is available on the TCL; avoid advertising unsupported HEVC profiles.
            val pin = java.security.SecureRandom().nextInt(10_000)
            pairingCode = "%04d".format(java.util.Locale.ROOT, pin)
            NativeBridge.nativeSetPlist(h, "pin", 10_000 + pin)
            renderer.selectDecoders(1920, 1080, 30, false)
            renderer.setResolution(1920, 1080)
            NativeBridge.nativeSetH265Enabled(h, false)
            NativeBridge.nativeSetCodecs(h, true, true)
            NativeBridge.nativeSetHlsEnabled(h, true)
            NativeBridge.nativeSetDisplaySize(h, 1920, 1080, 30)
            NativeBridge.nativeSetPlist(h, "maxFPS", 30)
            NativeBridge.nativeServerAudioConfigure(h, 120, 95, 0, false, false, false, false, false)
            port = NativeBridge.nativeStart(h, 0)
            check(port > 0) { "AirPlay could not open a local connection." }
            discovery.acquireMulticastLock()
            discovery.register(listOf(
                MdnsService(NativeBridge.nativeGetRaopServiceName(h) ?: "$mac@Yoink TV", "_raop._tcp", port, NativeBridge.nativeGetRaopTxtRecords(h).orEmpty()),
                MdnsService(NativeBridge.nativeGetServerName(h) ?: "Yoink TV", "_airplay._tcp", port, NativeBridge.nativeGetAirplayTxtRecords(h).orEmpty())
            ))
            enabled = true
            onDisplayPin(pairingCode)
        } catch (e: Throwable) { handle = 0; NativeBridge.nativeStop(h); NativeBridge.nativeDestroy(h); discovery.release(); throw e }
    }
    private fun ui(block: () -> Unit) { activity.runOnUiThread { if (!closed) block() } }
    fun showPhoto(bytes: ByteArray) {
        val bounds = android.graphics.BitmapFactory.Options().also { it.inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        require(bounds.outWidth in 1..30000 && bounds.outHeight in 1..30000) { "Unsupported image" }
        val options = android.graphics.BitmapFactory.Options().also { var sample = 1; while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 1920) sample *= 2; it.inSampleSize = sample }
        val bitmap = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) ?: error("Image could not open")
        mirrorStarted(); sourceWidth = bitmap.width.toFloat(); sourceHeight = bitmap.height.toFloat(); localPhoto = true; mirroring = true; rotation = 0; texture.visibility = View.INVISIBLE; photo.setImageBitmap(bitmap); photo.visibility = View.VISIBLE; overlay.visibility = View.VISIBLE; fit(); overlay.getChildAt(2).requestFocus()
    }
    fun rotate() { rotation = (rotation + 90) % 360; fit() }
    private fun fit() {
        val width = overlay.width.toFloat(); val height = overlay.height.toFloat()
        if (width <= 0 || height <= 0) return
        val scale = if (rotation % 180 == 0) minOf(width / sourceWidth, height / sourceHeight) else minOf(width / sourceHeight, height / sourceWidth)
        val target = if (localPhoto) photo else texture
        val w = (sourceWidth * scale).toInt().coerceAtLeast(1); val h = (sourceHeight * scale).toInt().coerceAtLeast(1)
        if (target.layoutParams.width != w || target.layoutParams.height != h) target.layoutParams = FrameLayout.LayoutParams(w, h, Gravity.CENTER)
        target.rotation = rotation.toFloat(); target.scaleX = 1f; target.scaleY = 1f
    }
    fun hideMirror() { localPhoto = false; mirroring = false; photo.setImageDrawable(null); photo.visibility = View.GONE; texture.visibility = View.VISIBLE; overlay.visibility = View.GONE; renderer.stopSession() }
    fun updatePlayback(position: Float, duration: Float, rate: Float, ready: Boolean) { synchronized(this) { if (handle != 0L && enabled) NativeBridge.nativeUpdatePlaybackInfo(handle, position, duration, rate, ready) } }
    fun close() {
        synchronized(this) { if (closed) return; closed = true; enabled = false }
        pinDialog?.dismiss(); photo.setImageDrawable(null); overlay.visibility = View.GONE; (overlay.parent as? android.view.ViewGroup)?.removeView(overlay)
        discovery.release()
        (activity.application as YoinkApp).io.execute { synchronized(this) { val h = handle; handle = 0; if (h != 0L) { NativeBridge.nativeStop(h); NativeBridge.nativeDestroy(h) } }; renderer.release() }
    }
    override fun onLog(msg: String) { android.util.Log.d("YoinkAirPlay", msg) }
    override fun onVideoData(data: ByteArray, ntpTimeNs: Long, isH265: Boolean) { if (!closed) renderer.feedFrame(data, ntpTimeNs, isH265) }
    override fun onVideoSize(srcW: Float, srcH: Float, w: Float, h: Float) { if (w <= 0 || h <= 0 || closed) return; renderer.setResolution(w.toInt(), h.toInt()); ui { pinDialog?.dismiss(); if (!mirroring) { mirrorStarted(); rotation = 0 }; sourceWidth = w; sourceHeight = h; localPhoto = false; mirroring = true; photo.visibility = View.GONE; texture.visibility = View.VISIBLE; overlay.visibility = View.VISIBLE; fit(); overlay.getChildAt(2).requestFocus() } }
    override fun onMirrorRunning(running: Boolean) { if (running) renderer.startSession() else ui { if (!localPhoto) hideMirror() } }
    override fun onVideoPlay(location: String, startPositionSeconds: Float) = ui { pinDialog?.dismiss(); hideMirror(); play(location, startPositionSeconds) }
    override fun onVideoScrub(positionSeconds: Float) = ui { control("seek", positionSeconds) }
    override fun onVideoRate(rate: Float) = ui { control("rate", rate) }
    override fun onVideoStop() = ui { control("stop", 0f) }
    override fun onVideoSessionPoll() = Unit
    override fun onAudioFormat(ct: Int, spf: Int, usingScreen: Boolean) { synchronized(this) { if (handle != 0L && !closed) { NativeBridge.nativeServerAudioFormat(handle, ct, spf); NativeBridge.nativeServerAudioStart(handle) } }; ui { pinDialog?.dismiss() } }
    override fun onAudioTeardown() { synchronized(this) { if (handle != 0L && !closed) NativeBridge.nativeServerAudioStop(handle) } }
    override fun onClientVolume(db: Float) { synchronized(this) { if (handle != 0L && !closed) NativeBridge.nativeServerAudioSetClientGain(handle, if (db <= -144) 0f else 10.0.pow(db / 20.0).toFloat()) } }
    override fun onClientVolumeQuery() = 0f
    override fun onConnectionInit() { connections.incrementAndGet() }
    override fun onConnectionDestroy() { if (connections.updateAndGet { (it - 1).coerceAtLeast(0) } == 0) { onAudioTeardown(); ui { if (!localPhoto) hideMirror(); control("stop", 0f) } } }
    override fun onConnectionReset(reason: Int) = Unit
    override fun onDisplayPin(pin: String) = ui { pinDialog?.dismiss(); pinDialog = AlertDialog.Builder(activity).setTitle("AirPlay code: $pin").setMessage("Enter $pin as the AirPlay password on your device. This code stays visible until casting starts.").setOnCancelListener { activity.stopCasting() }.setNegativeButton("Cancel AirPlay") { _, _ -> activity.stopCasting() }.show() }
    override fun onMetadata(data: ByteArray) = Unit
    override fun onCoverArt(data: ByteArray) = Unit
    override fun onProgress(start: Long, curr: Long, end: Long) = Unit
    override fun onDacpId(dacpId: String, activeRemote: String) = Unit
}
