package app.yoink.tv

import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.videolan.libvlc.MediaPlayer
import java.io.File

/** Opt-in external audit: data is supplied explicitly; never included in the normal fixture suite. */
@RunWith(AndroidJUnit4::class)
class PublicChannelAuditTest {
    @Test fun externalChannelsDecodeVideoAndAudioOnThisTv() {
        val i=InstrumentationRegistry.getInstrumentation();val url=InstrumentationRegistry.getArguments().getString("channelAuditUrl");assumeTrue(url!=null)
        val holdSeconds=InstrumentationRegistry.getArguments().getString("channelAuditSeconds")?.toLongOrNull()?.coerceIn(12,120)?:12L
        val a=i.startActivitySync(Intent(i.targetContext,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
        val app=a.application as YoinkApp;val oldProgress=app.store.objectAt("progress").toString();val results=JSONArray()
        val field=MainActivity::class.java.getDeclaredField("player").also{it.isAccessible=true}
        val config=JSONObject(app.catalog.http.newCall(Request.Builder().url(url!!).build()).execute().use{it.body!!.string()})
        val service=Sports(app,apiRoot="https://audit.yoink.invalid/${Sports.id(config.getString("playlist"))}",sources=listOf(Sports.Source("Explicit external audit",config.getString("playlist"))))
        app.testSports=service
        try{
            val channels=service.channels(JSONObject()).getJSONArray("channels").objects()
            for(c in channels){
                val name=c.getString("name");val row=json("name" to name,"channel" to c.getString("id"),"minimumDecodedSeconds" to holdSeconds);results.put(row)
                android.util.Log.i("YoinkAudit","Checking $name")
                try{
                    val started=System.currentTimeMillis();val result=a.performAction("sportsPlay",json("channel" to c.getString("id"))) as JSONObject
                    val deadline=System.currentTimeMillis()+30_000+(holdSeconds-12)*1000;var began=0L;var audio=false;var video=false;var lastFrames=0;var lastAdvance=System.currentTimeMillis()
                    while(System.currentTimeMillis()<deadline){
                        val p=field.get(a) as? MediaPlayer
                        p?.media?.let{m->val stats=m.stats;if(stats!=null){audio=audio||stats.playedAbuffers>0;video=video||stats.displayedPictures>10;if(stats.displayedPictures>lastFrames){lastFrames=stats.displayedPictures;lastAdvance=System.currentTimeMillis()}};m.release()}
                        if(audio&&video&&began==0L){began=System.currentTimeMillis();row.put("startupMs",began-started)}
                        if(began>0&&System.currentTimeMillis()-began>=holdSeconds*1000)break
                        Thread.sleep(200)
                    }
                    val passed=audio&&video&&began>0&&System.currentTimeMillis()-began>=holdSeconds*1000&&System.currentTimeMillis()-lastAdvance<3500
                    row.put("video",video).put("audio",audio).put("frames",lastFrames).put("working",passed).put("stream",result.getJSONObject("channel").getString("id"))
                    if(passed){val target=File(a.getExternalFilesDir(null),"audit-${c.getString("id")}.png");i.uiAutomation.takeScreenshot()?.let{image->target.outputStream().use{image.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)};image.recycle()}}
                }catch(error:Exception){row.put("working",false).put("error",error.message?.take(240))}
                finally{a.performAction("control",json("action" to "stop"));android.util.Log.i("YoinkAudit",row.toString());File(a.getExternalFilesDir(null),"channel-audit.json").writeText(results.toString(2));i.waitForIdleSync();Thread.sleep(500)}
            }
            assertEquals("An audit must not change film or episode progress",oldProgress,app.store.objectAt("progress").toString())
        }finally{a.performAction("control",json("action" to "stop"));app.testSports=null;service.close();File(app.cacheDir,"Sports/${Sports.id(service.apiRoot)}").deleteRecursively();i.runOnMainSync{a.finish()}}
    }
}
