package app.yoink.tv

import android.app.Application
import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors

class YoinkApp : Application() {
    override fun onCreate() { super.onCreate(); File(cacheDir, "PhoneDownloads").deleteRecursively() }
    val io = Executors.newCachedThreadPool()
    val store by lazy { Store(this) }
    val catalog by lazy { Catalog(store) }
    val transfers by lazy { Transfers(this) }
    private val liveSports by lazy { Sports(this) }
    @Volatile internal var testSports: Sports? = null
    val sports get() = testSports ?: liveSports
}

/** Small, atomic, private on-device state. Media stays outside the WebView. */
class Store(context: Context) {
    private val file = android.util.AtomicFile(File(context.filesDir, "library-v1.json"))
    private var root = runCatching { JSONObject(String(file.readFully())) }.getOrElse { JSONObject() }
    @Synchronized fun get(key: String): Any? = root.opt(key)
    @Synchronized fun objectAt(key: String) = JSONObject(root.optJSONObject(key)?.toString() ?: "{}")
    @Synchronized fun arrayAt(key: String) = JSONArray(root.optJSONArray(key)?.toString() ?: "[]")
    @Synchronized fun put(key: String, value: Any) {
        root.put(key, value)
        val stream = file.startWrite()
        try { stream.write(root.toString().toByteArray()); file.finishWrite(stream) }
        catch (e: Exception) { file.failWrite(stream); throw e }
    }
    @Synchronized fun update(key: String, id: String, value: JSONObject?) {
        val items = objectAt(key)
        if (value == null) items.remove(id) else items.put(id, value)
        put(key, items)
    }
    fun settings() = objectAt("settings")
}

fun JSONArray.objects(): List<JSONObject> = (0 until length()).mapNotNull { optJSONObject(it) }
fun JSONObject.values(): List<JSONObject> = keys().asSequence().mapNotNull { optJSONObject(it) }.toList()
fun json(vararg items: Pair<String, Any?>) = JSONObject().also { obj -> items.forEach { obj.put(it.first, it.second ?: JSONObject.NULL) } }
