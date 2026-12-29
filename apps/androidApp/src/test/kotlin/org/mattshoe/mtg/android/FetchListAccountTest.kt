package org.mattshoe.mtg.android

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mattshoe.mtg.core.AdminToken
import org.mattshoe.mtg.core.FetchListState
import org.mattshoe.mtg.core.MtgApi
import org.mattshoe.mtg.core.Route
import org.mattshoe.mtg.core.Scryfall
import org.mattshoe.mtg.core.View
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Saved Fetch lists are the account's, through the real `MainActivity`.
 *
 * Matt: "making a fetch list on web does not show on android and vice
 * versa". The Worker here is a stub that keeps what it is sent, so a
 * list saved on one launch is read back by another with its storage
 * wiped — another device, as far as the app can tell.
 *
 * Sibling of the web's `FetchListAccountTest`.
 */
@RunWith(AndroidJUnit4::class)
class FetchListAccountTest {

    private val controllers = mutableListOf<ActivityController<MainActivity>>()

    /** What the stub Worker holds for the account: the JSON array. */
    @Volatile private var account = "[]"
    @Volatile private var loadFails = false
    @Volatile private var saveFails = false
    private val sent = java.util.Collections.synchronizedList(mutableListOf<String>())

    private val prefs get() =
        ApplicationProvider.getApplicationContext<Context>().getSharedPreferences("mtg", Context.MODE_PRIVATE)

    @Before
    fun signedIn() {
        prefs.edit().clear().putString(AdminToken.KEY, "t").commit()
    }

    @After
    fun tearDown() {
        controllers.forEach { runCatching { it.pause().stop().destroy() } }
        controllers.clear()
    }

    private fun saved(id: String, title: String, list: String = "1 Counterspell") =
        """{"id":"$id","title":"$title","at":"2026-10-17T00:00:00Z","list":"$list","result":null,"ticked":[]}"""

    /** Long enough for a send that was going to happen to have happened. */
    private fun settle() {
        val looper = shadowOf(Looper.getMainLooper())
        repeat(20) {
            looper.idleFor(java.time.Duration.ofMillis(FetchListState.SEND_MS / 5))
            Thread.sleep(10)
        }
        looper.idle()
    }

