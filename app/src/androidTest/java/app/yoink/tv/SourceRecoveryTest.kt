package app.yoink.tv

import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import okhttp3.Request
import org.json.JSONObject
import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.libtorrent4j.*
import org.libtorrent4j.swig.error_code
import org.videolan.libvlc.MediaPlayer
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/** A real local torrent peer provides the replacement: no catalogue film is fetched. */
@RunWith(AndroidJUnit4::class)
class SourceRecoveryTest {
    @Test fun automaticRecoveryUsesATorrentPeerAndRetainsPositionAndMiniPlayer() {
        val i=InstrumentationRegistry.getInstrumentation()
        val fixture=InstrumentationRegistry.getArguments().getString("fixtureUrl")
        val source=InstrumentationRegistry.getArguments().getString("sourceUrl")
        assumeTrue(fixture!=null&&source!=null)
        val activity=i.startActivitySync(Intent(i.targetContext,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
        val app=activity.application as YoinkApp
        app.transfers.testAllowLocalStreamSeeds=true
        val seed=SessionManager();val dir=File(app.cacheDir,"recovery-test-seed").also{it.mkdirs()}
        val meta=json("id" to "tt0000999","type" to "movie","name" to "Recovery fixture","releaseInfo" to "2026")
        val key="source-recovery-fixture"
        fun fetch(url:String)=app.catalog.http.newCall(Request.Builder().url(url).build()).execute().use{check(it.isSuccessful);it.body!!.bytes()}
        fun waitFor(message:String,timeout:Long=45_000,test:()->Boolean){val until=System.currentTimeMillis()+timeout;while(!test()&&System.currentTimeMillis()<until)Thread.sleep(100);assertTrue(message,test())}
        fun invoke(name:String,vararg args:Any?):Any? {val m=MainActivity::class.java.declaredMethods.single{it.name==name};m.isAccessible=true;var result:Any?=null;i.runOnMainSync{result=m.invoke(activity,*args)};return result}
        fun field(name:String)=MainActivity::class.java.getDeclaredField(name).also{it.isAccessible=true}.get(activity)
        try {
            val base=source!!.substringBeforeLast('/')
            val ti=TorrentInfo(fetch("$base/clip.torrent"))
            File(dir,ti.files().filePath(0)).also{it.parentFile?.mkdirs();it.writeBytes(fetch("$base/clip.mp4"))}
            seed.start(SessionParams(SettingsPack().listenInterfaces("127.0.0.1:0")))
            val sh=SessionHandle(seed.swig());waitFor("Seed must listen"){sh.listenPort>0}
            val params=AddTorrentParams().also{it.torrentInfo=ti;it.savePath=dir.path;it.flags=it.flags.or_(TorrentFlags.SEED_MODE).and_(TorrentFlags.PAUSED.inv()).and_(TorrentFlags.AUTO_MANAGED.inv())}
            val error=ErrorCode(error_code());sh.addTorrent(params,error);assertFalse(error.isError)
            val hash=ti.infoHashes().best.toHex()
            val candidate=json("name" to "Recovery fixture 2026 480p WEB-DL","hash" to hash,"seeds" to 100,"magnet" to "magnet:?xt=urn:btih:$hash&x.pe=127.0.0.1:${sh.listenPort}")
            @Suppress("UNCHECKED_CAST") val cache=Catalog::class.java.getDeclaredField("cache").also{it.isAccessible=true}.get(app.catalog) as ConcurrentHashMap<String,kotlin.Pair<Long,JSONObject>>
            for(height in listOf(480,720))cache["sources:Recovery fixture 2026:${app.store.settings()}:$height"]=System.currentTimeMillis() to json("items" to JSONArray(listOf(candidate)),"providers" to JSONArray())
            val old=app.transfers.add(json("uri" to fixture,"mode" to "stream","name" to "Recovery fixture"))
            val oldId=old.getString("id");val url=app.transfers.stream(oldId).getString("url")
            invoke("startPlayback",url,json("jobId" to oldId,"name" to "Recovery fixture","key" to key,"meta" to meta,"autoSource" to false))
            val p=field("player") as MediaPlayer
            waitFor("Initial video plays"){p.time>1000}
            assertEquals("Manual source choices must never be replaced",false,invoke("adaptSource",true))
            val info=field("mediaInfo") as JSONObject;info.put("autoSource",true)
            invoke("setPlaying",false);assertEquals("Pause must never trigger recovery",false,invoke("adaptSource",true))
            invoke("setPlaying",true);i.runOnMainSync{p.setTime(8000)};waitFor("Seek before recovery"){p.time>=8000}
            invoke("setMini",true)
            assertEquals(true,invoke("adaptSource",true))
            waitFor("Recovery must replace the source and resume",65_000){!(field("sourceSwitching") as Boolean)&&(field("mediaInfo") as JSONObject).optString("jobId")!=oldId&&p.time>=8000&&p.isPlaying}
            assertTrue("Mini player stays minimised",field("mini") as Boolean)
            assertNull("Retired source must be removed",app.transfers.get(oldId))
            assertEquals("Replacement must come from the fixture peer",hash,app.transfers.get((field("mediaInfo") as JSONObject).getString("jobId"))!!.snapshot().getString("hash"))
            assertTrue("Saved progress survives changing sources",app.store.objectAt("progress").getJSONObject(key).getLong("time")>=8000)
            android.util.Log.i("YoinkTest","Recovery: native peer, position=${p.time}ms, mini retained, manual and paused choices respected")
            // A user can stop while the next source is still waiting for metadata.
            val unavailable=json("name" to "Recovery fixture 2026 480p WEB-DL","hash" to "1111111111111111111111111111111111111111","seeds" to 100,"magnet" to "magnet:?xt=urn:btih:1111111111111111111111111111111111111111")
            for(height in listOf(480,720))cache["sources:Recovery fixture 2026:${app.store.settings()}:$height"]=System.currentTimeMillis() to json("items" to JSONArray(listOf(unavailable)),"providers" to JSONArray())
            assertEquals(true,invoke("adaptSource",true))
            waitFor("Replacement must be registered before waiting for metadata"){(field("recoveryJobId") as String).isNotBlank()}
            val waitingId=field("recoveryJobId") as String
            invoke("stopPlayback",false)
            waitFor("Stop must cancel the pending replacement immediately",5000){app.transfers.get(waitingId)==null&&!File(app.cacheDir,"Streams/$waitingId").exists()}
            Thread.sleep(750)
            assertFalse("Cancelled recovery must not reopen playback",field("playerOpen") as Boolean)
            android.util.Log.i("YoinkTest","Recovery: Stop cancels pending metadata and clears its buffer")

        } finally {
            invoke("stopPlayback",false);seed.stop();dir.deleteRecursively();app.store.update("progress",key,null);i.runOnMainSync{activity.finish()}
        }
    }
}
