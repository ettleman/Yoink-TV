package app.yoink.tv

import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import okhttp3.Request
import org.libtorrent4j.*
import org.libtorrent4j.swig.error_code
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.videolan.libvlc.MediaPlayer
import java.io.File

@RunWith(AndroidJUnit4::class)
class SustainedStreamingTest {
    @Test fun pacedVideoCrossesSeveralWindowsWithoutRebuffering() {
        val i=InstrumentationRegistry.getInstrumentation()
        val fixture=InstrumentationRegistry.getArguments().getString("pacedFixtureUrl")
        assumeTrue(fixture!=null)
        val activity=i.startActivitySync(Intent(i.targetContext,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
        val app=activity.application as YoinkApp
        app.transfers.testAllowLocalStreamSeeds=true
        app.store.update("progress","paced-fixture",null)
        val seedUrl=InstrumentationRegistry.getArguments().getString("seedVideoUrl")
        val seed=if(seedUrl!=null)SessionManager() else null
        val seedDir=File(app.cacheDir,"paced-test-seed")
        var id=""
        try {
            val uri=if(seed!=null){
                val ti=app.catalog.http.newCall(Request.Builder().url(fixture!!).build()).execute().use{TorrentInfo(it.body!!.bytes())}
                seedDir.mkdirs()
                val file=File(seedDir,ti.files().filePath(0));file.parentFile?.mkdirs()
                app.catalog.http.newBuilder().callTimeout(120,java.util.concurrent.TimeUnit.SECONDS).build().newCall(Request.Builder().url(seedUrl!!).build()).execute().use{r->check(r.isSuccessful);file.outputStream().use{out->r.body!!.byteStream().use{it.copyTo(out)}}}
                seed.start(SessionParams(SettingsPack().listenInterfaces("127.0.0.1:0").uploadRateLimit(1048576)))
                val sh=SessionHandle(seed.swig());val listenUntil=System.currentTimeMillis()+5000
                while(sh.listenPort==0&&System.currentTimeMillis()<listenUntil)Thread.sleep(50)
                check(sh.listenPort>0)
                val params=AddTorrentParams().also{it.torrentInfo=ti;it.savePath=seedDir.path;it.flags=it.flags.or_(TorrentFlags.SEED_MODE).and_(TorrentFlags.PAUSED.inv()).and_(TorrentFlags.AUTO_MANAGED.inv())}
                val error=ErrorCode(error_code());sh.addTorrent(params,error).setUploadLimit(1048576);check(!error.isError)
                "magnet:?xt=urn:btih:${ti.infoHashes().best.toHex()}&x.pe=127.0.0.1:${sh.listenPort}"
            }else fixture
            val job=app.transfers.add(json("uri" to uri,"mode" to "stream","name" to "Paced fixture"));id=job.getString("id")
            val ready=app.transfers.stream(id)
            val start=MainActivity::class.java.getDeclaredMethod("startPlayback",String::class.java,JSONObject::class.java).also{it.isAccessible=true}
            i.runOnMainSync{start.invoke(activity,ready.getString("url"),json("jobId" to id,"name" to "Paced fixture","key" to "paced-fixture"))}
            val p=MainActivity::class.java.getDeclaredField("player").also{it.isAccessible=true}.get(activity) as MediaPlayer
            val limit=System.currentTimeMillis()+220_000
            var last=-1L;var lastAt=System.currentTimeMillis();var begun=false;var longest=0L;var maxDisk=0L;var peakWindows=0
            while(System.currentTimeMillis()<limit&&p.time<170_000){
                val now=System.currentTimeMillis();val position=p.time
                if(position>2000)begun=true
                if(position>last+100){last=position;lastAt=now}else if(begun)longest=maxOf(longest,now-lastAt)
                maxDisk=maxOf(maxDisk,File(app.cacheDir,"Streams/$id").walkTopDown().filter{it.isFile}.sumOf{it.length()})
                val state=app.transfers.get(id)!!.snapshot();peakWindows=maxOf(peakWindows,state.optInt("handovers"))
                assertTrue("Playback stalled for ${longest}ms at ${position}ms: $state",longest<2500)
                assertTrue("Disk buffer must remain bounded",maxDisk<=StreamWindow.DISK_BYTES+4*1024*1024)
                Thread.sleep(250)
            }
            assertTrue("A sustained video must actually reach 170 seconds",p.time>=170_000)
            assertTrue("Test must exercise multiple live window handovers",peakWindows>=3)
            p.media?.let{m->assertTrue("Video pictures must be displayed",m.stats.displayedPictures>1000);assertTrue("Audio must be played",m.stats.playedAbuffers>1000);m.release()}
            android.util.Log.i("YoinkTest","Sustained ${if(seed!=null)"torrent-peer" else "web-seed"}: position=${p.time}ms maxStall=${longest}ms handovers=$peakWindows disk=$maxDisk")
        }finally{
            val stop=MainActivity::class.java.getDeclaredMethod("stopPlayback",Boolean::class.javaPrimitiveType).also{it.isAccessible=true}
            i.runOnMainSync{stop.invoke(activity,false)}
            if(id.isNotBlank())app.transfers.remove(id);seed?.stop();seedDir.deleteRecursively();app.store.update("progress","paced-fixture",null);i.runOnMainSync{activity.finish()}}
    }
}
