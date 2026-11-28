package app.yoink.tv

import android.content.Context
import android.net.ConnectivityManager
import fi.iki.elonen.NanoHTTPD
import org.json.JSONObject
import java.net.Inet4Address
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.Semaphore

/** A private LAN controller. Media endpoints use separate, narrowly scoped capabilities. */
class PhoneRemote(private val app: YoinkApp, val address: String, port: Int = 8787, private val action: (String, JSONObject) -> Any) : NanoHTTPD(address, port) {
    val downloads = PhoneDownloads(app)
    private val casting = PhoneCast()
    private val slots = Semaphore(6)
    private val key: String = app.store.objectAt("phoneRemote").optString("key").takeIf { it.length == 64 } ?: ByteArray(32).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }.also { app.store.put("phoneRemote", json("key" to it)) }
    val origin get() = "http://$address:$listeningPort"
    fun info() = json("url" to "$origin/#$key", "address" to origin)
    override fun serve(session: IHTTPSession): Response {
        if (session.headers["host"] != "$address:$listeningPort") return reply(Response.Status.FORBIDDEN, "This remote is available on the TV's local address only.")
        val requestOrigin = session.headers["origin"]
        if (requestOrigin != null && requestOrigin != origin) return reply(Response.Status.FORBIDDEN, "Open the remote from its QR code.")
        if (session.uri.startsWith("/cast/")) {
            if (session.method != Method.POST || !authorized(session.headers["x-yoink-key"])) return reply(Response.Status.UNAUTHORIZED, "Connect with the QR code first.")
            val length = session.headers["content-length"]?.toIntOrNull() ?: 0
            val photo = session.uri == "/cast/photo"
            if (length !in 1..(if (photo) 4 * 1024 * 1024 else PhoneCast.CHUNK)) return reply(Response.Status.BAD_REQUEST, "Media chunk too large")
            return try {
                val bytes = ByteArray(length); java.io.DataInputStream(session.inputStream).readFully(bytes)
                if (photo) action("castPhoto", json("bytes" to bytes)) else {
                    val parts = session.uri.split('/'); casting.receive(parts.getOrNull(2).orEmpty(), parts.getOrNull(3).orEmpty(), bytes)
                }
                secure(newFixedLengthResponse(Response.Status.OK, "application/json", "{\"ok\":true}"))
            } catch (e: Exception) { reply(Response.Status.BAD_REQUEST, e.message ?: "Casting stopped") }
        }
        if (session.uri.startsWith("/download/")) return downloads.serve(session)
        if (session.uri == "/api") {
            if (session.method != Method.POST) return reply(Response.Status.METHOD_NOT_ALLOWED, "POST required")
            if (!authorized(session.headers["x-yoink-key"])) return reply(Response.Status.UNAUTHORIZED, "Scan the QR code in Yoink on your TV to connect.")
            val length = session.headers["content-length"]?.toLongOrNull() ?: 0
            if (length !in 1..131072 || session.headers["content-type"]?.substringBefore(';')?.trim() != "application/json") return reply(Response.Status.BAD_REQUEST, "Invalid request")
            if (!slots.tryAcquire()) return reply(Response.Status.SERVICE_UNAVAILABLE, "The TV is busy. Try again.")
            try {
                val body = HashMap<String, String>(); session.parseBody(body)
                val request = JSONObject(body["postData"] ?: "{}")
                val method = request.getString("method")
                if (method !in ALLOWED) return reply(Response.Status.FORBIDDEN, "This action is not available from the phone remote.")
                val args = request.optJSONObject("args") ?: JSONObject()
                val result = when (method) {
                    "castBegin" -> casting.begin(args).also { action("play", it) }
                    "castNext" -> casting.next(args.getString("id"))
                    "castStop" -> { casting.stop(); action("stopCast", args); json("ok" to true) }
                    "phoneDownload" -> downloads.create(args)
                    "phoneDownloads" -> downloads.list()
                    "cancelDownload" -> { downloads.cancel(args.getString("id")); json("ok" to true) }
                    "state" -> (action(method, args) as JSONObject).put("phoneDownloads", downloads.list())
                    else -> action(method, args)
                }
                return secure(newFixedLengthResponse(Response.Status.OK, "application/json", json("result" to result).toString()))
            } catch (e: Exception) { return reply(Response.Status.BAD_REQUEST, e.message ?: "This action could not be completed.") }
            finally { slots.release() }
        }
        if (session.method != Method.GET && session.method != Method.HEAD) return reply(Response.Status.METHOD_NOT_ALLOWED, "GET required")
        val asset = when (session.uri) { "/", "/index.html" -> "remote.html"; "/app.js" -> "app.js"; "/sports.js" -> "sports.js"; "/style.css" -> "style.css"; else -> return reply(Response.Status.NOT_FOUND, "Unavailable") }
        val mime = when { asset.endsWith(".js") -> "application/javascript"; asset.endsWith(".css") -> "text/css"; else -> "text/html" }
        val bytes = app.assets.open(asset).use { it.readBytes() }
        return secure(newFixedLengthResponse(Response.Status.OK, mime, if (session.method == Method.HEAD) java.io.ByteArrayInputStream(ByteArray(0)) else bytes.inputStream(), bytes.size.toLong()))
    }
    override fun stop() { casting.close(); downloads.close(); super.stop() }
    private fun authorized(candidate: String?) = candidate != null && MessageDigest.isEqual(key.toByteArray(), candidate.toByteArray())
    private fun reply(status: Response.Status, error: String) = secure(newFixedLengthResponse(status, "application/json", json("error" to error).toString()))
    private fun secure(response: Response) = response.also {
        // Rejected POST bodies must not become the next request on a reused socket.
        it.closeConnection(true)
        it.addHeader("Cache-Control", "no-store")
        it.addHeader("X-Content-Type-Options", "nosniff")
        it.addHeader("Referrer-Policy", "no-referrer")
        it.addHeader("X-Frame-Options", "DENY")
        it.addHeader("Content-Security-Policy", "default-src 'self'; img-src https: data: blob:; style-src 'self'; script-src 'self'; connect-src 'self'; frame-ancestors 'none'; object-src 'none'; base-uri 'none'")
    }
    companion object {
        val ALLOWED = setOf("sportsTeams", "sportsBoard", "sportsChannels", "sportsPlay", "sportsPreferences", "sportsRefresh", "castBegin", "castNext", "castStop", "phoneDownload", "phoneDownloads", "cancelDownload", "castInfo", "rotateCast", "state", "playback", "browse", "search", "detail", "sources", "favorite", "episodeFavorite", "seen", "add", "resume", "remove", "file", "linkInfo", "playJob", "play", "cancelPlay", "maximize", "stop", "control")
        fun localAddress(context: Context): String? {
            val network = context.getSystemService(ConnectivityManager::class.java)
            return network.activeNetwork?.let { network.getLinkProperties(it) }?.linkAddresses?.map { it.address }?.firstOrNull { it is Inet4Address && it.isSiteLocalAddress && !it.isLoopbackAddress }?.hostAddress
        }
    }
}
