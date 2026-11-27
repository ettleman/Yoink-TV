package app.yoink.tv

import android.app.*
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.*
import android.view.*
import android.webkit.*
import android.widget.*
import org.json.JSONArray
import org.json.JSONObject
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import org.videolan.libvlc.util.VLCVideoLayout
import java.io.ByteArrayInputStream
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

class MainActivity : Activity() {
    private val app get() = application as YoinkApp
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var root: FrameLayout
    private lateinit var web: WebView
    private lateinit var videoFrame: FrameLayout
    private lateinit var video: VLCVideoLayout
    private lateinit var controls: LinearLayout
    private lateinit var title: TextView
    private lateinit var timing: TextView
    private lateinit var seek: SeekBar
    private lateinit var playButton: ImageButton
    private lateinit var rewindButton: ImageButton
    private lateinit var forwardButton: ImageButton
    private lateinit var captionsButton: ImageButton
    private lateinit var scanLabel: TextView
    private var leaveDialog: AlertDialog? = null
    private var scanDirection = 0
    private var scanSpeed = 0
    private var scanPosition = 0L
    private var scanAt = 0L
    private var lastPlayerButton: View? = null
    private val scanTick = object : Runnable {
        override fun run() {
            val p = player ?: return
            if (!playerOpen || scanSpeed == 0) return
            val now = SystemClock.elapsedRealtime()
            val wanted = scanPosition + (now - scanAt) * scanSpeed * scanDirection
            scanAt = now
            scanPosition = wanted.coerceIn(0L, (p.length - 250).coerceAtLeast(0))
            p.setTime(scanPosition, false)
            if (wanted != scanPosition) finishScan() else handler.postDelayed(this, 500)
        }
    }
    private var vlc: LibVLC? = null
    private var player: MediaPlayer? = null
    private var mediaInfo = JSONObject()
    private var mini = false
    private var playerOpen = false
    @Volatile private var tvVisible = false
    @Volatile private var remoteClosed = false
    private var phoneRemote: PhoneRemote? = null
    private var pairingDialog: AlertDialog? = null
    private var resumeAt = 0L
    private var wasPlaying = false
    private var dragging = false
    private var lastSaved = 0L
    private val generation = AtomicInteger()
    private val hideControls = Runnable { if (player?.isPlaying == true && hasWindowFocus()) controls.visibility = View.GONE }
    private val ticker = object : Runnable {
        override fun run() {
            player?.let { p ->
                if (playerOpen) {
                    timing.text = "${clock(p.time)} / ${clock(p.length)}"
                    if (!dragging) seek.progress = if (p.length > 0) (p.time * 1000 / p.length).toInt() else 0
                    updatePlayIcon()
                    if (System.currentTimeMillis() - lastSaved > 5000) saveProgress()
                }
            }
            handler.postDelayed(this, 500)
        }
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        root = FrameLayout(this).also { it.setBackgroundColor(Color.BLACK) }; setContentView(root)
        web = WebView(this).also {
            it.setBackgroundColor(Color.TRANSPARENT)
            it.settings.javaScriptEnabled = true
            it.settings.domStorageEnabled = false
            it.settings.allowFileAccess = false
            it.settings.allowContentAccess = false
            it.settings.mediaPlaybackRequiresUserGesture = true
            it.settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            it.isFocusable = true; it.isFocusableInTouchMode = true
            it.addJavascriptInterface(Bridge(), "Yoink")
            it.webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = request.url.host != "yoink.local"
                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                    if (request.url.host == "yoink.local") {
                        val path = request.url.path.orEmpty().removePrefix("/").ifBlank { "index.html" }
                        if (path.contains("..")) return denied()
                        return runCatching { WebResourceResponse(when { path.endsWith(".js") -> "application/javascript"; path.endsWith(".css") -> "text/css"; path.endsWith(".svg") -> "image/svg+xml"; else -> "text/html" }, "UTF-8", assets.open(path)) }.getOrElse { denied() }
                    }
                    return if (request.isForMainFrame || request.url.scheme != "https") denied() else null
                }
                override fun onPageFinished(view: WebView, url: String) {
                    intent.data?.takeIf { it.scheme == "magnet" }?.let { emit("link", json("url" to it.toString())); intent.data = null }
                }
            }
        }
        WebView.setWebContentsDebuggingEnabled(BuildConfig.DEBUG)
        root.addView(web, FrameLayout.LayoutParams(-1, -1))
        createVideo()
        web.loadUrl("https://yoink.local/index.html")
        handler.post(ticker)
        app.io.execute { runCatching { remoteInfo() } }
    }
    private fun denied() = WebResourceResponse("text/plain", "UTF-8", 403, "Blocked", emptyMap(), ByteArrayInputStream(ByteArray(0)))
    private fun createVideo() {
        videoFrame = FrameLayout(this).also { it.visibility = View.GONE; it.setBackgroundColor(Color.BLACK) }
        video = VLCVideoLayout(this)
        videoFrame.addView(video, FrameLayout.LayoutParams(-1, -1))
        controls = LinearLayout(this).also { it.orientation = LinearLayout.VERTICAL; it.setPadding(dp(24), dp(18), dp(24), dp(18)); it.background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0x33080B10, 0xF0080B10.toInt())) }
        title = label("", 21f)
        controls.addView(title)
        timing = label("", 13f).also { it.setTextColor(0xFFCACDD7.toInt()) }
        controls.addView(timing)
        seek = SeekBar(this).also {
            it.id = View.generateViewId(); it.max = 1000
            it.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onStartTrackingTouch(bar: SeekBar) { finishScan(true); dragging = true; handler.removeCallbacks(hideControls) }
                override fun onStopTrackingTouch(bar: SeekBar) { dragging = false; player?.let { p -> if (p.length > 0) p.setTime(p.length * bar.progress / 1000) }; showControls() }
                override fun onProgressChanged(bar: SeekBar, value: Int, fromUser: Boolean) { if (fromUser && !dragging) player?.let { p -> if (p.length > 0) p.setTime(p.length * value / 1000) } }
            })
        }
        controls.addView(seek, LinearLayout.LayoutParams(-1, dp(32)))
        scanLabel = label("", 13f).also { it.setTextColor(0xFFA5EBD8.toInt()); it.visibility = View.GONE }
        controls.addView(scanLabel)
        val row = LinearLayout(this).also { it.gravity = Gravity.CENTER; it.setPadding(0, dp(12), 0, 0) }
        rewindButton = iconButton("rewind", "Rewind") { cycleScan(-1) }
        playButton = iconButton("pause", "Pause") { togglePlay() }
        forwardButton = iconButton("forward", "Fast forward") { cycleScan(1) }
        captionsButton = iconButton("captions", "Captions") { captionMenu() }
        val miniButton = iconButton("mini", "Mini player") { setMini(true) }
        val closeButton = iconButton("close", "Stop stream") { stopPlayback() }
        val buttons = listOf(rewindButton, playButton, forwardButton, captionsButton, miniButton, closeButton)
        buttons.forEachIndexed { i, button ->
            row.addView(button)
            button.nextFocusLeftId = buttons[(i - 1).coerceAtLeast(0)].id
            button.nextFocusRightId = buttons[(i + 1).coerceAtMost(buttons.lastIndex)].id
            button.nextFocusUpId = seek.id; button.nextFocusDownId = button.id
        }
        seek.nextFocusDownId = playButton.id; seek.nextFocusUpId = seek.id
        seek.setOnKeyListener { _, code, event ->
            if (code !in listOf(KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT)) false
            else { if (event.action == KeyEvent.ACTION_DOWN) jump(if (code == KeyEvent.KEYCODE_DPAD_LEFT) -10_000 else 10_000); true }
        }
        controls.addView(row)
        videoFrame.addView(controls, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        videoFrame.setOnTouchListener { _, event -> if (event.action == android.view.MotionEvent.ACTION_DOWN) { if (mini) setMini(false) else showControls(); true } else false }
        root.addView(videoFrame, FrameLayout.LayoutParams(-1, -1))
    }
    private fun label(text: String, size: Float) = TextView(this).also { it.text = text; it.textSize = size; it.setTextColor(Color.WHITE) }
    private fun iconButton(kind: String, name: String, action: () -> Unit) = ImageButton(this).also { button ->
        button.id = View.generateViewId(); button.tag = "player-$kind"
        button.contentDescription = name; button.tooltipText = name
        button.setImageDrawable(PlayerGlyph(kind)); button.scaleType = ImageView.ScaleType.FIT_CENTER
        button.isFocusable = true; button.isFocusableInTouchMode = true
        button.setPadding(dp(16), dp(16), dp(16), dp(16))
        val normal = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0x30FFFFFF, 0x12FFFFFF)).also { it.cornerRadius = dp(30).toFloat(); it.setStroke(dp(1), 0x40FFFFFF) }
        val focused = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0x55FFFFFF, 0x25FFFFFF)).also { it.cornerRadius = dp(30).toFloat(); it.setStroke(dp(2), 0xFFA5EBD8.toInt()) }
        button.background = android.graphics.drawable.StateListDrawable().also { it.addState(intArrayOf(android.R.attr.state_focused), focused); it.addState(intArrayOf(android.R.attr.state_pressed), focused); it.addState(intArrayOf(), normal) }
        button.setOnClickListener { action(); showControls() }
        button.setOnFocusChangeListener { _, focus -> if (focus) { lastPlayerButton = button; showControls() } }
        button.layoutParams = LinearLayout.LayoutParams(dp(60), dp(60)).also { it.setMargins(dp(7), 0, dp(7), 0) }
    }
    private fun updatePlayIcon() {
        val name = if (player?.isPlaying == true && scanSpeed == 0) "Pause" else "Play"
        if (playButton.contentDescription != name) {
            playButton.contentDescription = name; playButton.tooltipText = name
            playButton.setImageDrawable(PlayerGlyph(name.lowercase()))
        }
    }
    private fun cycleScan(direction: Int) {
        val p = player ?: return
        if (!p.isSeekable || p.length <= 0) { Toast.makeText(this, "This stream cannot be rewound or fast-forwarded.", Toast.LENGTH_SHORT).show(); return }
        val wasScanning = scanSpeed != 0
        scanSpeed = if (scanDirection == direction) when (scanSpeed) { 2 -> 4; 4 -> 8; else -> 2 } else 2
        scanDirection = direction
        if (!wasScanning) scanPosition = p.time.coerceAtLeast(0)
        scanAt = SystemClock.elapsedRealtime(); p.pause()
        handler.removeCallbacks(scanTick); handler.postDelayed(scanTick, 500)
        scanLabel.text = "${if (direction < 0) "Rewind" else "Fast forward"} · ${scanSpeed}×"; scanLabel.visibility = View.VISIBLE
        rewindButton.contentDescription = if (direction < 0) "Rewind, ${scanSpeed} times speed" else "Rewind"
        forwardButton.contentDescription = if (direction > 0) "Fast forward, ${scanSpeed} times speed" else "Fast forward"
        updatePlayIcon(); showControls(); (if (direction < 0) rewindButton else forwardButton).requestFocus()
    }
    private fun finishScan(resume: Boolean = false) {
        val active = scanSpeed != 0
        handler.removeCallbacks(scanTick); scanSpeed = 0; scanDirection = 0
        scanLabel.visibility = View.GONE
        rewindButton.contentDescription = "Rewind"; forwardButton.contentDescription = "Fast forward"
        if (active && resume) player?.play()
        updatePlayIcon()
    }
    private fun leavePlayer() {
        if (!playerOpen || leaveDialog?.isShowing == true) return
        val resume = player?.isPlaying == true || scanSpeed != 0
        finishScan(); player?.pause(); handler.removeCallbacks(hideControls)
        var stopped = false
        leaveDialog = AlertDialog.Builder(this).setTitle("Leave the player?")
            .setMessage("Keep watching in the mini player, or stop the stream and clear its buffer.")
            .setNegativeButton("Minimise") { _, _ -> setMini(true) }
            .setPositiveButton("Stop stream") { _, _ -> stopped = true; stopPlayback() }
            .create().also { dialog ->
                dialog.setOnShowListener {
                    val minimise = dialog.getButton(AlertDialog.BUTTON_NEGATIVE); val stop = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                    minimise.nextFocusRightId = stop.id; minimise.nextFocusLeftId = minimise.id
                    stop.nextFocusLeftId = minimise.id; stop.nextFocusRightId = stop.id
                    minimise.requestFocus()
                }
                dialog.setOnDismissListener {
                    leaveDialog = null
                    if (!stopped && !remoteClosed && tvVisible && playerOpen) { if (resume) player?.play(); if (!mini) { showControls(); (lastPlayerButton ?: playButton).requestFocus() } }
                }
                dialog.show()
            }
    }
    private fun dismissLeaveDialog() {
        leaveDialog?.setOnDismissListener(null); leaveDialog?.dismiss(); leaveDialog = null
    }
    private fun captionMenu() {
        val p = player ?: return
        finishScan(true); handler.removeCallbacks(hideControls)
        val tracks = p.spuTracks.orEmpty().filter { it.id >= 0 }
        val ids = listOf(-1) + tracks.map { it.id }
        AlertDialog.Builder(this).setTitle("Captions")
            .setSingleChoiceItems((listOf("Off") + tracks.map { it.name }).toTypedArray(), ids.indexOf(p.spuTrack)) { d, i -> p.setSpuTrack(ids[i]); d.dismiss() }
            .setNeutralButton("Find subtitles") { _, _ -> onlineSubtitles() }
            .setPositiveButton("More options") { _, _ -> trackMenu() }
            .setNegativeButton("Close", null)
            .create().also { d -> d.setOnDismissListener { if (playerOpen && !mini) { showControls(); captionsButton.requestFocus() } }; d.show() }
    }
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
    private fun startPlayback(url: String, info: JSONObject) {
        val uri = Uri.parse(url)
        require(uri.scheme in listOf("http", "https", "rtsp", "rtmp")) { "Unsupported video address." }
        finishScan(); dismissLeaveDialog()
        saveProgress()
        val previousJob = mediaInfo.optString("jobId")
        if (previousJob.isNotBlank() && previousJob != info.optString("jobId")) app.transfers.get(previousJob)?.snapshot()?.takeIf { it.optString("mode") == "stream" && it.optString("state") != "complete" }?.let { app.transfers.pause(previousJob) }
        player?.stop()
        if (vlc == null) {
            vlc = LibVLC(this, arrayListOf("--network-caching=2500", "--file-caching=1200", "--aout=opensles", "--no-audio-time-stretch", "--stats"))
            player = MediaPlayer(vlc!!).also { it.attachViews(video, null, true, false); it.setVideoTitleDisplay(0, 0) }
        }
        mediaInfo = JSONObject(info.toString())
        val saved = app.store.objectAt("progress").optJSONObject(progressKey())
        resumeAt = saved?.optLong("time")?.takeIf { saved.optDouble("fraction") < 0.97 } ?: 0
        val media = Media(vlc!!, uri).also { it.setHWDecoderEnabled(true, false); it.addOption(":http-reconnect"); it.addOption(":network-caching=2500") }
        player!!.media = media; media.release()
        player!!.setEventListener { event ->
            when (event.type) {
                MediaPlayer.Event.Playing -> { updatePlayIcon(); title.text = mediaInfo.optString("name", "Now playing"); if (resumeAt > 0) { player?.setTime(resumeAt); resumeAt = 0 }; showControls() }
                MediaPlayer.Event.Paused -> updatePlayIcon()
                MediaPlayer.Event.Buffering -> if (event.buffering < 100) { title.text = "${mediaInfo.optString("name", "Video")} · Buffering ${event.buffering.toInt()}%"; controls.visibility = View.VISIBLE } else title.text = mediaInfo.optString("name", "Now playing")
                MediaPlayer.Event.EncounteredError -> { emit("playbackError", json("message" to "This source could not be played. Choose another source from the sources panel.")); stopPlayback() }
                MediaPlayer.Event.EndReached -> { saveProgress(true); val previous = JSONObject(mediaInfo.toString()); stopPlayback(false); emit("ended", previous) }
            }
        }
        playerOpen = true; mini = false
        videoFrame.visibility = View.VISIBLE
        setMini(false)
        player!!.play()
        showControls(); playButton.requestFocus()
        emit("playing", info)
    }
    private fun setMini(value: Boolean) {
        if (!playerOpen) return
        if (value) finishScan(true)
        mini = value
        videoFrame.layoutParams = if (mini) FrameLayout.LayoutParams(dp(280), dp(158), Gravity.BOTTOM or Gravity.RIGHT).also { it.setMargins(dp(18), dp(18), dp(20), dp(20)) } else FrameLayout.LayoutParams(-1, -1)
        controls.visibility = if (mini) View.GONE else View.VISIBLE
        web.visibility = if (mini) View.VISIBLE else View.INVISIBLE
        videoFrame.post { player?.updateVideoSurfaces() }
        if (mini) web.requestFocus() else playButton.requestFocus()
        emit("playerMode", json("mode" to if (mini) "mini" else "full"))
    }
    private fun progressKey(): String = mediaInfo.optString("key").ifBlank { mediaInfo.optJSONObject("meta")?.optString("id").orEmpty() + ":${mediaInfo.optInt("season")}:${mediaInfo.optInt("episode")}" }.ifBlank { mediaInfo.optString("url") }
    private fun saveProgress(finished: Boolean = false) {
        val p = player ?: return
        if (!playerOpen || p.length <= 0 || p.time < 0) return
        lastSaved = System.currentTimeMillis()
        val record = JSONObject(mediaInfo.toString()).put("time", if (finished) p.length else p.time).put("length", p.length).put("fraction", if (finished) 1.0 else p.time.toDouble() / p.length).put("updated", lastSaved)
        app.store.update("progress", progressKey(), record)
    }
    private fun stopPlayback(save: Boolean = true) {
        generation.incrementAndGet()
        finishScan(); dismissLeaveDialog()
        if (save) saveProgress()
        val job = mediaInfo.optString("jobId")
        app.transfers.get(job)?.snapshot()?.takeIf { it.optString("mode") == "stream" && it.optString("state") != "complete" }?.let { app.transfers.pause(job) }
        playerOpen = false; player?.stop(); videoFrame.visibility = View.GONE; web.visibility = View.VISIBLE; web.requestFocus()
        emit("playerMode", json("mode" to "closed"))
        if (save) emit("stopped", JSONObject())
    }
    private fun togglePlay() { if (scanSpeed != 0) finishScan(true) else player?.let { if (it.isPlaying) it.pause() else it.play() }; updatePlayIcon(); showControls() }
    private fun jump(delta: Long) { finishScan(true); player?.let { if (it.isSeekable) it.setTime((it.time + delta).coerceIn(0L, it.length.coerceAtLeast(0))) }; showControls() }
    private fun showControls() { if (!playerOpen || mini) return; controls.visibility = View.VISIBLE; handler.removeCallbacks(hideControls); handler.postDelayed(hideControls, 4500) }
    private fun trackMenu() {
        val p = player ?: return
        handler.removeCallbacks(hideControls)
        val options = arrayOf("Audio track", "Subtitles", "Playback speed", "Subtitle timing", "Find English subtitles", "Open subtitle link", "Change source")
        AlertDialog.Builder(this).setTitle("Playback settings").setItems(options) { _, index ->
            when (index) {
                0 -> { val tracks = p.audioTracks ?: emptyArray(); AlertDialog.Builder(this).setTitle("Audio track").setSingleChoiceItems(tracks.map { it.name }.toTypedArray(), tracks.indexOfFirst { it.id == p.audioTrack }) { d, i -> p.setAudioTrack(tracks[i].id); d.dismiss() }.setNegativeButton("Close", null).show() }
                1 -> { val tracks = p.spuTracks ?: emptyArray(); AlertDialog.Builder(this).setTitle("Subtitles").setSingleChoiceItems(tracks.map { it.name }.toTypedArray(), tracks.indexOfFirst { it.id == p.spuTrack }) { d, i -> p.setSpuTrack(tracks[i].id); d.dismiss() }.setNegativeButton("Close", null).show() }
                2 -> { val rates = floatArrayOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f); AlertDialog.Builder(this).setTitle("Playback speed").setSingleChoiceItems(rates.map { "${it}×" }.toTypedArray(), rates.indexOfFirst { it == p.rate }) { d, i -> finishScan(true); p.rate = rates[i]; d.dismiss() }.show() }
                3 -> AlertDialog.Builder(this).setTitle("Subtitle timing").setItems(arrayOf("0.5s earlier", "Reset", "0.5s later")) { _, i -> p.setSpuDelay(if (i == 1) 0 else p.spuDelay + if (i == 0) -500_000 else 500_000) }.show()
                4 -> onlineSubtitles()
                5 -> {
                    val input = EditText(this).also { it.hint = "https://…/captions.srt"; it.inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI }
                    AlertDialog.Builder(this).setTitle("Open subtitle link").setView(input).setNegativeButton("Cancel", null).setPositiveButton("Open") { _, _ ->
                        val uri = Uri.parse(input.text.toString().trim())
                        if (uri.scheme in listOf("https", "http")) p.addSlave(org.videolan.libvlc.interfaces.IMedia.Slave.Type.Subtitle, uri, true) else Toast.makeText(this, "Enter a web address for an SRT, VTT or ASS subtitle.", Toast.LENGTH_LONG).show()
                    }.show()
                }
                6 -> { setMini(true); emit("sources", mediaInfo) }
            }
        }.setNegativeButton("Close", null).show()
    }
    private fun onlineSubtitles() {
        val id = mediaInfo.optJSONObject("meta")?.optString("id").orEmpty()
        if (!id.matches(Regex("tt[0-9]+"))) { Toast.makeText(this, "Open a film or episode from Explore to find matching subtitles.", Toast.LENGTH_LONG).show(); return }
        val key = if (mediaInfo.optInt("episode") > 0) "series/$id:${mediaInfo.optInt("season")}:${mediaInfo.optInt("episode")}" else "movie/$id"
        val dialog = AlertDialog.Builder(this).setTitle("Finding English subtitles…").setMessage("Checking for matching subtitle tracks.").setNegativeButton("Cancel", null).show()
        val forMedia = mediaInfo.toString()
        app.io.execute {
            try {
                val rows = JSONObject(app.catalog.text("https://opensubtitles-v3.strem.io/subtitles/$key.json")).optJSONArray("subtitles")?.objects()?.filter {
                    val uri = Uri.parse(it.optString("url")); val host = uri.host.orEmpty()
                    it.optString("lang") in listOf("en", "eng") && uri.scheme == "https" && (host == "strem.io" || host.endsWith(".strem.io") || host == "opensubtitles.org" || host.endsWith(".opensubtitles.org"))
                }?.distinctBy { it.optString("id") }?.take(80) ?: emptyList()
                runOnUiThread {
                    if (!dialog.isShowing || mediaInfo.toString() != forMedia) return@runOnUiThread
                    dialog.dismiss()
                    if (rows.isEmpty()) Toast.makeText(this, "No online English subtitles found. Included tracks are available under Subtitles.", Toast.LENGTH_LONG).show()
                    else AlertDialog.Builder(this).setTitle("English subtitles").setItems(rows.mapIndexed { i, row -> row.optString("subtitleFileName").ifBlank { row.optString("movieReleaseName").ifBlank { "English track ${i + 1}" } } }.toTypedArray()) { _, index -> player?.addSlave(org.videolan.libvlc.interfaces.IMedia.Slave.Type.Subtitle, Uri.parse(rows[index].getString("url")), true) }.setNegativeButton("Close", null).show()
                }
            } catch (error: Exception) { runOnUiThread { if (dialog.isShowing) { dialog.dismiss(); Toast.makeText(this, "Subtitle lookup is unavailable. Try again or open a subtitle link.", Toast.LENGTH_LONG).show() } } }
        }
    }
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_BACK -> { if (Build.VERSION.SDK_INT >= 30 && window.decorView.rootWindowInsets?.isVisible(WindowInsets.Type.ime()) == true) { getSystemService(android.view.inputmethod.InputMethodManager::class.java).hideSoftInputFromWindow(web.windowToken, 0); return true }; if (playerOpen && !mini) leavePlayer() else emit("back", JSONObject()); return true }
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> { togglePlay(); if (playerOpen && !mini) playButton.requestFocus(); return true }
                KeyEvent.KEYCODE_MEDIA_PLAY -> { finishScan(); player?.play(); showControls(); return true }
                KeyEvent.KEYCODE_MEDIA_PAUSE -> { finishScan(); player?.pause(); showControls(); return true }
                KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> { if (event.repeatCount == 0) cycleScan(1); return true }
                KeyEvent.KEYCODE_MEDIA_REWIND -> { if (event.repeatCount == 0) cycleScan(-1); return true }
                KeyEvent.KEYCODE_MENU -> { if (playerOpen && !mini) trackMenu() else emit("menu", JSONObject()); return true }
            }
            if (playerOpen && !mini && controls.visibility != View.VISIBLE && event.keyCode in listOf(KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER)) {
                showControls(); playButton.requestFocus()
                when (event.keyCode) { KeyEvent.KEYCODE_DPAD_LEFT -> jump(-10_000); KeyEvent.KEYCODE_DPAD_RIGHT -> jump(10_000); KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> togglePlay(); else -> playButton.requestFocus() }
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }
    private fun emit(name: String, value: Any) = runOnUiThread { web.evaluateJavascript("window.onNative&&window.onNative(${JSONObject.quote(name)},${value})", null) }
    private fun state() = json("favorites" to app.store.objectAt("favorites"), "episodeSaves" to app.store.objectAt("episodeSaves"), "seen" to app.store.objectAt("seen"), "progress" to app.store.objectAt("progress"), "playlists" to app.store.arrayAt("playlists"), "carousels" to app.store.arrayAt("carousels"), "transfers" to app.transfers.list(), "settings" to app.store.settings(), "freeSpace" to app.transfers.directory.usableSpace, "tvActive" to tvVisible, "version" to BuildConfig.VERSION_NAME, "device" to "${Build.MANUFACTURER} ${Build.MODEL}", "abis" to JSONArray(Build.SUPPORTED_ABIS.toList()))
    inner class Bridge {
        @JavascriptInterface fun request(id: String, method: String, input: String) {
            if (input.length > 1_000_000 || id.length > 100) return
            app.io.execute {
                try {
                    val args = JSONObject(input)
                    val result = performAction(method, args)
                    runOnUiThread { web.evaluateJavascript("window.resolveNative&&window.resolveNative(${JSONObject.quote(id)},${result},null)", null) }
                } catch (e: Throwable) {
                    android.util.Log.e("Yoink", "Action failed: $method", e)
                    runOnUiThread { web.evaluateJavascript("window.resolveNative&&window.resolveNative(${JSONObject.quote(id)},null,${JSONObject.quote(e.message ?: "Something went wrong. Please try again.")})", null) }
                }
            }
        }
    }
    internal fun performAction(method: String, args: JSONObject): Any = when (method) {
        "state" -> state()
        "phoneRemote" -> { runOnUiThread { showPhoneRemote() }; json("ok" to true) }
        "control" -> onMain {
            when (args.getString("action")) {
                "toggle" -> togglePlay()
                "play" -> { finishScan(); player?.play() }
                "pause" -> { finishScan(); player?.pause() }
                "skip" -> jump(args.optLong("seconds").coerceIn(-60, 60) * 1000)
                "seek" -> { finishScan(true); player?.let { p -> if (p.isSeekable) p.setTime((p.length * args.getDouble("fraction").coerceIn(0.0, 1.0)).toLong()) } }
                "stop" -> stopPlayback()
                else -> error("Unknown playback control")
            }
            json("ok" to true)
        }
        "playback" -> onMain { json("open" to playerOpen, "scanSpeed" to scanSpeed * scanDirection, "mini" to mini, "playing" to (player?.isPlaying == true), "time" to player?.time, "length" to player?.length, "seekable" to player?.isSeekable, "audioTracks" to JSONArray(player?.audioTracks?.map { json("id" to it.id, "name" to it.name) } ?: emptyList<JSONObject>()), "subtitles" to JSONArray(player?.spuTracks?.map { json("id" to it.id, "name" to it.name) } ?: emptyList<JSONObject>())) .put("name", mediaInfo.optString("name")) }
        "browse" -> app.catalog.browse(args)
        "search" -> app.catalog.search(args)
        "detail" -> app.catalog.detail(args)
        "sources" -> app.catalog.sources(args)
        "favorite" -> { val meta = args.getJSONObject("meta"); require(meta.optString("id").matches(Regex("tt[0-9]+"))); app.store.update("favorites", meta.getString("id"), if (args.optBoolean("saved")) meta else null); state() }
        "episodeFavorite" -> { val meta = args.getJSONObject("meta"); val episode = args.getJSONObject("episode"); require(meta.optString("id").matches(Regex("tt[0-9]+"))); val key = "${meta.getString("id")}:${episode.optInt("season")}:${episode.optInt("episode")}"; app.store.update("episodeSaves", key, if (args.optBoolean("saved")) json("meta" to meta, "episode" to episode) else null); state() }
        "seen" -> { val key = args.getString("key").take(200); app.store.update("seen", key, if (args.optBoolean("seen")) json("seen" to true) else null); state() }
        "saveSettings" -> { app.store.put("settings", args); state() }
        "carousels" -> { app.store.put("carousels", args.getJSONArray("items")); state() }
        "add" -> app.transfers.add(args)
        "pause" -> { app.transfers.pause(args.getString("id")); state() }
        "resume" -> { app.transfers.resume(args.getString("id")); state() }
        "remove" -> { if (mediaInfo.optString("jobId") == args.getString("id")) runOnUiThread { stopPlayback() }; app.transfers.remove(args.getString("id")); state() }
        "file" -> app.transfers.chooseFile(args)
        "linkInfo" -> app.transfers.linkInfo(args.getString("url"))
        "playlist" -> importPlaylist(args)
        "removePlaylist" -> { app.store.put("playlists", JSONArray(app.store.arrayAt("playlists").objects().filter { it.optString("id") != args.optString("id") })); state() }
        "playJob" -> { val token = generation.incrementAndGet(); val result = app.transfers.stream(args.getString("id")); val info = args.optJSONObject("info") ?: result.getJSONObject("job"); info.put("jobId", args.getString("id")); info.put("url", result.getString("url")); runOnUiThread { if (generation.get() == token) startPlayback(result.getString("url"), info) }; json("ok" to true) }
        "play" -> { generation.incrementAndGet(); val url = args.getString("url"); require(Uri.parse(url).scheme in listOf("https", "http", "rtsp", "rtmp")); runOnUiThread { startPlayback(url, args) }; json("ok" to true) }
        "cancelPlay" -> { generation.incrementAndGet(); val job = app.transfers.get(args.optString("id")); if (job?.snapshot()?.optString("mode") == "stream") app.transfers.pause(job.id); json("ok" to true) }
        "maximize" -> { runOnUiThread { setMini(false) }; json("ok" to true) }
        "stop" -> { runOnUiThread { stopPlayback() }; json("ok" to true) }
        "quit" -> { runOnUiThread { quit() }; json("ok" to true) }
        else -> error("Unknown action")
    }
    private fun <T> onMain(work: () -> T): T {
        if (Looper.myLooper() == Looper.getMainLooper()) return work()
        val result = java.util.concurrent.CompletableFuture<T>()
        runOnUiThread { runCatching(work).onSuccess { result.complete(it) }.onFailure { result.completeExceptionally(it) } }
        return result.get(5, java.util.concurrent.TimeUnit.SECONDS)
    }
    @Synchronized internal fun remoteInfo(): JSONObject {
        check(!remoteClosed) { "Open Yoink on the TV to use its remote." }
        val address = PhoneRemote.localAddress(this) ?: error("Connect your TV and phone to the same Wi-Fi network, then try again.")
        if (phoneRemote?.address != address || phoneRemote?.isAlive != true) {
            phoneRemote?.stop()
            phoneRemote = PhoneRemote(app, address) { method, args ->
                check(!isFinishing && !isDestroyed) { "Open Yoink on the TV to use its remote." }
                if (method in setOf("add", "play", "playJob", "control", "maximize")) check(tvVisible) { "Open Yoink on the TV to start or control playback." }
                if (method == "state") runOnUiThread { pairingDialog?.dismiss(); pairingDialog = null }
                performAction(method, args)
            }.also { it.start(150_000, true) }
        }
        return phoneRemote!!.info()
    }
    private fun showPhoneRemote() {
        app.io.execute {
            try {
                val info = remoteInfo()
                val matrix = com.google.zxing.qrcode.QRCodeWriter().encode(info.getString("url"), com.google.zxing.BarcodeFormat.QR_CODE, 480, 480, mapOf(com.google.zxing.EncodeHintType.MARGIN to 4))
                val pixels = IntArray(480 * 480) { i -> if (matrix[i % 480, i / 480]) Color.BLACK else Color.WHITE }
                val bitmap = android.graphics.Bitmap.createBitmap(pixels, 480, 480, android.graphics.Bitmap.Config.ARGB_8888)
                runOnUiThread {
                    pairingDialog?.dismiss()
                    val column = LinearLayout(this).also { it.orientation = LinearLayout.VERTICAL; it.gravity = Gravity.CENTER; it.setPadding(dp(24), dp(8), dp(24), dp(8)) }
                    column.addView(ImageView(this).also { it.setImageBitmap(bitmap); it.contentDescription = "Scan to open the Yoink phone remote" }, LinearLayout.LayoutParams(dp(228), dp(228)))
                    column.addView(label("Scan with your phone camera.\nKeep your phone and TV on the same Wi-Fi.\nSearch, browse and play on this TV.", 15f).also { it.gravity = Gravity.CENTER; it.setPadding(0, dp(14), 0, 0) })
                    pairingDialog = AlertDialog.Builder(this).setTitle("Use your phone as a remote").setView(column).setNegativeButton("Close", null).show()
                }
            } catch (e: Exception) { runOnUiThread { Toast.makeText(this, e.message ?: "Phone remote is unavailable.", Toast.LENGTH_LONG).show() } }
        }
    }
    private fun importPlaylist(args: JSONObject): JSONObject {
        val url = args.getString("url")
        val lines = app.catalog.text(url).lines()
        require(lines.any { it.startsWith("#EXTM3U") }) { "This address is not an M3U playlist." }
        val channels = JSONArray(); var name = "Live channel"; var logo = ""; var group = ""
        lines.forEach { raw ->
            val line = raw.trim()
            if (line.startsWith("#EXTINF:")) {
                name = line.substringAfterLast(',').take(200)
                logo = Regex("tvg-logo=\"([^\"]*)\"").find(line)?.groupValues?.get(1).orEmpty()
                group = Regex("group-title=\"([^\"]*)\"").find(line)?.groupValues?.get(1).orEmpty()
            } else if (line.startsWith("https://") || line.startsWith("http://") || line.startsWith("rtsp://")) channels.put(json("name" to name, "logo" to logo, "group" to group, "url" to line))
        }
        require(channels.length() > 0) { "No channels were found in this playlist." }
        val playlist = json("id" to java.util.UUID.randomUUID().toString(), "name" to args.optString("name", "Live TV"), "url" to url, "channels" to channels)
        val items = app.store.arrayAt("playlists"); items.put(playlist); app.store.put("playlists", items)
        return state()
    }
    private fun quit() {
        if (playerOpen) AlertDialog.Builder(this).setTitle("Stop streaming and quit?").setMessage("Playback will stop and its temporary buffer will be cleared.").setNegativeButton("Keep streaming", null).setPositiveButton("Quit anyway") { _, _ -> stopPlayback(); finish() }.show()
        else AlertDialog.Builder(this).setTitle("Quit Yoink?").setMessage("Your library and watch progress are saved on this TV.").setNegativeButton("Stay", null).setPositiveButton("Quit") { _, _ -> finish() }.show()
    }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); setIntent(intent); intent.data?.let { emit("link", json("url" to it.toString())) } }
    override fun onWindowFocusChanged(hasFocus: Boolean) { super.onWindowFocusChanged(hasFocus); if (!hasFocus && ::controls.isInitialized) { handler.removeCallbacks(hideControls); controls.visibility = View.GONE } else if (hasFocus && ::controls.isInitialized && playerOpen && !mini && leaveDialog?.isShowing != true) { showControls(); (lastPlayerButton ?: playButton).requestFocus() } }
    override fun onStart() { super.onStart(); tvVisible = true }
    override fun onStop() { tvVisible = false; finishScan(); saveProgress(); wasPlaying = player?.isPlaying == true; player?.pause(); super.onStop() }
    override fun onResume() { super.onResume(); if (wasPlaying && playerOpen) { player?.play(); wasPlaying = false } }
    override fun onDestroy() {
        synchronized(this) { remoteClosed = true; phoneRemote?.stop() }
        handler.removeCallbacksAndMessages(null); saveProgress(); playerOpen = false
        dismissLeaveDialog(); pairingDialog?.dismiss()
        player?.stop()
        val id = mediaInfo.optString("jobId")
        app.transfers.get(id)?.snapshot()?.takeIf { it.optString("mode") == "stream" }?.let { app.transfers.pause(id) }
        player?.detachViews(); player?.release(); player = null; vlc?.release(); vlc = null
        web.removeJavascriptInterface("Yoink"); web.destroy(); super.onDestroy()
    }
    private fun clock(ms: Long): String { val seconds = ms.coerceAtLeast(0) / 1000; return if (seconds >= 3600) "%d:%02d:%02d".format(seconds / 3600, seconds / 60 % 60, seconds % 60) else "%d:%02d".format(seconds / 60, seconds % 60) }
}
