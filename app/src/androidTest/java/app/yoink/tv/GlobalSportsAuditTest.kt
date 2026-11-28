package app.yoink.tv

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import okhttp3.Request
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Runs only with an explicit schedule snapshot, never as a flaky live-network regression test. */
@RunWith(AndroidJUnit4::class)
class GlobalSportsAuditTest {
    @Test fun auditsEverySuppliedFixtureAgainstTheActualTvDirectories() {
        val i = InstrumentationRegistry.getInstrumentation()
        val url = InstrumentationRegistry.getArguments().getString("sportsAuditUrl"); assumeTrue(url != null)
        val app = i.targetContext.applicationContext as YoinkApp
        val snapshot = JSONObject(app.catalog.http.newCall(Request.Builder().url(url!!).build()).execute().use { it.body!!.string() })
        val service = Sports(app)
        try {
            val fixtures = snapshot.getJSONArray("scoreboards").objects().flatMap(service::parseEvents)
            assertTrue("The audit requires a non-empty schedule", fixtures.isNotEmpty())
            val result = service.auditCoverage(fixtures)
            assertEquals(fixtures.distinctBy { it.optString("id") }.size, result.getInt("count"))
            File(i.targetContext.getExternalFilesDir(null), "sports-coverage-audit.json").writeText(result.toString(2))
            android.util.Log.i("YoinkAudit", "Fixture audit: ${result.getInt("count")} fixtures; ${result.getInt("listed")} listed; ${result.getInt("reachable")} with reachable media")
        } finally { service.close() }
    }
}
