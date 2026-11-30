package app.yoink.tv

import android.content.Intent
import android.view.KeyEvent
import android.webkit.WebView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import fi.iki.elonen.NanoHTTPD
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.videolan.libvlc.MediaPlayer
import java.io.File
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

@RunWith(AndroidJUnit4::class)
class SportsTest {
    private val i get() = InstrumentationRegistry.getInstrumentation()
    private fun waitFor(message:String, timeout:Long=20_000, condition:()->Boolean){val end=System.currentTimeMillis()+timeout;while(!condition()&&System.currentTimeMillis()<end)Thread.sleep(100);assertTrue(message,condition())}
    private fun field(a:MainActivity,name:String)=MainActivity::class.java.getDeclaredField(name).also{it.isAccessible=true}.get(a)
    private fun js(a:MainActivity,code:String):String{val r=CompletableFuture<String>();i.runOnMainSync{(field(a,"web") as WebView).evaluateJavascript(code,r::complete)};return r.get(5,TimeUnit.SECONDS)}
    private inner class Fixture(val app:YoinkApp,val clip:ByteArray):AutoCloseable{
        val kickoff=System.currentTimeMillis();val broken=mutableSetOf<String>();val slowHit=AtomicBoolean(false)
        val home=json("id" to "359","displayName" to "Arsenal","shortDisplayName" to "Arsenal")
        val away=json("id" to "363","displayName" to "Chelsea","shortDisplayName" to "Chelsea")
        val teams=json("sports" to JSONArray(listOf(json("leagues" to JSONArray(listOf(json("teams" to JSONArray(listOf(json("team" to home),json("team" to away))))))))))
        fun event()=json("id" to "401999991","date" to DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm'Z'").withZone(ZoneOffset.UTC).format(Instant.ofEpochMilli(kickoff)),"name" to "Chelsea at Arsenal","league" to json("name" to "Premier League","slug" to "eng.1"),"competitions" to JSONArray(listOf(json("date" to DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm'Z'").withZone(ZoneOffset.UTC).format(Instant.ofEpochMilli(kickoff)),"status" to json("type" to json("state" to "in","shortDetail" to "Live")),"competitors" to JSONArray(listOf(json("homeAway" to "home","team" to home,"score" to "1"),json("homeAway" to "away","team" to away,"score" to "0")))))))
        val server:NanoHTTPD=object:NanoHTTPD("127.0.0.1",0){override fun serve(s:IHTTPSession):Response{
            if(s.uri.endsWith("/teams"))return newFixedLengthResponse(teams.toString())
            if(s.uri.contains("scoreboard")||s.uri.contains("schedule"))return newFixedLengthResponse(json("leagues" to JSONArray(listOf(json("name" to "Premier League","slug" to "eng.1"))),"events" to JSONArray(listOf(event()))).toString())
            if(s.uri=="/channels.m3u")return newFixedLengthResponse("#EXTM3U\n"+listOf("/primary.mp4","/backup.mp4","/dead.mp4").joinToString("\n"){url->"#EXTINF:-1 tvg-id=\"ESPN.co@${if(url.contains("primary")) "HD" else if(url.contains("backup")) "SD" else "1080p"}\",Sports $url\n$origin$url"}+"\n#EXTINF:-1 tvg-id=\"Alternate.uk\" tvg-country=\"UK\",Alternate Sports\n$origin/alternate.mp4\n#EXTINF:-1 tvg-id=\"Wrong.uk\",Wrong Sports\n$origin/wrong.mp4\n#EXTINF:-1 tvg-id=\"SkyFixture.uk\" tvg-country=\"GB\",Sky Sports fixture\n$origin/html.mp4\n#EXTINF:-1 tvg-id=\"Slow.uk\",Slow Sports\n$origin/slow.mp4")
            if(s.uri=="/guide.xml"){
                fun stamp(t:Long)=DateTimeFormatter.ofPattern("yyyyMMddHHmmss Z").withZone(ZoneOffset.UTC).format(Instant.ofEpochMilli(t))
                val range="start=\"${stamp(kickoff-300000)}\" stop=\"${stamp(kickoff+7200000)}\""
                return newFixedLengthResponse("<?xml version=\"1.0\"?><!DOCTYPE tv SYSTEM \"xmltv.dtd\"><tv><programme channel=\"ESPN.co\" $range><title>Arsenal vs. Chelsea</title></programme><programme channel=\"Alternate.uk\" $range><title>Arsenal vs Chelsea</title></programme><programme channel=\"Wrong.uk\" $range><title>Arsenal vs Manchester City</title></programme></tv>")
            }
            if(s.uri=="/html.mp4")return newFixedLengthResponse(Response.Status.OK,"text/html","<!doctype html><html>Not a video</html>")
            if(s.uri=="/dead.mp4"||s.uri in broken)return newFixedLengthResponse(Response.Status.NOT_FOUND,"text/plain","Unavailable")
            if(s.uri=="/slow.mp4"){slowHit.set(true);Thread.sleep(4500)}
            if(s.uri.endsWith(".mp4")){
                val range=ByteRange.parse(s.headers["range"],clip.size.toLong())?:return newFixedLengthResponse(Response.Status.RANGE_NOT_SATISFIABLE,"text/plain","Invalid range")
                val partial=s.headers.containsKey("range")
                return newFixedLengthResponse(if(partial)Response.Status.PARTIAL_CONTENT else Response.Status.OK,"video/mp4",clip.copyOfRange(range.first.toInt(),range.last.toInt()+1).inputStream(),range.last-range.first+1).also{it.addHeader("Accept-Ranges","bytes");if(partial)it.addHeader("Content-Range","bytes ${range.first}-${range.last}/${clip.size}")}
            }
            return newFixedLengthResponse(Response.Status.NOT_FOUND,"text/plain","Unavailable")
        }}.also{it.start(30_000,true)}
        val origin:String get()="http://127.0.0.1:${server.listeningPort}"
        val sports=Sports(app,"$origin/api",listOf(Sports.Source("Generated sports fixture","$origin/channels.m3u","$origin/guide.xml")),{System.currentTimeMillis()},true)
        override fun close(){sports.close();server.stop();File(app.cacheDir,"Sports/${Sports.id(sports.apiRoot)}").deleteRecursively()}
    }
    @Test fun programmeMatchingPlaybackBackupsAndCancellationWorkOnTheTv(){
        val url=InstrumentationRegistry.getArguments().getString("sourceUrl");assumeTrue(url!=null)
        val activity=i.startActivitySync(Intent(i.targetContext,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
        val app=activity.application as YoinkApp
        val metadata=SportsMetadata(app.assets.open("sports-metadata.json").bufferedReader().use{it.readText()})
        for((alias,id) in mapOf("SkySpMainEvHD" to "skysportsmainevent.uk","SkySpActionHD" to "skysportsaction.uk","SkySpPLHD" to "skysportspremierleague.uk","SkySpFballHD" to "skysportsfootball.uk")){
            assertEquals("Compact UK guide labels must resolve to the exact channel",id,metadata.resolve(alias,"GB"))
            assertNull("A UK abbreviation must not identify a German channel",metadata.resolve(alias,"DE"))
        }
        assertEquals(listOf("Unconfirmed"),metadata.languages("YoinkbeINSports1@UnconfirmedFeed","Unconfirmed"))
        assertNotEquals(SportsIdentity.guide("beINSports1.qa"),SportsIdentity.guide("YoinkbeINSports1@UnconfirmedFeed"))
        val oldPrefs=app.store.objectAt("sportsPreferences");val oldProgress=app.store.objectAt("progress").toString()
        val clip=app.catalog.http.newCall(Request.Builder().url(url!!).build()).execute().use{it.body!!.bytes()}
        Fixture(app,clip).use{f->
            app.testSports=f.sports
            try{
                val board=f.sports.board(json("view" to "today"));assertEquals(1,board.getJSONArray("events").length())
                assertEquals(2,board.getJSONArray("teams").length())
                assertEquals(16,board.getJSONArray("leagues").length())
                val directory=f.sports.teamDirectory(json("league" to "eng.2"));assertEquals(2,directory.getJSONArray("teams").length())
                assertEquals("eng.2",directory.getJSONArray("teams").getJSONObject(0).getString("league"))
                val channelList=f.sports.channels(json("event" to "401999991"));assertEquals("Both teams and guide aliases must match, while the wrong opponent is excluded",2,channelList.getInt("matched"))
                assertTrue(channelList.getJSONArray("channels").objects().any{it.optString("countryName")=="United Kingdom"})
                assertTrue(channelList.getJSONArray("channels").objects().any{it.optInt("streams")==3})
                val savedPlaylists = app.store.arrayAt("playlists").toString()
                val imported = Sports(app, "${f.origin}/imported-api", emptyList())
                try {
                    app.store.put("playlists", JSONArray(listOf(json("name" to "Generated local guide", "guide" to "${f.origin}/guide.xml", "channels" to JSONArray(listOf(json("name" to "ESPN fixture", "guideId" to "ESPN.co", "url" to "${f.origin}/backup.mp4")))))))
                    assertTrue("An explicitly imported LAN guide must work without allowing private public-source URLs", imported.channels(JSONObject()).getInt("guides") > 0)
                } finally { app.store.put("playlists", JSONArray(savedPlaylists)); imported.close(); File(app.cacheDir,"Sports/${Sports.id(imported.apiRoot)}").deleteRecursively() }
                val international = f.sports.parsePlaylist("#EXTM3U\n#EXTINF:-1 tvg-id=\"FIFAPlus.uk@French\" tvg-language=\"fr\",FIFA Sports\n${f.origin}/french.mp4\n#EXTINF:-1 tvg-id=\"FIFAPlus.uk@English\" tvg-language=\"en\",FIFA Sports\n${f.origin}/english.mp4", "Fixture", true)
                assertEquals(listOf("French"), international[0].languages)
                assertEquals(listOf("English"), international[1].languages)
                assertNotEquals(SportsIdentity.guide(international[0].guideId), SportsIdentity.guide(international[1].guideId))
                val sky=channelList.getJSONArray("channels").objects().first{it.getString("name")=="Sky Sports fixture"}
                val rejected=runCatching{f.sports.prepare(json("channel" to sky.getString("id")))}.exceptionOrNull()
                assertTrue("Bad Sky links must explain the actual failure",rejected?.message?.contains("webpage instead of video")==true)
                f.broken.add("/primary.mp4")
                val primary=Sports.id(f.origin+"/primary.mp4")
                val replacement=f.sports.prepare(json("channel" to primary))
                assertTrue("Selecting a channel must try alternate links of the same feed",replacement.getString("url").endsWith("/backup.mp4"))
                f.broken.remove("/primary.mp4")
                assertFalse(f.sports.parseGuide("<tv><programme channel=\"X\" start=\"bad\" stop=\"bad\"><title>Nothing</title></programme></tv>").isNotEmpty())
                assertTrue(runCatching{f.sports.parseGuide("<!DOCTYPE tv [<!ENTITY e SYSTEM 'file:///etc/passwd'>]><tv/>")}.isFailure)
                waitFor("TV web interface loads"){js(activity,"typeof navigate")=="\"function\""}
                js(activity,"sportsTeam='';sportsView='today';navigate('sports');")
                waitFor("Opening Sports selects the match Watch button"){js(activity,"document.activeElement.dataset.key")=="\"sports-match-401999991\""}
                i.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
                waitFor("Select starts checked native sports video",25_000){(activity.performAction("playback",JSONObject()) as JSONObject).optLong("time")>1000}
                val p=field(activity,"player") as MediaPlayer
                val first=(field(activity,"mediaInfo") as JSONObject).getJSONObject("sports").getString("channel")
                assertTrue((field(activity,"mediaInfo") as JSONObject).getBoolean("live"))
                p.media?.let{m->assertTrue("Sports retains audio",m.stats.playedAbuffers>0);m.release()}
                val mini=MainActivity::class.java.getDeclaredMethod("setMini",Boolean::class.javaPrimitiveType).also{it.isAccessible=true}
                i.runOnMainSync{mini.invoke(activity,true)}
                val failover=MainActivity::class.java.getDeclaredMethod("adaptSports").also{it.isAccessible=true}
                i.runOnMainSync{assertEquals(true,failover.invoke(activity))}
                waitFor("Failed channel switches to a different checked match feed",25_000){(field(activity,"mediaInfo") as JSONObject).getJSONObject("sports").getString("channel")!=first&&p.isPlaying&&p.time>500}
                assertTrue(field(activity,"mini") as Boolean)
                i.runOnMainSync{mini.invoke(activity,false)}
                i.sendKeyDownUpSync(KeyEvent.KEYCODE_MENU)
                waitFor("Player Menu shows compact same-game channel chooser"){i.uiAutomation.rootInActiveWindow?.findAccessibilityNodeInfosByText("This game · Choose channel")?.isNotEmpty()==true}
                assertFalse("Choosing a channel must keep full-window video",field(activity,"mini") as Boolean)
                val current=(field(activity,"mediaInfo") as JSONObject).getJSONObject("sports").getString("channel")
                val alternatives=f.sports.channels(json("event" to "401999991")).getJSONArray("channels").objects().filter{it.optBoolean("matched")}
                fun containsCurrent(row:JSONObject)=row.optString("id")==current || row.optJSONArray("variants")?.let{v->(0 until v.length()).any{v.optString(it)==current}}==true
                val target=alternatives.first{!containsCurrent(it)}
                val currentIndex=alternatives.indexOfFirst{containsCurrent(it)}.coerceAtLeast(0)
                val targetIndex=alternatives.indexOf(target)
                i.sendKeyDownUpSync(if(targetIndex>currentIndex)KeyEvent.KEYCODE_DPAD_DOWN else KeyEvent.KEYCODE_DPAD_UP)
                i.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
                waitFor("Mini-menu changes channel while keeping full-window playback",25_000){(field(activity,"mediaInfo") as JSONObject).getJSONObject("sports").getString("channel")!=current&&p.isPlaying&&p.time>500}
                assertFalse(field(activity,"mini") as Boolean)
                val explicit=f.sports.prepare(json("channel" to target.getString("id")))
                assertTrue("Channels work without a match selected",explicit.getString("url").isNotBlank())
                activity.performAction("control",json("action" to "stop"))
                assertEquals("Live sport must not overwrite film/episode progress",oldProgress,app.store.objectAt("progress").toString())
                val slow=f.sports.channels(JSONObject()).getJSONArray("channels").objects().first{it.getString("name").contains("Slow")}.getString("id")
                val pending=app.io.submit<Any>{activity.performAction("sportsPlay",json("channel" to slow))}
                waitFor("Slow probe starts"){f.slowHit.get()}
                val began=System.nanoTime();activity.performAction("cancelPlay",JSONObject())
                assertTrue("Cancel remains responsive while checking a channel",TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-began)<500)
                runCatching{pending.get(12,TimeUnit.SECONDS)}
                assertFalse("Cancelling a sports request must never open late playback",(activity.performAction("playback",JSONObject()) as JSONObject).getBoolean("open"))
                assertTrue(runCatching{f.sports.prepare(json("event" to "401999991","exclude" to JSONArray(listOf("/primary.mp4","/backup.mp4","/dead.mp4","/alternate.mp4").map{Sports.id(f.origin+it)})))}.isFailure)
                android.util.Log.i("YoinkTest","Sports: exact match, checked video/audio, native Select, backup preserves mini, live history isolation, responsive cancellation")
            }finally{
                activity.performAction("control",json("action" to "stop"));app.testSports=null;app.store.put("sportsPreferences",oldPrefs);i.runOnMainSync{activity.finish()}
            }
        }
    }
}
