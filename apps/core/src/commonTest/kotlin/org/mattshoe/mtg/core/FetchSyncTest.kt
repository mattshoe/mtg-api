package org.mattshoe.mtg.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The saved Fetch lists, once the account's copy has come back.
 *
 * Matt: "making a fetch list on web does not show on android and vice
 * versa". The Worker keeps the account's set; these are the rules for
 * what a device does with it.
 */
class FetchSyncTest {

    private val r = FetchResult(sections = emptyList(), missing = emptyList())
    private fun saved(id: String, title: String, ticked: Set<String> = emptySet()) =
        SavedFetch(id, title, "2026-10-17T12:00:00Z", "1 Counterspell", r, ticked)

    @Test
    fun theFirstTimeADeviceSyncsItsOwnListsAreKeptAlongsideTheAccounts() {
        val here = FetchListState(saved = listOf(saved("p", "From the phone")))
        val s = here.adopted(listOf(saved("w", "From the website")), merge = true)
        assertEquals(listOf("From the website", "From the phone"), s.saved.map { it.title },
            "a list made on this device before syncing was lost, or the account's never arrived")
    }

    @Test
    fun afterThatTheAccountsListsAreTheLists() {
        val here = FetchListState(saved = listOf(saved("a", "Alela"), saved("b", "Bulk")))
        val s = here.adopted(listOf(saved("b", "Bulk")), merge = false)
        assertEquals(listOf("Bulk"), s.saved.map { it.title }, "a list deleted on the other device came back")
    }

    @Test
    fun theSameIdOnBothSidesIsTheAccountsVersion() {
        val here = FetchListState(saved = listOf(saved("a", "Alela")))
        val s = here.adopted(listOf(saved("a", "Alela", setOf("Counterspell"))), merge = true)
        assertEquals(1, s.saved.size, "one list listed twice")
        assertEquals(setOf("Counterspell"), s.saved.single().ticked)
    }

    @Test
    fun theOpenListPicksUpTicksMadeOnTheOtherDevice() {
        val here = FetchListState(saved = listOf(saved("a", "Alela"))).open("a")
        val s = here.adopted(listOf(saved("a", "Alela", setOf("Counterspell"))), merge = false)
        assertEquals(setOf("Counterspell"), s.ticked, "the page still shows the old ticks")
        assertEquals("a", s.openId)
    }

    @Test
    fun anOpenListDeletedElsewhereStaysOnThePageUnsaved() {
        val here = FetchListState(saved = listOf(saved("a", "Alela"))).open("a")
        val s = here.adopted(emptyList(), merge = false)
        assertNull(s.openId, "the page still says it is saved")
        assertEquals("1 Counterspell", s.list, "the list on the page was taken away")
    }

    @Test
    fun anEditInProgressIsNotOverwritten() {
        val here = FetchListState(saved = listOf(saved("a", "Alela"))).open("a").edit().editTyped("2 Sol Ring")
        val s = here.adopted(listOf(saved("a", "Alela", setOf("Counterspell"))), merge = false)
        assertEquals("2 Sol Ring", s.editing, "the edit being typed was thrown away")
    }

    /**
     * Matt: "i cannot delete the last fetch list, it errors out and
     * then shows up again on the next launch". No lists left went out
     * as `{}`, which the Worker refuses.
     */
    @Test
    fun noListsLeftIsStillSentAsLists() {
        assertEquals("""{"lists":[]}""", FetchListState.encodeAccount(emptyList()),
            "the last list deleted is sent without `lists`, and the Worker refuses that")
    }

    /** The account's lists read once, the way a running app holds them. */
    private fun read(vararg lists: SavedFetch) = FetchListState().adopted(lists.toList(), merge = false)

    /**
     * Matt: "I DON'T SEE YOUR UPDATES TO THE LIST ON MY ANDROID APP".
     * The phone read the account's lists once, at launch, and every
     * tick after that sent its own copy of ALL of them back, over
     * whatever the laptop had saved since. So a read after the first
     * is a merge: a list changed here and not sent yet is this
     * device's, and every other list is the account's.
     */
    @Test
    fun aTickNotSentYetSurvivesTheNextRead() {
        val here = read(saved("a", "Alela")).open("a").tick("Counterspell")
        val s = here.adopted(listOf(saved("a", "Alela")), merge = false)
        assertEquals(setOf("Counterspell"), s.saved.single().ticked,
            "a tick made here was thrown away by a read that landed before it was sent")
        assertEquals(setOf("Counterspell"), s.ticked, "the tick left the page")
    }

