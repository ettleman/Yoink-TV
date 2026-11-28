package app.yoink.tv

import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.json.JSONObject
import org.videolan.libvlc.MediaPlayer

@RunWith(AndroidJUnit4::class)
class HlsRelayTest {
    @Test fun changingSegmentSequencesPlayWithoutAdaptiveDemuxAndUseNoDisk() {
        val i=InstrumentationRegistry.getInstrumentation();val source=InstrumentationRegistry.getArguments().getString("hlsFixtureUrl");assumeTrue(source!=null)
        val a=i.startActivitySync(Intent(i.targetContext,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
        val app=a.application as YoinkApp
        val relay=HlsRelay(source!!,"","") { require(it.startsWith(source.substringBeforeLast('/')+"/")) }
        val player=MainActivity::class.java.getDeclaredField("player").also{it.isAccessible=true}
        val before=app.cacheDir.walkTopDown().filter{it.isFile}.sumOf{it.length()}
        try {
            a.performAction("play",json("url" to relay.url,"name" to "Generated HLS fixture","key" to "hls-relay-test","live" to true))
            val end=System.currentTimeMillis()+35_000;var began=0L;var audio=false;var pictures=false
            while(System.currentTimeMillis()<end){
                val p=player.get(a) as? MediaPlayer
                p?.media?.let{m->audio=audio||m.stats.playedAbuffers>0;pictures=pictures||m.stats.displayedPictures>5;m.release()}
                if(audio&&pictures&&began==0L)began=System.currentTimeMillis()
                if(began>0&&System.currentTimeMillis()-began>12_000)break
                Thread.sleep(150)
            }
            assertTrue("Changing HLS sequences must retain picture and sound",audio&&pictures&&began>0&&System.currentTimeMillis()-began>=12_000)
            assertTrue((a.performAction("playback",JSONObject()) as JSONObject).getBoolean("playing"))
            assertTrue("Relay must not create video files",app.cacheDir.walkTopDown().filter{it.isFile}.sumOf{it.length()}-before<1024*1024)
            android.util.Log.i("YoinkTest","HLS RAM relay: 12 seconds of decoded video/audio through live sequence jumps, no video disk cache")
        }finally{a.performAction("control",json("action" to "stop"));relay.close();i.runOnMainSync{a.finish()}}
    }
}