    private fun http() = HttpClient(
        MockEngine { request ->
            val body = (request.body as? TextContent)?.text.orEmpty()
            val ok = headersOf(HttpHeaders.ContentType, "application/json")
            val path = request.url.encodedPath
            if (path.endsWith("/fetch-lists")) {
                if (request.method == HttpMethod.Get) {
                    return@MockEngine if (loadFails) respond("""{"error":"D1 is down"}""", HttpStatusCode.InternalServerError, ok)
                    else respond("""{"lists":$account}""", HttpStatusCode.OK, ok)
                }
                sent += body
                if (saveFails) return@MockEngine respond("""{"error":"D1 is down"}""", HttpStatusCode.InternalServerError, ok)
                // The Worker's own refusal, `src/fetchLists.js`.
                val lists = Json.parseToJsonElement(body).jsonObject["lists"]
                    ?: return@MockEngine respond("""{"error":"send the saved lists as `lists`, an array"}""", HttpStatusCode.BadRequest, ok)
                account = lists.toString()
                return@MockEngine respond("""{"ok":true}""", HttpStatusCode.OK, ok)
            }
            val json = when {
                path.endsWith("/auth/me") -> """{"key":"e7de0cb1","name":"Matt","role":"user"}"""
                "json_each" in body ->
                    """{"cols":["name_norm","name","face1","types","colors","color_identity","rarity","qty"],"rows":[
                        ["counterspell","Counterspell","Counterspell","Instant","U","U","common",2]],"n":1}"""
                path.endsWith("/cards/search") -> """{"object":"error","code":"not_found","status":404}"""
                else -> """{"cols":[],"rows":[],"n":0}"""
            }
            respond(json, HttpStatusCode.OK, ok)
        },
    ) { install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) } }

    private fun launch(): MainActivity {
        val link = Intent(Intent.ACTION_VIEW, Uri.parse("https://mtg.mattshoe.org/#/fetch"))
        val built = Robolectric.buildActivity(MainActivity::class.java, link)
        controllers += built
        val activity = built.get()
        val client = http()
        activity.useForTesting(MtgApi.withEngine("https://example.invalid", client))
        activity.useScryfallForTesting(Scryfall.withEngine(client))
        built.create().start().resume()
        return activity
    }

    /** Another device: nothing in its storage, the same account. */
    private fun anotherDevice(): MainActivity {
        tearDown()
        prefs.edit().clear().putString(AdminToken.KEY, "t").commit()
        return launch()
    }

    /**
     * Runs the main looper, moving its clock on as it goes: a send waits
     * `FetchListState.SEND_MS` for the next change, and a paused
     * Robolectric looper never reaches a delayed task on `idle()` alone.
     */
    private fun idleUntil(what: String, cond: () -> Boolean) {
        val looper = shadowOf(Looper.getMainLooper())
        repeat(500) {
            looper.idleFor(java.time.Duration.ofMillis(10))
            if (cond()) return
            Thread.sleep(10)
        }
        looper.idle()
        if (!cond()) error("gave up waiting for $what")
    }

    private fun titles(a: MainActivity) = a.stateForTesting().fetch.saved.map { it.title }

    private fun findAndSave(activity: MainActivity, title: String) {
        idleUntil("the account to be known") { activity.stateForTesting().admin.signedIn }
        activity.setStateForTesting(
            activity.stateForTesting().let { it.copy(fetch = it.fetch.drafted("1 Counterspell")) },
        )
        activity.fetchForTesting()
        idleUntil("the list to be filed") { activity.stateForTesting().fetch.result != null }
        activity.setStateForTesting(activity.stateForTesting().let { it.copy(fetch = it.fetch.titled(title)) })
        activity.saveFetchForTesting()
    }

    @Test
    fun aListSavedOnTheWebsiteIsOnThePhone() {
        account = "[" + saved("w1", "From the website") + "]"
        val activity = launch()
        idleUntil("the website's list on the phone") { "From the website" in titles(activity) }
    }

    /**
     * Matt: "I DON'T SEE YOUR UPDATES TO THE LIST ON MY ANDROID APP".
     * The phone read the account's lists once, when it launched, and
     * never again while it stayed open. These three are the ways back
     * to the Fetch page without a restart, and the last is what the
     * phone did to the account in the meantime.
     */
    @Test
    fun aListSavedElsewhereWhileTheAppIsOpenIsThereWhenFetchIsOpenedAgain() {
        account = "[" + saved("w1", "From the website") + "]"
        val activity = launch()
        idleUntil("the website's list on the phone") { "From the website" in titles(activity) }
        settle()

        account = "[" + saved("w1", "From the website") + "," + saved("m1", "From the laptop") + "]"
        activity.setStateForTesting(activity.stateForTesting().navigate(Route(View.LIBRARY)))
        activity.setStateForTesting(activity.stateForTesting().navigate(Route(View.FETCH)))
        activity.loadForTesting()
        idleUntil("the laptop's list on a phone that was already open") { "From the laptop" in titles(activity) }
    }

    @Test
    fun comingBackToTheAppReadsTheListsAgain() {
        account = "[" + saved("w1", "From the website") + "]"
        val activity = launch()
        idleUntil("the website's list on the phone") { "From the website" in titles(activity) }
        settle()

        account = "[" + saved("w1", "From the website", list = "1 Sol Ring") + "]"
        controllers.last().pause().stop().start().resume()
        idleUntil("the laptop's change on a phone brought back to the front") {
            activity.stateForTesting().fetch.saved.singleOrNull()?.list == "1 Sol Ring"
        }
    }

    @Test
    fun readingTheListsSendsNothingBack() {
        account = "[" + saved("w1", "From the website") + "]"
        val activity = launch()
        idleUntil("the website's list on the phone") { "From the website" in titles(activity) }
        settle()
        assertTrue(sent.isEmpty(), "the phone sent the lists it had only just read straight back: $sent")
    }

    @Test
    fun aTickOnThePhoneDoesNotWriteOverAListChangedElsewhere() {
        account = "[" + saved("a1", "Alela") + "," + saved("b1", "Bulk") + "]"
        val activity = launch()
        idleUntil("both lists on the phone") { titles(activity).containsAll(listOf("Alela", "Bulk")) }
        settle()

        // The laptop saves Bulk again while the phone sits on Alela.
        account = "[" + saved("a1", "Alela") + "," + saved("b1", "Bulk", list = "1 Sol Ring") + "]"
        activity.setStateForTesting(
            activity.stateForTesting().let { it.copy(fetch = it.fetch.open("a1").tick("Counterspell")) },
        )
        idleUntil("the tick to reach the account") { "\"ticked\":[\"Counterspell\"]" in account }
        assertTrue("1 Sol Ring" in account, "the phone's older copy of Bulk was written over the laptop's: $account")
        idleUntil("the laptop's Bulk on the phone") {
            activity.stateForTesting().fetch.saved.firstOrNull { it.id == "b1" }?.list == "1 Sol Ring"
        }
        settle()
        assertEquals(1, sent.size, "one tick was sent more than once: $sent")
    }

    private fun delete(activity: MainActivity, id: String) =
        activity.setStateForTesting(activity.stateForTesting().let { it.copy(fetch = it.fetch.delete(id)) })

    /**
     * Matt: "i cannot delete the last fetch list, it errors out and
     * then shows up again on the next launch".
     */
    @Test
    fun theLastListDeletedIsGoneFromTheAccountAndStaysGoneOnTheNextLaunch() {
        account = "[" + saved("a1", "Alela") + "]"
        val activity = launch()
        idleUntil("the list on the phone") { "Alela" in titles(activity) }
        settle()

        delete(activity, "a1")
        idleUntil("the delete to be sent") { sent.isNotEmpty() }
        settle()
        assertEquals(null, activity.stateForTesting().toast, "deleting the last list failed")
        assertEquals("[]", account, "the account still has the deleted list")

        tearDown()
        val again = launch()
        idleUntil("the account's lists on the next launch") { again.stateForTesting().fetch.synced }
        assertEquals(emptyList(), titles(again), "the deleted list came back")
    }

    /** With no lists left there is no next change to send a failed delete with, so the next visit does. */
    @Test
    fun aDeleteOfTheLastListThatFailedIsSentAgainWhenFetchIsOpenedAgain() {
        account = "[" + saved("a1", "Alela") + "]"
        val activity = launch()
        idleUntil("the list on the phone") { "Alela" in titles(activity) }
        settle()

        saveFails = true
        delete(activity, "a1")
        idleUntil("a failure toast") { activity.stateForTesting().toastFailed }
        assertEquals("Your Fetch lists did not save to your account: D1 is down", activity.stateForTesting().toast)

        saveFails = false
        activity.setStateForTesting(activity.stateForTesting().navigate(Route(View.LIBRARY)))
        activity.setStateForTesting(activity.stateForTesting().navigate(Route(View.FETCH)))
        activity.loadForTesting()
        idleUntil("the delete sent again on the next visit to Fetch") { account == "[]" }
        assertEquals(emptyList(), titles(activity), "the deleted list came back")
    }

    @Test
    fun aListSavedOnThePhoneIsOnTheNextDevice() {
        val activity = launch()
        findAndSave(activity, "Alela")
        idleUntil("the list to be sent to the account") { sent.any { "Alela" in it } }

        val other = anotherDevice()
        idleUntil("the phone's list on another device") { "Alela" in titles(other) }
    }

    @Test
    fun aListSavedHereBeforeSyncingIsKeptAndSentUp() {
        prefs.edit().putString(FetchListState.KEY, "[" + saved("h1", "Only here") + "]").commit()
        account = "[" + saved("w1", "From the website") + "]"
        val activity = launch()
        idleUntil("both lists") { titles(activity).containsAll(listOf("From the website", "Only here")) }
        idleUntil("this phone's list to be sent up") { sent.any { "Only here" in it && "From the website" in it } }
    }

    @Test
    fun whenTheListsCannotLoadItSaysSoKeepsTheseAndTheFetchPageAsksAgain() {
        prefs.edit()
            .putString(FetchListState.KEY, "[" + saved("h1", "Only here") + "]")
            .putString(FetchListState.SYNCED, "e7de0cb1")
            .commit()
        loadFails = true
        account = "[" + saved("w1", "From the website") + "]"
        val activity = launch()
        idleUntil("a failure toast") { activity.stateForTesting().toastFailed }
        assertEquals("Your saved Fetch lists did not load: D1 is down", activity.stateForTesting().toast)
        assertEquals(listOf("Only here"), titles(activity), "this phone's lists went with the failed load")
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(FetchListState.SEND_MS * 2))
        assertTrue(sent.isEmpty(), "this phone's copy was written over the account's before it had been read: $sent")

        // Try again, without restarting: leave the page and come back.
        loadFails = false
        activity.setStateForTesting(activity.stateForTesting().navigate(Route(View.LIBRARY)))
        activity.setStateForTesting(activity.stateForTesting().navigate(Route(View.FETCH)))
        activity.loadForTesting()
        idleUntil("the account's lists on a second visit") { "From the website" in titles(activity) }
        assertEquals(listOf("From the website"), titles(activity))
    }

    @Test
    fun whenASaveCannotReachTheAccountItSaysSoAndTheListIsStillSavedHere() {
        saveFails = true
        val activity = launch()
        findAndSave(activity, "Alela")
        idleUntil("a failure toast") { activity.stateForTesting().toast?.contains("did not save to your account") == true }
        assertEquals("Your Fetch lists did not save to your account: D1 is down", activity.stateForTesting().toast)
        assertTrue(activity.stateForTesting().toastFailed, "a failure toast styled as a success")
        assertEquals(listOf("Alela"), titles(activity), "the list was not kept on the phone")
        assertTrue(!account.contains("Alela"), "the stub kept a save it refused")

        // The next change — a tick — sends them all again.
        saveFails = false
        activity.setStateForTesting(activity.stateForTesting().let { it.copy(fetch = it.fetch.tick("Counterspell")) })
        idleUntil("the lists sent again after the failure") { account.contains("Alela") }
    }
}
