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
    private var usingTexture = false
    private var mediaInfo = JSONObject()
    private var mini = false
    private var playerOpen = false
    @Volatile private var tvVisible = false
    @Volatile private var remoteClosed = false
    private var phoneRemote: PhoneRemote? = null
    private var homeQrCache: Pair<String, String>? = null
    private var airplay: AirPlayReceiver? = null
    private lateinit var resolutionBadge: TextView
    private var shownResolution = ""
    private var castRotation = 0
    private var pairingDialog: AlertDialog? = null
    private var resumeAt = 0L
    private var wasPlaying = false
    private var wantsToPlay = false
    @Volatile private var sourceSwitching = false
    private var adaptedStart = false
    private var recoveryJobId = ""
    private var adaptAttempts = 0
    private var sportsRelay: HlsRelay? = null
    private var sportsAttempts = 0
    private val failedSportsChannels = mutableSetOf<String>()
    private val slowSourceHashes = mutableSetOf<String>()
    private var lastSportsFrames = 0
    private var lastClockTime = -1L
    private var lastClockAdvance = 0L
    private var playbackBegan = 0L
    private var dragging = false
    private var lastSaved = 0L
    private val generation = AtomicInteger()
    private val hideControls = Runnable { if (player?.isPlaying == true && hasWindowFocus()) controls.visibility = View.GONE }
    private val ticker = object : Runnable {
        override fun run() {
            player?.let { p ->
                if (playerOpen) {
                    timing.text = if (mediaInfo.optBoolean("live")) "LIVE" else "${clock(p.time)} / ${clock(p.length)}"
                    seek.visibility = if (mediaInfo.optBoolean("live") && !p.isSeekable) View.GONE else View.VISIBLE
                    if (!dragging) seek.progress = if (p.length > 0) (p.time * 1000 / p.length).toInt() else 0
                    updatePlayIcon()
                    checkStreamHealth(p)
                    showResolution()
                    airplay?.updatePlayback(p.time / 1000f, p.length / 1000f, if (p.isPlaying) 1f else 0f, p.isPlaying || p.time > 0)
                    if (!sourceSwitching && System.currentTimeMillis() - lastSaved > 5000) saveProgress()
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
        resolutionBadge = label("", 14f).also { it.setPadding(dp(12), dp(7), dp(12), dp(7)); it.background = GradientDrawable().also { bg -> bg.setColor(0xB8222530.toInt()); bg.cornerRadius = dp(16).toFloat() }; it.visibility = View.GONE }
        videoFrame.addView(resolutionBadge, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.RIGHT).also { it.setMargins(dp(24), dp(24), dp(24), dp(24)) })
        videoFrame.setOnTouchListener { _, event -> if (event.action == android.view.MotionEvent.ACTION_DOWN) { if (mini) setMini(false) else showControls(); true } else false }
        videoFrame.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> if (playerOpen && mediaInfo.optBoolean("cast")) fitCastVideo() }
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
        val name = if (wantsToPlay && scanSpeed == 0) "Pause" else "Play"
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
        scanAt = SystemClock.elapsedRealtime(); setPlaying(false)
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
        if (active && resume) setPlaying(true)
        updatePlayIcon()
    }
    private fun leavePlayer() {
        if (!playerOpen || leaveDialog?.isShowing == true) return
        val resume = wantsToPlay || scanSpeed != 0
        finishScan(); setPlaying(false); handler.removeCallbacks(hideControls)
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
                    if (!stopped && !remoteClosed && tvVisible && playerOpen) { if (resume) setPlaying(true); if (!mini) { showControls(); (lastPlayerButton ?: playButton).requestFocus() } }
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
        sportsRelay?.close(); sportsRelay = null
        val playbackUrl = if (info.optJSONObject("sports")?.optBoolean("relay") == true) {
            val context = info.getJSONObject("sports")
            app.sports.relay(url, context.optString("agent"), context.optString("referrer")).also { sportsRelay = it }.url
        } else url
        val uri = Uri.parse(playbackUrl)
        require(uri.scheme in listOf("http", "https", "rtsp", "rtmp")) { "Unsupported video address." }
        finishScan(); dismissLeaveDialog()
        val adapting = adaptedStart; adaptedStart = false
        if (!adapting && recoveryJobId.isNotBlank() && recoveryJobId != info.optString("jobId")) app.transfers.pause(recoveryJobId)
        recoveryJobId = ""
        if (!adapting) { generation.incrementAndGet(); sourceSwitching = false; adaptAttempts = 0; sportsAttempts = 0; failedSportsChannels.clear(); slowSourceHashes.clear(); saveProgress() }
        val previousJob = mediaInfo.optString("jobId")
        if (previousJob.isNotBlank() && previousJob != info.optString("jobId")) app.transfers.get(previousJob)?.snapshot()?.takeIf { it.optString("mode") == "stream" && it.optString("state") != "complete" }?.let { app.transfers.pause(previousJob) }
        player?.stop()
        airplay?.hideMirror()
        shownResolution = ""; resolutionBadge.visibility = View.GONE; castRotation = 0; video.rotation = 0f; video.scaleX = 1f; video.scaleY = 1f; video.layoutParams = FrameLayout.LayoutParams(-1, -1)
        if (vlc == null) {
            vlc = LibVLC(this, arrayListOf("--network-caching=1200", "--file-caching=500", "--aout=opensles", "--no-audio-time-stretch", "--stats"))
            usingTexture = info.optBoolean("cast")
            player = MediaPlayer(vlc!!).also { it.attachViews(video, null, true, usingTexture); it.setVideoTitleDisplay(0, 0) }
        }
        if (usingTexture != info.optBoolean("cast")) {
            player?.detachViews(); videoFrame.removeView(video)
            video = VLCVideoLayout(this); videoFrame.addView(video, 0, FrameLayout.LayoutParams(-1, -1))
            usingTexture = info.optBoolean("cast"); player?.attachViews(video, null, true, usingTexture)
        }
        mediaInfo = JSONObject(info.toString())
        val saved = app.store.objectAt("progress").optJSONObject(progressKey())
        resumeAt = if (info.optBoolean("live")) 0 else saved?.optLong("time")?.takeIf { saved.optDouble("fraction") < 0.97 } ?: 0
        val media = Media(vlc!!, uri).also { it.setHWDecoderEnabled(true, false); it.addOption(":http-reconnect"); it.addOption(":network-caching=${if (info.optString("jobId").isNotBlank()) 3500 else if (uri.host == "127.0.0.1") 900 else 1800}") }
        info.optJSONObject("sports")?.let { sports ->
            sports.optString("agent").takeIf { it.isNotBlank() }?.let { media.addOption(":http-user-agent=$it") }
            sports.optString("referrer").takeIf { it.startsWith("http://") || it.startsWith("https://") }?.let { media.addOption(":http-referrer=$it") }
        }
        player!!.media = media; media.release()
        player!!.setEventListener { event ->
            when (event.type) {
                MediaPlayer.Event.Playing -> { if (sourceSwitching) return@setEventListener; if (!wantsToPlay || !playerOpen) { player?.pause(); updatePlayIcon(); return@setEventListener }; updatePlayIcon(); title.text = mediaInfo.optString("name", "Now playing"); if (resumeAt > 0) { player?.setTime(resumeAt); resumeAt = 0 }; showControls() }
                MediaPlayer.Event.Paused -> updatePlayIcon()
                MediaPlayer.Event.Buffering -> if (event.buffering < 100) { title.text = "${mediaInfo.optString("name", "Video")} · Buffering ${event.buffering.toInt()}%"; controls.visibility = View.VISIBLE } else title.text = mediaInfo.optString("name", "Now playing")
                MediaPlayer.Event.EncounteredError -> { if (sourceSwitching || adaptSports() || adaptSource(true)) return@setEventListener; emit("playbackError", json("message" to "This source could not be played. Choose another source from the sources panel.")); stopPlayback() }
                MediaPlayer.Event.EndReached -> { if (sourceSwitching || adaptSports()) return@setEventListener; saveProgress(true); val previous = JSONObject(mediaInfo.toString()); stopPlayback(false); emit("ended", previous) }
            }
        }
        sourceSwitching = false; lastSportsFrames = 0; lastClockTime = -1; playbackBegan = SystemClock.elapsedRealtime(); lastClockAdvance = playbackBegan
        playerOpen = true; mini = false
        videoFrame.visibility = View.VISIBLE
        setMini(false)
        setPlaying(true)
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
        if (mediaInfo.optBoolean("cast") || mediaInfo.optBoolean("live") || !playerOpen || p.length <= 0 || p.time < 0) return
        lastSaved = System.currentTimeMillis()
        val record = JSONObject(mediaInfo.toString()).put("time", if (finished) p.length else p.time).put("length", p.length).put("fraction", if (finished) 1.0 else p.time.toDouble() / p.length).put("updated", lastSaved)
        app.store.update("progress", progressKey(), record)
    }
    private fun stopPlayback(save: Boolean = true) {
        generation.incrementAndGet()
        sportsRelay?.close(); sportsRelay = null
        finishScan(); dismissLeaveDialog()
        if (save && !(sourceSwitching && (player?.time ?: 0) <= 0)) saveProgress()
        val job = mediaInfo.optString("jobId")
        val recovery = recoveryJobId; recoveryJobId = ""
        if (recovery.isNotBlank() && recovery != job) app.transfers.pause(recovery)
        app.transfers.get(job)?.snapshot()?.takeIf { it.optString("mode") == "stream" && it.optString("state") != "complete" }?.let { app.transfers.pause(job) }
        sourceSwitching = false; wantsToPlay = false; playerOpen = false; player?.stop(); videoFrame.visibility = View.GONE; web.visibility = View.VISIBLE; web.requestFocus()
        emit("playerMode", json("mode" to "closed"))
        if (save) emit("stopped", JSONObject())
    }
    private fun setPlaying(play: Boolean) { wantsToPlay = play && playerOpen; if (!sourceSwitching) { if (wantsToPlay) player?.play() else player?.pause() }; lastClockAdvance = SystemClock.elapsedRealtime(); updatePlayIcon() }
    private fun togglePlay() { if (!playerOpen) return; if (scanSpeed != 0) finishScan(true) else setPlaying(!wantsToPlay); showControls() }
    private fun jump(delta: Long) { finishScan(true); player?.let { if (it.isSeekable) it.setTime((it.time + delta).coerceIn(0L, it.length.coerceAtLeast(0))) }; showControls() }
    private fun showControls() { if (!playerOpen || mini) return; controls.visibility = View.VISIBLE; handler.removeCallbacks(hideControls); handler.postDelayed(hideControls, 4500) }
    private fun trackMenu(settingsOnly: Boolean = false) {
        if (!settingsOnly && mediaInfo.optJSONObject("sports")?.optString("event").orEmpty().isNotBlank()) { sportsChannelMenu(); return }
        val p = player ?: return
        handler.removeCallbacks(hideControls)
        val options = arrayOf("Audio track", "Subtitles", "Playback speed", "Subtitle timing", "Find English subtitles", "Open subtitle link", "Change source") + if (mediaInfo.optBoolean("cast")) arrayOf("Rotate picture") else emptyArray()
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
                7 -> rotateCast()
            }
        }.setNegativeButton("Close", null).show()
    }
    private fun sportsChannelMenu() {
        val context = mediaInfo.optJSONObject("sports") ?: return
        val event = context.optString("event"); if (event.isBlank()) { trackMenu(true); return }
        handler.removeCallbacks(hideControls)
        val loading = AlertDialog.Builder(this).setTitle("Match channels").setMessage("Finding channels showing this game…").setNegativeButton("Close", null).show()
        app.io.execute {
            try {
                val list = app.sports.channels(json("event" to event)).getJSONArray("channels").objects().filter { it.optBoolean("matched") }
                runOnUiThread {
                    if (!loading.isShowing || !playerOpen || mediaInfo.optJSONObject("sports")?.optString("event") != event) return@runOnUiThread
                    loading.dismiss()
                    if (list.isEmpty()) { Toast.makeText(this, "No other channels currently list this game.", Toast.LENGTH_LONG).show(); showControls(); return@runOnUiThread }
                    val selected = list.indexOfFirst { row -> row.optString("id") == context.optString("channel") || row.optJSONArray("variants")?.let { v -> (0 until v.length()).any { v.optString(it) == context.optString("channel") } } == true }
                    val dialog = AlertDialog.Builder(this).setTitle("This game · Choose channel")
                        .setSingleChoiceItems(list.map { "${it.optString("name")} · ${it.optString("languageName", "Language unknown")} · ${it.optString("countryName")}" }.toTypedArray(), selected) { d, index ->
                            d.dismiss(); switchSportsChannel(event, list[index].getString("id"))
                        }.setNeutralButton("Playback settings") { _, _ -> trackMenu(true) }.setNegativeButton("Keep watching", null).create()
                    dialog.setOnDismissListener { if (playerOpen && !sourceSwitching) showControls() }
                    dialog.show(); dialog.window?.setLayout(dp(420).coerceAtMost(resources.displayMetrics.widthPixels - dp(60)), -2)
                    dialog.listView.setSelection(selected.coerceAtLeast(0)); dialog.listView.requestFocus()
                }
            } catch (_: Exception) { runOnUiThread { if (loading.isShowing) { loading.dismiss(); Toast.makeText(this, "Channel listings could not be refreshed. Keep watching or try again.", Toast.LENGTH_LONG).show() } } }
        }
    }
    private fun switchSportsChannel(event: String, channel: String) {
        val token = generation.incrementAndGet(); val stayMini = mini; val resume = wantsToPlay
        sourceSwitching = true
        val dialog = AlertDialog.Builder(this).setTitle("Switching channel").setMessage("Checking the stream. Your current channel keeps playing.").setNegativeButton("Cancel") { _, _ -> generation.incrementAndGet(); sourceSwitching = false }.create()
        dialog.setOnCancelListener { generation.incrementAndGet(); sourceSwitching = false }; dialog.show()
        app.io.execute {
            try {
                val next = app.sports.prepare(json("event" to event, "channel" to channel)) { generation.get() != token }
                runOnUiThread { if (generation.get() == token && playerOpen && tvVisible && dialog.isShowing) { dialog.dismiss(); startPlayback(next.getString("url"), sportsInfo(next, false)); if(stayMini)setMini(true); if(!resume)setPlaying(false) } }
            } catch (error: Exception) { runOnUiThread { if (generation.get() == token) { sourceSwitching = false; dialog.dismiss(); Toast.makeText(this, error.message ?: "This channel is unavailable. Your current channel is still playing.", Toast.LENGTH_LONG).show() } } }
        }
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
                KeyEvent.KEYCODE_BACK -> { if (airplay?.mirroring == true) { AlertDialog.Builder(this).setTitle("Stop casting?").setNegativeButton("Keep casting", null).setPositiveButton("Stop casting") { _, _ -> stopCasting() }.show(); return true }; if (Build.VERSION.SDK_INT >= 30 && window.decorView.rootWindowInsets?.isVisible(WindowInsets.Type.ime()) == true) { getSystemService(android.view.inputmethod.InputMethodManager::class.java).hideSoftInputFromWindow(web.windowToken, 0); return true }; if (playerOpen && !mini) leavePlayer() else emit("back", JSONObject()); return true }
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> { togglePlay(); if (playerOpen && !mini) playButton.requestFocus(); return true }
                KeyEvent.KEYCODE_MEDIA_PLAY -> { finishScan(); setPlaying(true); showControls(); return true }
                KeyEvent.KEYCODE_MEDIA_PAUSE -> { finishScan(); setPlaying(false); showControls(); return true }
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
    private fun state() = json("favorites" to app.store.objectAt("favorites"), "episodeSaves" to app.store.objectAt("episodeSaves"), "seen" to app.store.objectAt("seen"), "progress" to app.store.objectAt("progress"), "playlists" to app.store.arrayAt("playlists"), "carousels" to app.store.arrayAt("carousels"), "transfers" to app.transfers.list(), "settings" to app.store.settings(), "sportsPreferences" to app.store.objectAt("sportsPreferences"), "freeSpace" to app.transfers.directory.usableSpace, "tvActive" to tvVisible, "version" to BuildConfig.VERSION_NAME, "device" to "${Build.MANUFACTURER} ${Build.MODEL}", "abis" to JSONArray(Build.SUPPORTED_ABIS.toList()))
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
    private fun checkStreamHealth(p: MediaPlayer) {
        val now = SystemClock.elapsedRealtime()
        if (!wantsToPlay || scanSpeed != 0 || dragging || leaveDialog?.isShowing == true || sourceSwitching) { lastClockAdvance = now; return }
        if (mediaInfo.has("sports")) {
            p.media?.let { media ->
                val frames = media.stats?.displayedPictures ?: 0
                if (frames != lastSportsFrames) { lastSportsFrames = frames; lastClockAdvance = now }
                media.release()
            }
        } else if (p.time < lastClockTime || p.time > lastClockTime + 100) { lastClockTime = p.time; lastClockAdvance = now }
        if (now - playbackBegan > 20_000 && now - lastClockAdvance > 12_000) { if (!adaptSports()) adaptSource(false) }
    }
    private fun sportsInfo(result: JSONObject, automatic: Boolean = result.optBoolean("automatic")): JSONObject {
        val event = result.optJSONObject("event")
        val channel = result.getJSONObject("channel")
        val language = channel.optString("languageName", "Language unknown")
        return json("url" to result.getString("url"), "name" to "${result.getString("name")} · $language", "key" to "sports:${event?.optString("id") ?: channel.getString("id")}", "live" to true,
            "sports" to json("event" to event?.optString("id"), "channel" to channel.getString("id"), "languageName" to language, "countryName" to channel.optString("countryName"), "automatic" to automatic, "relay" to result.optBoolean("relay"), "agent" to result.optString("agent"), "referrer" to result.optString("referrer")))
    }
    private fun adaptSports(): Boolean {
        val sports = mediaInfo.optJSONObject("sports") ?: return false
        if (!playerOpen || sourceSwitching || !tvVisible || !wantsToPlay || !sports.optBoolean("automatic") || sportsAttempts >= 3 || sports.optString("event").isBlank()) return false
        val token = generation.get(); val context = JSONObject(sports.toString())
        failedSportsChannels += sports.getString("channel"); val excluded = JSONArray(failedSportsChannels.toList())
        sportsAttempts++; sourceSwitching = true; title.text = "Trying another match channel…"; controls.visibility = View.VISIBLE
        emit("sourceAdjusting", json("message" to "This channel stopped. Checking another match feed…"))
        app.io.execute {
            try {
                val next = app.sports.prepare(json("event" to context.getString("event"), "exclude" to excluded)) { generation.get() != token }
                onMain {
                    if (generation.get() == token && playerOpen && tvVisible) {
                        val stayMini = mini; val resume = wantsToPlay
                        adaptedStart = true; startPlayback(next.getString("url"), sportsInfo(next))
                        if (stayMini) setMini(true)
                        if (!resume) setPlaying(false)
                        emit("sourceAdjusted", json("message" to "Switched to ${next.getJSONObject("channel").getString("name")}"))
                    }
                }
            } catch (_: Exception) { runOnUiThread {
                if (generation.get() == token) { sourceSwitching = false; emit("playbackError", json("message" to "No backup channel is playing this match right now. Open Sports to check alternatives.")); stopPlayback(false) }
            } }
        }
        return true
    }
    private fun adaptSource(failed: Boolean): Boolean {
        if (!playerOpen || sourceSwitching || !tvVisible || !wantsToPlay || !mediaInfo.optBoolean("autoSource") || adaptAttempts >= 2) return false
        val job = app.transfers.get(mediaInfo.optString("jobId")) ?: return false
        val data = job.snapshot(); val p = player ?: return false
        val required = if (p.length > 0) data.optLong("size") * 1000.0 / p.length else 0.0
        if (!failed && (required <= 0 || data.optLong("rate") > required * 1.2 && data.optLong("aheadBytes") > 8 * 1024 * 1024)) return false
        val context = JSONObject(mediaInfo.toString())
        val meta = context.optJSONObject("meta") ?: return false
        val oldHash = data.optString("hash"); slowSourceHashes += oldHash
        val tried = slowSourceHashes.toSet()
        val height = p.currentVideoTrack?.height?.takeIf { it > 0 } ?: app.store.settings().optInt("quality", 1080)
        val preferred = if (height > 720) 720 else 480
        val token = generation.get()
        sourceSwitching = true; adaptAttempts++
        emit("sourceAdjusting", json("message" to "This source is struggling. Finding a faster stream…"))
        title.text = "Finding a faster stream…"; controls.visibility = View.VISIBLE
        app.io.execute {
            var replacement = ""
            try {
                val matches = app.catalog.sources(json("meta" to meta, "season" to context.optInt("season"), "episode" to context.optInt("episode"), "quality" to preferred)).getJSONArray("items").objects()
                fun quality(row: JSONObject) = Regex("(?i)\\b(2160|1080|720|480)p\\b").find(row.optString("name"))?.groupValues?.get(1)?.toInt() ?: 720
                val available = matches.filter { it.optInt("seeds") > 0 && it.optString("hash") !in tried }
                val source = available.firstOrNull { quality(it) <= preferred } ?: available.firstOrNull { quality(it) <= height } ?: error("No faster alternative was found. Try View sources.")
                val accepted = onMain {
                    if (generation.get() != token || !playerOpen || !tvVisible) false
                    else { saveProgress(); app.transfers.pause(job.id); player?.stop(); title.text = "Buffering a faster stream…"; true }
                }
                if (!accepted) return@execute
                val next = app.transfers.add(json("source" to source, "meta" to meta, "season" to context.optInt("season"), "episode" to context.optInt("episode"), "name" to context.optString("name"), "mode" to "stream", "automatic" to true)) { generation.get() != token }
                replacement = next.getString("id")
                val stillWanted = onMain {
                    if (generation.get() != token || !playerOpen || !tvVisible) false
                    else { recoveryJobId = replacement; true }
                }
                if (!stillWanted) { app.transfers.remove(replacement); return@execute }
                val stream = app.transfers.stream(replacement)
                val acceptedPlayback = onMain {
                    if (generation.get() != token || !playerOpen || !tvVisible) false
                    else {
                        val stayMini = mini; val resume = wantsToPlay
                        val nextInfo = JSONObject(context.toString()).put("jobId", replacement).put("url", stream.getString("url"))
                        adaptedStart = true; startPlayback(stream.getString("url"), nextInfo)
                        if (stayMini) setMini(true)
                        if (!resume) setPlaying(false)
                        emit("sourceAdjusted", json("message" to "Switched to a faster ${quality(source)}p source. Playback position kept.")); true
                    }
                }
                if (!acceptedPlayback) app.transfers.remove(replacement)
            } catch (e: Exception) {
                if (replacement.isNotBlank()) app.transfers.remove(replacement)
                runOnUiThread {
                    if (generation.get() == token) {
                        sourceSwitching = false; recoveryJobId = ""; lastClockAdvance = SystemClock.elapsedRealtime()
                        emit("sourceAdjusted", json("message" to (e.message ?: "Try another source from the player menu.")))
                        if (player?.isPlaying != true) { emit("playbackError", json("message" to "This source cannot keep up. Choose another source from the player menu.")); stopPlayback() }
                    }
                }
            }
        }
        return true
    }
    private fun showResolution() {
        if (mini || shownResolution.isNotBlank()) return
        val track = player?.currentVideoTrack ?: return
        if (track.width <= 0 || track.height <= 0) return
        shownResolution = "${track.width} × ${track.height}"
        if (mediaInfo.optBoolean("cast")) fitCastVideo()
        resolutionBadge.text = shownResolution + mediaInfo.optJSONObject("sports")?.let { " · ${it.optString("languageName", "Language unknown")}" }.orEmpty(); resolutionBadge.visibility = View.VISIBLE
        handler.postDelayed({ resolutionBadge.visibility = View.GONE }, 3500)
    }
    private fun receiver(): AirPlayReceiver {
        return onMain { airplay ?: AirPlayReceiver(this, root,
            play = { url, start -> runCatching { startPlayback(url, json("name" to "AirPlay video", "cast" to true, "castProtocol" to "airplay")); resumeAt = (start * 1000).toLong() }.onFailure { Toast.makeText(this, "This cast could not be played.", Toast.LENGTH_LONG).show() } },
            control = { command, value -> if (mediaInfo.optString("castProtocol") == "airplay") when (command) { "seek" -> player?.setTime((value * 1000).toLong()); "rate" -> if (value == 0f) setPlaying(false) else { player?.rate = value; setPlaying(true) }; "stop" -> stopPlayback() } },
            mirrorStarted = { stopPlayback() }
        ).also { airplay = it } }
    }
    internal fun stopCasting() {
        if (mediaInfo.optBoolean("cast") && playerOpen) stopPlayback()
        airplay?.close(); airplay = null
    }
    private fun rotateCast() {
        if (airplay?.mirroring == true) airplay?.rotate()
        else if (playerOpen && mediaInfo.optBoolean("cast")) {
            castRotation = (castRotation + 90) % 360
            fitCastVideo()
        }
    }
    private fun fitCastVideo() {
        video.rotation = castRotation.toFloat()
        if (castRotation == 0) { if (video.layoutParams.width != -1 || video.layoutParams.height != -1) video.layoutParams = FrameLayout.LayoutParams(-1, -1); return }
        val track = player?.currentVideoTrack
        val sourceW = track?.width?.takeIf { it > 0 }?.toFloat() ?: videoFrame.width.toFloat()
        val sourceH = track?.height?.takeIf { it > 0 }?.toFloat() ?: videoFrame.height.toFloat()
        if (sourceW <= 0 || sourceH <= 0 || videoFrame.width == 0 || videoFrame.height == 0) return
        val scale = if (castRotation % 180 == 0) minOf(videoFrame.width / sourceW, videoFrame.height / sourceH) else minOf(videoFrame.width / sourceH, videoFrame.height / sourceW)
        val w = (sourceW * scale).toInt().coerceAtLeast(1); val h = (sourceH * scale).toInt().coerceAtLeast(1)
        if (video.layoutParams.width != w || video.layoutParams.height != h) {
            video.layoutParams = FrameLayout.LayoutParams(w, h, Gravity.CENTER)
            video.post { player?.updateVideoSurfaces() }
        }
    }

    internal fun performAction(method: String, args: JSONObject): Any = when (method) {
        "castPhoto" -> onMain { check(tvVisible); receiver().showPhoto(args.get("bytes") as ByteArray); json("ok" to true) }
        "stopCast" -> onMain { stopCasting(); json("ok" to true) }
        "castInfo" -> { check(tvVisible) { "Open Yoink on the TV to cast." }; val cast = receiver(); cast.enable(); json("name" to "Yoink TV", "airplay" to true, "code" to cast.pairingCode) }
        "rotateCast" -> onMain { rotateCast(); json("ok" to true) }
        "state" -> state()
        "phoneRemoteQr" -> homePhoneQr()
        "phoneRemote" -> { runOnUiThread { showPhoneRemote() }; json("ok" to true) }
        "control" -> onMain {
            when (args.getString("action")) {
                "toggle" -> togglePlay()
                "play" -> { finishScan(); setPlaying(true) }
                "pause" -> { finishScan(); setPlaying(false) }
                "skip" -> jump(args.optLong("seconds").coerceIn(-60, 60) * 1000)
                "seek" -> { finishScan(true); player?.let { p -> if (p.isSeekable) p.setTime((p.length * args.getDouble("fraction").coerceIn(0.0, 1.0)).toLong()) } }
                "stop" -> if (airplay?.mirroring == true || mediaInfo.optBoolean("cast")) stopCasting() else stopPlayback()
                else -> error("Unknown playback control")
            }
            json("ok" to true)
        }
        "playback" -> onMain { json("open" to (playerOpen || airplay?.mirroring == true), "mirroring" to (airplay?.mirroring == true), "cast" to (mediaInfo.optBoolean("cast") && playerOpen || airplay?.mirroring == true), "scanSpeed" to scanSpeed * scanDirection, "mini" to mini, "playing" to (wantsToPlay && player?.isPlaying == true), "live" to mediaInfo.optBoolean("live"), "sports" to mediaInfo.optJSONObject("sports")?.let { json("event" to it.optString("event"), "channel" to it.optString("channel")) }, "time" to player?.time, "length" to player?.length, "seekable" to player?.isSeekable, "audioTracks" to JSONArray(player?.audioTracks?.map { json("id" to it.id, "name" to it.name) } ?: emptyList<JSONObject>()), "subtitles" to JSONArray(player?.spuTracks?.map { json("id" to it.id, "name" to it.name) } ?: emptyList<JSONObject>())) .put("name", if (airplay?.mirroring == true) "Cast from your phone" else mediaInfo.optString("name")) }
        "sportsTeams" -> app.sports.teamDirectory(args)
        "sportsBoard" -> app.sports.board(args)
        "sportsPreferences" -> app.sports.preferences(args)
        "sportsChannels" -> app.sports.channels(args)
        "sportsRefresh" -> app.sports.refresh()
        "sportsPlay" -> {
            val token = generation.incrementAndGet()
            val result = app.sports.prepare(args) { generation.get() != token }
            onMain { if (generation.get() == token && tvVisible) startPlayback(result.getString("url"), sportsInfo(result)) }
            json("ok" to true, "channel" to result.getJSONObject("channel"))
        }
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
        "removePlaylist" -> { app.store.put("playlists", JSONArray(app.store.arrayAt("playlists").objects().filter { it.optString("id") != args.optString("id") })); app.sports.invalidate(); state() }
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
    private fun phoneQrBitmap(url: String): android.graphics.Bitmap {
        val size = 480
        val matrix = com.google.zxing.qrcode.QRCodeWriter().encode(url, com.google.zxing.BarcodeFormat.QR_CODE, size, size, mapOf(com.google.zxing.EncodeHintType.MARGIN to 4))
        val pixels = IntArray(size * size) { i -> if (matrix[i % size, i / size]) Color.BLACK else Color.WHITE }
        return android.graphics.Bitmap.createBitmap(pixels, size, size, android.graphics.Bitmap.Config.ARGB_8888)
    }
    @Synchronized private fun homePhoneQr(): JSONObject {
        val info = remoteInfo()
        val url = info.getString("url")
        if (homeQrCache?.first != url) {
            val bitmap = phoneQrBitmap(url)
            val image = java.io.ByteArrayOutputStream()
            try { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, image) } finally { bitmap.recycle() }
            homeQrCache = url to "data:image/png;base64,${android.util.Base64.encodeToString(image.toByteArray(), android.util.Base64.NO_WRAP)}"
        }
        return json("image" to homeQrCache!!.second)
    }
    private fun showPhoneRemote() {
        app.io.execute {
            try {
                val info = remoteInfo()
                val bitmap = phoneQrBitmap(info.getString("url"))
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
        val channels = JSONArray(); var name = "Live channel"; var logo = ""; var group = ""; var guideId = ""; var country = ""
        lines.forEach { raw ->
            val line = raw.trim()
            if (line.startsWith("#EXTINF:")) {
                country = Regex("tvg-country=\"([^\"]*)\"").find(line)?.groupValues?.get(1).orEmpty()
                guideId = Regex("tvg-id=\"([^\"]*)\"").find(line)?.groupValues?.get(1).orEmpty()
                name = line.substringAfterLast(',').take(200)
                logo = Regex("tvg-logo=\"([^\"]*)\"").find(line)?.groupValues?.get(1).orEmpty()
                group = Regex("group-title=\"([^\"]*)\"").find(line)?.groupValues?.get(1).orEmpty()
            } else if (line.startsWith("https://") || line.startsWith("http://") || line.startsWith("rtsp://")) channels.put(json("name" to name, "logo" to logo, "group" to group, "guideId" to guideId, "country" to country, "url" to line))
        }
        require(channels.length() > 0) { "No channels were found in this playlist." }
        val playlist = json("id" to java.util.UUID.randomUUID().toString(), "name" to args.optString("name", "Live TV"), "url" to url, "guide" to args.optString("guide").ifBlank { Regex("x-tvg-url=\"([^\"]*)\"").find(lines.first())?.groupValues?.get(1).orEmpty().substringBefore(',') }, "channels" to channels)
        val items = app.store.arrayAt("playlists"); items.put(playlist); app.store.put("playlists", items); app.sports.invalidate()
        return state()
    }
    private fun quit() {
        if (playerOpen) AlertDialog.Builder(this).setTitle("Stop streaming and quit?").setMessage("Playback will stop and its temporary buffer will be cleared.").setNegativeButton("Keep streaming", null).setPositiveButton("Quit anyway") { _, _ -> stopPlayback(); finish() }.show()
        else AlertDialog.Builder(this).setTitle("Quit Yoink?").setMessage("Your library and watch progress are saved on this TV.").setNegativeButton("Stay", null).setPositiveButton("Quit") { _, _ -> finish() }.show()
    }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); setIntent(intent); intent.data?.let { emit("link", json("url" to it.toString())) } }
    override fun onWindowFocusChanged(hasFocus: Boolean) { super.onWindowFocusChanged(hasFocus); if (!hasFocus && ::controls.isInitialized) { handler.removeCallbacks(hideControls); controls.visibility = View.GONE } else if (hasFocus && ::controls.isInitialized && playerOpen && !mini && leaveDialog?.isShowing != true) { showControls(); (lastPlayerButton ?: playButton).requestFocus() } }
    override fun onStart() { super.onStart(); tvVisible = true }
    override fun onStop() { tvVisible = false; if (sourceSwitching) { if ((player?.time ?: 0) > 0) saveProgress(); stopPlayback(false) }; airplay?.close(); airplay = null; finishScan(); saveProgress(); wasPlaying = wantsToPlay; setPlaying(false); super.onStop() }
    override fun onResume() { super.onResume(); if (wasPlaying && playerOpen) { setPlaying(true); wasPlaying = false } }
    override fun onDestroy() {
        synchronized(this) { remoteClosed = true; phoneRemote?.stop() }
        airplay?.close(); airplay = null
        handler.removeCallbacksAndMessages(null); sportsRelay?.close(); sportsRelay = null; saveProgress(); playerOpen = false
        dismissLeaveDialog(); pairingDialog?.dismiss()
        player?.stop()
        val id = mediaInfo.optString("jobId")
        app.transfers.get(id)?.snapshot()?.takeIf { it.optString("mode") == "stream" }?.let { app.transfers.pause(id) }
        player?.detachViews(); player?.release(); player = null; vlc?.release(); vlc = null
        web.removeJavascriptInterface("Yoink"); web.destroy(); super.onDestroy()
    }
    private fun clock(ms: Long): String { val seconds = ms.coerceAtLeast(0) / 1000; return if (seconds >= 3600) "%d:%02d:%02d".format(seconds / 3600, seconds / 60 % 60, seconds % 60) else "%d:%02d".format(seconds / 60, seconds % 60) }
}