    @Test
    fun aListChangedElsewhereArrivesBesideAChangeMadeHere() {
        val here = read(saved("a", "Alela"), saved("b", "Bulk")).open("a").tick("Counterspell")
        val theirs = listOf(saved("a", "Alela"), saved("b", "Bulk").copy(list = "1 Sol Ring"))
        val s = here.adopted(theirs, merge = false)
        assertEquals("1 Sol Ring", s.saved.first { it.id == "b" }.list,
            "a list changed on the laptop did not arrive, so this device's older copy is what gets sent back")
        assertEquals(setOf("Counterspell"), s.saved.first { it.id == "a" }.ticked,
            "the tick made here was lost to the account's older copy")
    }

    @Test
    fun aListMadeElsewhereArrivesAndOneMadeHereIsKept() {
        val here = read(saved("a", "Alela")).let { it.copy(saved = listOf(saved("n", "New here")) + it.saved) }
        val s = here.adopted(listOf(saved("a", "Alela"), saved("m", "From the laptop")), merge = false)
        assertEquals(setOf("New here", "Alela", "From the laptop"), s.saved.map { it.title }.toSet(),
            "a list saved here and not sent yet was lost, or the laptop's never arrived")
    }

    @Test
    fun aListDeletedHereStaysDeletedAndOneDeletedElsewhereGoes() {
        val here = read(saved("a", "Alela"), saved("b", "Bulk"), saved("c", "Cube")).delete("a")
        val s = here.adopted(listOf(saved("a", "Alela"), saved("b", "Bulk")), merge = false)
        assertEquals(listOf("Bulk"), s.saved.map { it.title },
            "a list deleted here came back from the account, or one deleted elsewhere stayed")
    }

    @Test
    fun aReadLeavesNothingToSendUntilSomethingChangesHere() {
        val s = read(saved("a", "Alela"))
        assertFalse(s.unsent, "the lists just read would be sent straight back")
        assertFalse(s.cleared().unsent, "clearing the page made every list look unsent")
        assertTrue(s.open("a").tick("Counterspell").unsent, "a tick was not something to send")
        assertFalse(FetchListState(saved = listOf(saved("a", "Alela"))).unsent,
            "lists the account has not been read for would be sent over it")
    }

    @Test
    fun itIsSyncedOnlyOnceTheAccountHasAnswered() {
        val before = FetchListState()
        assertFalse(before.synced, "synced before anything was heard")
        val after = before.adopted(emptyList(), merge = false)
        assertTrue(after.synced)
        assertTrue(after.cleared().synced, "clearing the page forgot the lists are the account's")
    }

    @Test
    fun aListFiledUnderTheOldColourSectionsIsKeptButNotShownAsFiled() {
        val old = SavedFetch("o", "Old", "", "1 Counterspell",
            FetchResult(listOf(FetchSection(FetchType.INSTANT, "U", FetchRarity.COMMON, emptyList(), legacy = "BLUE"))))
        val s = FetchListState().adopted(listOf(old), merge = false)
        assertNull(s.saved.single().result, "an old filing is shown as if it were right")
    }

    @Test
    fun aDeviceMergesOnlyTheFirstTimeAnyAccountSyncsOnIt() {
        val store = Store.inMemory()
        assertTrue(FetchListState.firstSync(store), "a device that has never synced did not merge its own lists in")
        FetchListState.syncedAs(store, "m4tt0001")
        assertFalse(FetchListState.firstSync(store),
            "a second account signing in here would have had the first one's lists merged into theirs")
    }

    @Test
    fun theFailuresSayWhatHappened() {
        val loaded = AppState().fetchListsFailedToLoad("D1 is down")
        assertEquals("Your saved Fetch lists did not load: D1 is down", loaded.toast)
        assertTrue(loaded.toastFailed, "a failure toast styled as a success")
        val sent = AppState().fetchListsFailedToSave("offline")
        assertEquals("Your Fetch lists did not save to your account: offline", sent.toast)
        assertTrue(sent.toastFailed)
    }
}
