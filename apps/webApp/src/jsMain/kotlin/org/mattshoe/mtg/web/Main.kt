package org.mattshoe.mtg.web

import org.mattshoe.mtg.core.onRules
import org.mattshoe.mtg.core.copiedRule
import org.mattshoe.mtg.core.TaskDetail
import org.mattshoe.mtg.core.UserQueries
import org.mattshoe.mtg.core.openTaskKey
import org.mattshoe.mtg.core.taskCancelled
import org.mattshoe.mtg.core.CommanderRank
import org.mattshoe.mtg.core.askingCommanderRank
import org.mattshoe.mtg.core.commanderRankFound
import org.mattshoe.mtg.core.commanderRankWanted
import org.mattshoe.mtg.core.showing
import androidx.compose.runtime.Composition
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.browser.document
import org.mattshoe.mtg.core.Account
import org.w3c.fetch.RequestInit
import org.w3c.fetch.RequestCredentials
import kotlinx.browser.window
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.delay
import kotlinx.coroutines.await
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import org.jetbrains.compose.web.renderComposable
import org.mattshoe.mtg.core.Admin
import org.mattshoe.mtg.core.AdminToken
import org.mattshoe.mtg.core.ApiFailure
import org.mattshoe.mtg.core.AppState
import org.mattshoe.mtg.core.CardDetail
import org.mattshoe.mtg.core.CardQueries
import org.mattshoe.mtg.core.CardRef
import org.mattshoe.mtg.core.CardRow
import org.mattshoe.mtg.core.Completion
import org.mattshoe.mtg.core.DeckCard
import org.mattshoe.mtg.core.DeckEditState
import org.mattshoe.mtg.core.DeckQueries
import org.mattshoe.mtg.core.CountWrite
import org.mattshoe.mtg.core.PeekOf
import org.mattshoe.mtg.core.countingDone
import org.mattshoe.mtg.core.countingStarted
import org.mattshoe.mtg.core.DeckTweak
import org.mattshoe.mtg.core.Tweak
import org.mattshoe.mtg.core.DisassembleState
import org.mattshoe.mtg.core.EntryHistory
import org.mattshoe.mtg.core.FetchList
import org.mattshoe.mtg.core.FetchListState
import org.mattshoe.mtg.core.fetchListsFailedToLoad
import org.mattshoe.mtg.core.fetchListsFailedToSave
import org.mattshoe.mtg.core.findingFetch
import org.mattshoe.mtg.core.savedFetch
import org.mattshoe.mtg.core.find
import org.mattshoe.mtg.core.Export
import org.mattshoe.mtg.core.ExportTo
import org.mattshoe.mtg.core.FacetQueries
import org.mattshoe.mtg.core.FilterUrl
import org.mattshoe.mtg.core.Pull
import org.mattshoe.mtg.core.Found
import org.mattshoe.mtg.core.HistoryEntry
import org.mattshoe.mtg.core.Load
import org.mattshoe.mtg.core.MtgApi
import org.mattshoe.mtg.core.Overlay
import org.mattshoe.mtg.core.PeekCard
import org.mattshoe.mtg.core.PaletteQueries
import org.mattshoe.mtg.core.RenameState
import org.mattshoe.mtg.core.Route
import org.mattshoe.mtg.core.Rows
import org.mattshoe.mtg.core.Scryfall
import org.mattshoe.mtg.core.Share
import org.mattshoe.mtg.core.ShareWhat
import org.mattshoe.mtg.core.StatsQueries
import org.mattshoe.mtg.core.Store
import org.mattshoe.mtg.core.Upload
import org.mattshoe.mtg.core.NewTask
import org.mattshoe.mtg.core.TaskFile
import org.mattshoe.mtg.core.View
import org.mattshoe.mtg.core.query
import org.w3c.dom.HTMLAnchorElement
import org.w3c.dom.HTMLElement
import org.w3c.dom.events.KeyboardEvent
import org.w3c.files.Blob
import org.w3c.files.BlobPropertyBag
import org.w3c.files.File
import org.w3c.files.FileReader
import kotlin.coroutines.resume

/**
 * The web app, on the shared core.
 *
 * Owns `AppState`, runs the queries the core hands it, and renders the
 * shell. Every rule it obeys — which tabs are visible, what a screen
 * needs, whether Apply may be offered, what back dismisses — comes from
 * `:core`, shared with Android.
 */
@JsExport
object MtgApp {

    private var composition: Composition? = null
    private var navComposition: Composition? = null

    /**
     * The network, swappable.
     *
     * Not for tidiness: the shell is where the bugs have been — the
     * address bar, the history stack, what back and Close do to each
     * other — and none of that was reachable by a test because
     * mounting the real thing meant hitting the real database. A test
     * can now drive `MtgApp` itself over a stub and press the buttons.
     */
    private var api = MtgApi()
    private var scryfall = Scryfall()
    internal fun useForTesting(api: MtgApi, scryfall: Scryfall) {
        this.api = api
        this.scryfall = scryfall
    }

    private val scope = CoroutineScope(Dispatchers.Main)

    /**
     * The state lives out here rather than inside the composition
     * because the window listeners — keydown, popstate — have to reach
     * it, and a listener registered per recomposition is a listener
     * registered a hundred times.
     */
    private var held by mutableStateOf(AppState())

    /**
     * The state, and the address bar following it.
     *
     * Every write goes through here rather than through the one
     * callback the composition owns. That callback only fires for
     * things the user clicked *in* a screen — opening a card writes
     * `app` directly from `openNamed`, so the card-in-the-URL support
     * existed and nothing ever drove it. A link to a card was
     * unshareable because the bar never said there was one.
     */
    private var app: AppState
        get() = held
        set(written) {
            // Every write, so a pull lets go of its spinner the moment
            // its page's fetch lands, whichever coroutine landed it.
            val value = written.settled()
            val was = held
            held = value
            // Every write lands here, so the token in `localStorage`
            // cannot fall out of step with the one in memory — not the
            // nav menu's Lock button, not Cmd+L, not whatever reaches
            // this property next. See `AdminToken`.
            AdminToken.sync(store, was.admin, value.admin)
            // The same for the saved Fetch lists: whatever path saved
            // or deleted one, storage follows.
            if (value.fetch.saved != was.fetch.saved) FetchListState.persist(store, value.fetch.saved)
            // And the list on its page, ticks and all, saved or not.
            if (value.fetch.current != was.fetch.current) FetchListState.keep(store, value.fetch.current)
            // And the account's copy, so the phone has them too — once
            // the account's lists have been read, never before.
            // And only a change made here: lists that have just been
            // read are not sent straight back. See `FetchListState.unsent`.
            if (value.admin.signedIn && value.fetch.unsent && value.fetch.saved != was.fetch.saved) {
                sendFetchLists()
            }
            if (value.toast != null && value.toast != was.toast) fadeToast(value.toast!!)
            // Every write, so whichever path put a commander on screen —
            // its page, the carousel, a link — asks for its rank.
            value.commanderRankWanted?.let { askCommanderRank(it) }
            if (value.hash() == was.hash()) return
            // One rule for the whole app: going somewhere is a step
            // you can come back from, and everything else rewrites
            // where you already are.
            //
            // Opening a deck used to go through here as "everything
            // else", because the push lived in the one callback the
            // composition owns and `openDeck` writes `app` directly.
            // So the deck replaced the list in the address bar and
            // back skipped straight past it — the card drawer had the
            // same bug for the same reason.
            if (value.isAStepFrom(was)) pushHash(value) else replaceHash(value)
            // A new screen starts at the top, and one you have been
            // on before opens where you left it — the same rule the
            // back button follows, so the page's own ← Back and the
            // browser's do not land in two different places.
            if (value.route.view != was.route.view || value.route.rest != was.route.rest) {
                Scroll.remember(was.hash())
                Scroll.restore(value.hash())
            }
        }

    private var toastJob: Job? = null

    /**
     * A toast says its piece and goes.
     *
     * It used to stay until something else replaced it, which on a
     * phone meant a full-width bar parked over whatever the screen's
     * own buttons were. The message it carries is a receipt, not a
     * decision, so nothing is lost by it leaving — and it can be put
     * away by hand before then.
     */
    private fun fadeToast(mine: String) {
        toastJob?.cancel()
        toastJob = scope.launch {
            delay(AppState.TOAST_MS)
            if (app.toast == mine) app = app.say(null)
        }
    }

    private var listening = false

    /**
     * Where a finger pulling the page down started, or null when no
     * pull is under way — a second finger, a page scrolled away from
     * the top, or an overlay on top all mean the drag is not a pull.
     */
    private var pullFrom: Double? = null

    /** How far that finger has gone, for the indicator to follow. */
    private var pullDy by mutableStateOf(0.0)
    /**
     * Long enough to finish a word, short enough that a toggle feels
     * immediate. Every filter change asks for a search and a text
     * field changes on every keystroke.
     */
    /** Long enough to read a sentence, short enough to stop mattering. */

    private val searchDebounceMs = 250L
    private var searchJob: Job? = null
    private var lookupJob: Job? = null
    private var commanderJob: Job? = null

    /** The minute tick that keeps a running task's elapsed time current. */
    private var tasksClock: Job? = null
    private var taskDetailJob: Job? = null
    private var findJob: Job? = null
    private var fetchSyncJob: Job? = null
    private var fetchSendJob: Job? = null
    private var tweakJob: Job? = null

    private val store: Store = BrowserStore()

    fun mount(root: HTMLElement, sharedList: String?, token: String) {
        unmount()
        val opening = routeFromHash()
        app = AppState(
            admin = Admin(token.ifBlank { null }),
            history = EntryHistory.load(store),
            fetch = FetchListState.restore(store),
        )
            // A search is a link: the filters travel in the hash, so a
            // URL somebody sent opens the search they were looking at.
            .let { it.restoredSearch(FilterUrl.fromHash(opening.query)) }
            .let { if (sharedList.isNullOrBlank()) it.navigate(opening) else it.withShare(sharedList) }
        listen()
        loadFor(app)
        loadFacets()
        // Asked for rather than awaited: the page is useful to a
        // stranger, so nothing waits to find out whether this one is.
        loadAccount()

        composition = renderComposable(root = root) {
            val state = app

            PullIndicator(travel = Pull.travel(pullDy), refreshing = state.refreshing)

            // Every overlay that opens pushes a history entry, so the
            // back gesture dismisses what is on top instead of
            // navigating out from under it.
            //
            // Except the card, which is in the address bar and gets
            // its entry from there. Counted here as well, it pushed a
            // second one — and Close then popped back to an address
            // that still said `card=`, which the hashchange after it
            // dutifully reopened.
            // `state.historyDepth` and not the overlays' own: a zoomed
            // carousel card is an entry too, so the browser's back
            // zooms it out before it closes anything.
            LaunchedEffect(state.historyDepth) {
                OverlayHistory.sync(state.historyDepth)
            }

            AppShell(
                state = state,
                onState = { next ->
                    val was = app
                    app = next
                    if (next.view != was.view || next.route.rest != was.route.rest) loadFor(next)
                },
                onLoadRules = { loadRules() },
                onCopyRule = { r -> scope.launch { app = app.copiedRule(r, copy(r.copyText)) } },
                // Every one of these marks itself busy *here*, before
                // the coroutine starts, rather than inside it.
                // Launching first and setting the flag in the suspend
                // body leaves a whole frame in which the button is
                // still live, and a frame is all a double tap needs —
                // each call carries its own idempotency key, so two
                // presses are two writes the server is happy to make.

                onSetRole = { person, role ->
                    // One row at a time: the press greys out the row
                    // it was made on and leaves the rest live.
                    if (app.people.changing == null) {
                        app = app.copy(people = app.people.changing(person.key))
                        scope.launch {
                            app = try {
                                api.setRole(token(), person.key, role)
                                app.copy(people = app.people.changed(person.key, role))
                                    .say("${person.shownName} is now $role")
                            } catch (ex: ApiFailure) {
                                app.copy(people = app.people.refused(ex.message ?: "that did not work"))
                                    .say(ex.message ?: "that did not work", failed = true)
                            }
                        }
                    }
                },
                onDeleteAccount = { person ->
                    // `AppShell` has already marked the page busy. A
                    // refusal and a dropped connection both stop the
                    // spinner and leave the bin to try again.
                    scope.launch {
                        app = try {
                            api.deleteAccount(token(), person.key)
                            app.accountDeleted(person.key)
                        } catch (ex: ApiFailure) {
                            app.deleteFailed(ex.message ?: "that did not work")
                        } catch (ex: Exception) {
                            app.deleteFailed("could not reach the server: ${ex.message ?: "no answer"}")
                        }
                    }
                },
                onSearch = { searchSoon() },
                onOpenDeck = { key -> work { openDeck(app, key) } },
                onPreviewEntry = {
                    if (app.entry.canPreview) {
                        app = app.copy(entry = app.entry.working("Checking…"))
                        work {
                            val s = app.entry
                            app.copy(
                                entry = s.previewed(
                                    api.cards(token(), s.direction!!, app.viewing, s.list, dryRun = true),
                                ),
                            )
                        }
                    }
                },
                onApplyEntry = {
                    if (app.entry.canApply) {
                        app = app.copy(entry = app.entry.working("Applying…"))
                        work {
                            // The write, and then out of the wizard.
                            // See `AppState.entryApplied`.
                            val s = app.entry
                            val result = api.cards(token(), s.direction!!, app.viewing, s.list, dryRun = false)
                            app = app.entryApplied(result, now())
                            EntryHistory.save(store, app.history)
                            if (app.view != View.ENTRY) loadFor(app)
                            app
                        }
                    }
                },
                onExport = { where -> work { exportList(app, where) } },
                onShare = { share() },
                onShareDeck = { what, where -> work { shareDeck(app, what, where) } },
                onOpenCard = { row -> openCard(row) },
                onOpenFound = { found -> openFound(found) },
                onOpenNamed = { name, norm, owner -> openNamed(name, norm, owner) },
                onOpenPeeked = { card -> openFromCarousel(card) },
                onTypedName = { c -> nameTyped(c) },
                onDismissNames = { app = app.copy(complete = app.complete.closed()) },
                onCommanderTyped = { c -> commanderTyped(c) },
                onDeckFiles = { files -> readDeckFiles(files) },
                onFind = { term -> find(term) },
                onLookup = { term -> lookup(term) },
                onFiles = { files -> readFiles(files) },
                onReuse = { e -> app = app.copy(entry = app.history.reuse(e)).navigate(View.ENTRY) },
                onClearHistory = {
                    app = app.copy(history = app.history.cleared())
                    EntryHistory.save(store, app.history)
                },
                onEditDeck = { key -> editDeck(key) },
                onAddCard = { startTweak(null, Tweak.ADD) },
                onTweak = { card, kind -> startTweak(card, kind) },
                onCount = { write -> count(write) },
                onTweakState = { next -> app = app.copy(deckTweak = next) },
                onTweakFind = { term -> findForTweak(term) },
                onTweakPreview = {
                    claim(
                        app.deckTweak?.ready == true,
                        { app.copy(deckTweak = app.deckTweak?.working()) },
                    ) { planTweak(app) }
                },
                onTweakApply = {
                    claim(
                        app.deckTweak?.canApply == true,
                        { app.copy(deckTweak = app.deckTweak?.working()) },
                    ) { applyTweak(app) }
                },
                onReviewDeck = {
                    claim(
                        app.deckEdit?.canReview == true,
                        { app.copy(deckEdit = app.deckEdit?.working()) },
                    ) { reviewDeck(app) }
                },
                onSaveDeck = {
                    claim(
                        app.deckEdit?.canSave == true,
                        { app.copy(deckEdit = app.deckEdit?.working()) },
                    ) { saveDeck(app) }
                },
                onAskDisassemble = { key -> askDisassemble(key) },
                onAskRename = { key -> askRename(key) },
                onSaveRename = {
                    claim(
                        app.rename?.canSave == true,
                        { app.copy(rename = app.rename?.working()) },
                    ) { renameDeck(app) }
                },
                onDisassemble = {
                    claim(
                        app.disassemble?.canGo == true,
                        { app.copy(disassemble = app.disassemble?.working()) },
                    ) { disassemble(app) }
                },
                onCheckNames = {
                    claim(
                        app.newDeck.busy == null,
                        { app.copy(newDeck = app.newDeck.working("Checking every name…")) },
                    ) { checkNames(app) }
                },
                onCreateDeck = {
                    claim(
                        app.newDeck.canCreate,
                        { app.copy(newDeck = app.newDeck.working("Creating…")) },
                    ) { createDeck(app) }
                },
                onTaskFiles = { files -> readTaskFiles(files) },
                onSendTask = { sendTask() },
                onCancelTask = { cancelTask(it) },
                onFetch = { fetchCards() },
                onSaveFetch = { app = app.savedFetch(now()) },
                onRefresh = { refresh() },
            )
        }
    }

    /**
     * The menu, into the top bar's own slot.
     *
     * A second composition rather than part of the shell, because the
     * header is static markup and a menu drawn at the top of the page
     * hangs below the bar it belongs to. Both read the one `app`, so
     * they cannot disagree about which view is current.
     */
    fun mountNav(root: HTMLElement) {
        navComposition?.dispose()
        navComposition = renderComposable(root = root) {
            AppNav(
                app,
                onState = { next ->
                    val was = app
                    app = next
                    if (next.view != was.view || next.route.rest != was.route.rest) loadFor(next)
                },
                onSignIn = { window.location.href = api.signInUrl(window.location.hash) },
                onSignOut = { signOut() },
            )
        }
    }

    fun unmount() {
        // The offsets belong to the app that recorded them.
        Scroll.forget()
        navComposition?.dispose()
        navComposition = null
        composition?.dispose()
        composition = null
        // Nothing to unlock here: the shell's `DisposableEffect`
        // releases the page as the composition goes away.
        //
        // Work launched and not yet run would otherwise run anyway,
        // against whatever `api` the next mount brought.
        scope.coroutineContext.cancelChildren()
    }

    // ------------------------------------------------------- listeners

    /**
     * The page on screen, pulled down: asked for again, the way
     * arriving on it asks. The phone's `refresh` is the same two lines.
     */
    private fun refresh() {
        app = app.refreshed()
        loadFor(app)
    }

    /** A pull, for a test that cannot drag the page. */
    internal fun refreshForTesting() = refresh()

    private fun listen() {
        if (listening) return
        listening = true

        // Pull to refresh, on every page. Matt: "Every page should be
        // able to pull to refresh". Installed from a standalone home
        // screen app, which is how the site is used on a phone, the
        // browser offers no pull of its own — and in a tab its own
        // pull reloads the whole app — so `app.css` turns that off and
        // this is the one pull there is. Touch events and not pointer
        // events: the browser cancels a pointer as soon as it decides
        // the drag is a scroll, which a pull down from the top is.
        val passive: dynamic = js("({passive: true})")
        window.addEventListener("touchstart", { raw ->
            val touches = raw.asDynamic().touches
            pullDy = 0.0
            pullFrom = if (touches.length == 1 && window.scrollY <= 0.0 && app.overlays.stack.isEmpty()) {
                (touches[0].clientY as Number).toDouble()
            } else {
                null
            }
        }, passive)
        window.addEventListener("touchmove", { raw ->
            val from = pullFrom ?: return@addEventListener
            val touches = raw.asDynamic().touches
            if (touches.length != 1) {
                pullFrom = null
                pullDy = 0.0
                return@addEventListener
            }
            pullDy = (touches[0].clientY as Number).toDouble() - from
        }, passive)
        listOf("touchend", "touchcancel").forEach { name ->
            window.addEventListener(name, {
                val fires = name == "touchend" && pullFrom != null && Pull.fires(pullDy)
                pullFrom = null
                pullDy = 0.0
                if (fires) refresh()
            }, passive)
        }

        window.addEventListener("keydown", { raw ->
            val e = raw as KeyboardEvent
            // Left and right step along a deck while a card is open.
            // Only there, and never while something is being typed
            // into, where the arrows move a caret.
            if (app.view == View.CARD && !e.defaultPrevented && !typingInto(e)) {
                val step = when (e.key) {
                    "ArrowLeft" -> app.previousCard
                    "ArrowRight" -> app.nextCard
                    else -> null
                }
                if (step != null) {
                    e.preventDefault()
                    openNamed(step.name, step.nameNorm, "")
                    return@addEventListener
                }
            }
            val next = app.onBrowserKey(e)
            if (next != null) {
                e.preventDefault()
                val was = app
                app = next
                if (next.view != was.view) loadFor(next)
            }
        })

        // Closing the tab is the one exit that loses the list: every
        // other way out keeps it, because the state lives above the
        // wizard. The browser will only show its own wording, but it
        // will not let the page go without asking.
        window.addEventListener("beforeunload", { raw ->
            if (!app.entry.unsaved) return@addEventListener
            raw.preventDefault()
            raw.asDynamic().returnValue = "Your list has not been written to the collection yet."
        })

        // A hand on the screen outranks a restore still in progress.
        // The chase runs for two seconds so it can outlast a slow
        // search, and without this it would drag the page back under
        // somebody who had already started scrolling.
        listOf("touchstart", "wheel").forEach { name ->
            window.addEventListener(name, { Scroll.theyTookOver() }, js("({passive: true})"))
        }

        // Back at the front: the account's Fetch lists are read again,
        // so one saved on another device while this tab was hidden is
        // there. Sibling of Android's `onResume`.
        document.addEventListener("visibilitychange", {
            if (document.asDynamic().visibilityState != "hidden") syncFetchLists()
        })

        window.addEventListener("popstate", {
            // An entry this code popped on purpose, closing an overlay
            // by its own X. The overlay is already gone.
            if (OverlayHistory.expected()) return@addEventListener
            app.dismissTop()?.let { app = it }
        })

        window.addEventListener("hashchange", {
            // `held` rather than `app` throughout: the setter would
            // write the address back while the browser is telling us
            // it changed.
            val route = routeFromHash()
            if (route.view != app.view || route.rest != app.route.rest) {
                Scroll.remember(app.hash())
                held = app.navigate(route)
                    .let { if (route.view != View.LIBRARY) it else it.restoredSearch(FilterUrl.fromHash(route.query)) }
                loadFor(app)
                // The browser has no navigation to restore a scroll
                // offset for, so going back lands wherever the screen
                // being left happened to be.
                Scroll.restore(app.hash())
            }
        })
    }

    /**
     * The lists the filter panel offers, read once.
     *
     * Twelve small reads rather than a bespoke endpoint that would
     * have to be kept in step with the panel. A failure is silent: the
     * panel falls back to its typed fields and the rest of the app does
     * not care.
     */
    private fun loadFacets() {
        if (app.facets.loaded) return
        scope.launch {
            try {
                // Four reads, not thirteen. Eleven round trips on
                // every cold load queued behind each other at the one
                // database the search was also using, which is what
                // "D1 is overloaded" looked like from here.
                val all = FacetQueries.everything.map { api.query(it).let { r -> r.cols to r.rows } }
                val d = api.query(FacetQueries.decks)
                app = app.copy(
                    facets = FacetQueries.decodeEverything(
                        all,
                        FacetQueries.decodeDecks(d.cols, d.rows),
                    ),
                )
            } catch (e: Exception) {
                // A panel with typed fields instead of checkbox lists is
                // still a usable panel.
            }
        }
    }

    // ------------------------------------------------------------ work

    /**
     * Claim the action, then do it.
     *
     * `work` only launches, and on this dispatcher the body does not
     * start until the event loop comes back round — so a flag set as
     * the first line of the suspend function is set a whole frame
     * after the press. Both halves of a double tap get through that
     * gap, and because every call carries its own idempotency key the
     * server treats them as two separate pieces of work: a deck made
     * twice, a list added twice.
     *
     * So the flag is written here, synchronously, between the press
     * and the launch. The gate in front of it is the same one the
     * button is disabled by, which means a press that gets through
     * anyway — a stale frame, a keyboard, a script — is refused on
     * the same terms.
     */
    private fun claim(allowed: Boolean, mark: () -> AppState, block: suspend () -> AppState) {
        if (!allowed) return
        app = mark()
        work(block)
    }

    /** Off to the network and back, with the failure surfaced as a toast. */
    private fun work(block: suspend () -> AppState) {
        scope.launch {
            app = try {
                block()
            } catch (e: ApiFailure) {
                app.broke(e.message ?: "something went wrong")
            } catch (e: Exception) {
                app.broke(e.message ?: e.toString())
            }
        }
    }

    private fun token() = app.admin.token.orEmpty()

    /**
     * Fetch what a view needs, and say so while it is happening.
     *
     * Decks and Stats used to go straight to `work`, which leaves
     * `busy` false — so the page rendered its empty state, "No decks
     * yet", over a load that was still in flight, and kept rendering
     * it if the load failed because the failure went to a toast
     * instead of to the page. It read as the decks having vanished.
     */
    /**
     * Nothing scoped is fetched before there is a collection to scope
     * it to.
     *
     * The three pages below are somebody's collection. Until the
     * server has said who this session is, or a key in the address
     * has been resolved, there is no "somebody" — and asking anyway
     * read every collection at once, which is how Kayla's decks got
     * onto Matt's screen. `AppState.collectionKnown` is the gate, and
     * the queries refuse an empty owner as well, so a shell
     * forgetting this cannot leak a row.
     */
    private fun loadFor(s: AppState) {
        // Every visit to Fetch reads the account's lists again. It used
        // to ask only when the first read had failed, so a list saved
        // on the laptop never reached a page that was already open.
        // Matt: "I DON'T SEE YOUR UPDATES TO THE LIST ON MY ANDROID APP".
        if (s.view == View.FETCH) syncFetchLists()
        if (!s.collectionKnown && s.view in View.COLLECTION) return
        when (s.view) {
            // Only if the rows on screen do not already answer it.
            // Coming back from a card asked the database for the same
            // hundred cards again, and emptied the grid to do it.
            View.LIBRARY -> if (!s.library.fresh) searchSoon()

            // The tiles, or one person's Library: `search` is scoped
            // by `viewing`, which is the key in the address here.
            View.USERS -> if (s.route.rest.isNotEmpty()) {
                if (!s.library.fresh) searchSoon()
            } else {
                app = app.fetching(View.USERS)
                intoPage(View.USERS) { loadUsers() }
            }

            View.DECKS -> {
                app = app.fetching(View.DECKS)
                intoPage(View.DECKS) {
                    if (s.route.rest.isEmpty()) loadDecks() else openDeck(s, s.route.rest)
                }
            }

            View.STATS -> {
                app = app.fetching(View.STATS)
                intoPage(View.STATS) { loadStats(s) }
            }

            // Matt: "the server logs page shows no logs". Nothing here
            // asked for them, so the page drew its empty state over a
            // list nobody had fetched.
            View.LOGS -> {
                app = app.fetching(View.LOGS)
                intoPage(View.LOGS) {
                    // Asked first, then copied: see `loadPeople`.
                    val found = api.logs(token())
                    app.copy(logs = app.logs.loaded(found))
                }
            }

            View.ADMIN -> {
                app = app.fetching(View.ADMIN)
                intoPage(View.ADMIN) { loadPeople() }
                loadReleases()
                if (s.route.rest.isEmpty()) loadTasks()
                // A task's own page, by its address or a tap.
                s.openTaskKey?.let { loadTaskDetail(it) }
            }

            // A card reached by its own address — a link somebody
            // sent, a reload, the back button — rather than by a tap
            // that already knew the card's real name.
            View.CARD -> s.cardRef?.let { ref ->
                if (app.card?.nameNorm != ref.nameNorm) {
                    app = app.copy(
                        card = CardDetail(name = ref.nameNorm, nameNorm = ref.nameNorm).loading(),
                    )
                }
                val label = app.card?.name ?: ref.nameNorm
                intoPage(View.CARD) { loadCard(ref.nameNorm, label) }
            } ?: Unit

            View.GUIDE -> if (s.onRules) loadRules()

            else -> Unit
        }
    }

    /**
     * The Comprehensive Rules, for the Guide's rules page: the whole
     * text file, relayed by the Worker, parsed here by `RuleBook`.
     * Once per visit to the app; a load under way or already done is
     * left alone. A failure clears the spinner and says why, and Try
     * again comes back here. Sibling of Android's `loadRules`.
     */
    private fun loadRules() {
        if (app.rules.busy || app.rules.book != null) return
        app = app.copy(rules = app.rules.loading())
        scope.launch {
            app = try {
                // Asked first, then copied, so a search typed while it
                // loaded is kept. See `loadPeople`.
                val text = api.rules()
                app.copy(rules = app.rules.loaded(text))
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                app.copy(rules = app.rules.failed(e.message ?: "that did not work"))
            }
        }
    }

    /**
     * Like `work`, but a failure lands on the screen that asked for it
     * rather than in a toast that has already gone by the time the
     * empty state is read.
     */
    private fun intoPage(view: View, block: suspend () -> AppState) {
        scope.launch {
            app = try {
                block()
            } catch (e: ApiFailure) {
                app.fetchFailed(e.message ?: "something went wrong", view)
            } catch (e: Exception) {
                app.fetchFailed(e.message ?: e.toString(), view)
            }
        }
    }

    /**
     * Put the search in the address bar without adding a history step.
     *
     * `location.hash =` would push one per keystroke; `replaceState`
     * keeps the link shareable and the back button useful.
     */
    /** Somewhere new. Back should come back here. */
    private fun pushHash(s: AppState) {
        try {
            window.history.pushState(window.history.state, "", s.hash())
        } catch (e: Throwable) {
            replaceHash(s)
        }
    }

    private fun replaceHash(s: AppState) {
        val hash = s.hash()
        try {
            window.history.replaceState(window.history.state, "", hash)
        } catch (e: Throwable) {
            // Not worth failing a search over.
        }
    }

    /** The only path to a search, so a burst of changes is one read. */
    private fun searchSoon() {
        searchJob?.cancel()
        app = app.copy(library = app.library.loading())
        searchJob = scope.launch {
            delay(searchDebounceMs)
            app = try {
                search(app)
            } catch (e: kotlinx.coroutines.CancellationException) {
                // A newer search replaced this one. Not a failure, and
                // writing one put "Search failed: Job was cancelled"
                // over the grid every time a filter changed mid-flight.
                throw e
            } catch (e: ApiFailure) {
                app.copy(library = app.library.failed(e.message ?: "something went wrong"))
            } catch (e: Exception) {
                app.copy(library = app.library.failed(e.message ?: e.toString()))
            }
        }
    }

    private suspend fun search(s: AppState): AppState {
        // Scoped to the collection on screen, which is your own
        // unless the address names somebody else's.
        val (page, count) = Load.library(s.scopedLibrary())
        val rows = api.query(page)
        val total = api.query(count)
        return app.copy(
            library = app.library.loaded(Rows.cards(rows.cols, rows.rows), Rows.count(total.rows)),
        )
    }

    /**
     * The deck list, re-read.
     *
     * It builds on whatever `app` holds when the read comes back,
     * not on a state captured before it — anything that landed while
     * it was in flight would otherwise be thrown away. It took no
     * argument for exactly that reason, and the two callers that
     * passed one had their work quietly discarded: a created deck
     * stayed on "Creating…" for as long as anybody was willing to
     * watch it.
     */
    /** Everybody's collection, for the Users tab. Sibling of the phone's `loadUsers`. */
    private suspend fun loadUsers(): AppState {
        val r = api.query(UserQueries.all())
        return app.copy(users = app.users.loaded(UserQueries.decode(r.cols, r.rows)))
    }

    private suspend fun loadDecks(): AppState {
        // One collection's decks, not every deck in the database.
        // The collection on screen, or every one of them for a reader
        // the server has said is nobody. Never an empty owner: that is
        // "nobody said yet", which `DeckQueries` refuses outright.
        val r = api.query(DeckQueries.all(app.viewing.ifEmpty { DeckQueries.EVERY }))
        return app.copy(decks = app.decks.loaded(DeckQueries.decode(r.cols, r.rows)))
    }

    private suspend fun openDeck(s: AppState, key: String): AppState {
        // The list first, because the header needs the deck's own row.
        if (app.decks.decks.isEmpty()) app = loadDecks()
        // A deck somebody else shared is not on this collection's
        // shelf, so its own row is asked for by its key. None at all
        // is a key that names no deck, which is said, not spun on.
        val row = if (!app.decks.needsRow(key)) null else {
            val one = api.query(DeckQueries.one(key))
            DeckQueries.decode(one.cols, one.rows).firstOrNull()
                ?: return app.copy(decks = app.decks.missing(key))
        }
        val r = api.query(DeckQueries.cards(key))
        // Read `app` again rather than the copy captured before the
        // query: anything that landed while it was in flight — the
        // facet lists, a toast — would otherwise be thrown away.
        val opened = app.copy(decks = app.decks.opened(key, DeckQueries.decodeCards(r.cols, r.rows), row))
            .navigate(Route(View.DECKS, key))
        // The tokens come from Scryfall and land behind the list
        // rather than holding it up. A deck that shows its cards and
        // fills in its tokens a moment later is right; one that waits
        // on a second service to show anything is not.
        loadTokens(key)
        return opened
    }

    private fun loadTokens(key: String) {
        scope.launch {
            val found = scryfall.tokens(app.decks.scryfallIds)
            // Still the same deck? Opening another one while this was
            // in flight must not hang the first deck's tokens on it.
            if (app.decks.openKey == key) {
                app = app.copy(decks = app.decks.withTokens(found))
            }
        }
    }

    /**
     * Who is there, for Admin Settings.
     *
     * The server refuses this to anybody without the role, so the
     * failure path is as real as the happy one — an ordinary account
     * that reaches the address sees the refusal rather than an empty
     * list that looks like an empty database.
     */
    private suspend fun loadPeople(): AppState = try {
        // Asked first, then copied. `app.copy(people = ...(api.people()))`
        // reads `app` before the call suspends and writes that snapshot
        // back when it returns, over whatever landed meanwhile — which
        // was the release notes, loading beside this, left on "Loading…"
        // for good. Android's `loadPeople` did exactly that.
        val found = api.people(token())
        app.copy(people = app.people.loaded(found))
    } catch (ex: ApiFailure) {
        app.copy(people = app.people.failed(ex.message ?: "that did not work"))
    }

    /**
     * The builds that shipped, for the release notes on Admin Settings.
     *
     * Beside the people rather than after them: neither should wait on
     * the other. From the Worker, which keeps GitHub's list. Once
     * per visit to the list; a person's page reuses what is there.
     */
    private fun loadReleases() {
        if (app.releases.busy || app.releases.rows.isNotEmpty()) return
        app = app.copy(releases = app.releases.loading())
        scope.launch {
            app = try {
                // Asked first, then copied. See `loadPeople`.
                val found = api.releases()
                app.copy(releases = app.releases.loaded(found))
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                app.copy(releases = app.releases.failed(e.message ?: "that did not work"))
            }
        }
    }

    /**
     * One task's page, from the Worker and nobody else: the row, its
     * text and its files. A load already under way for the same task is
     * left to finish. Sibling of Android's `loadTaskDetail`.
     */
    private fun loadTaskDetail(key: String) {
        if (taskDetailJob?.isActive == true && app.taskDetail?.key == key) return
        val had = app.taskDetail?.takeIf { it.key == key }
        app = app.copy(taskDetail = (had ?: TaskDetail(key)).loading())
        taskDetailJob = scope.launch {
            val loaded = try {
                api.task(token(), key)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                (app.taskDetail?.takeIf { it.key == key } ?: TaskDetail(key)).failed(e.message ?: "that did not work")
            }
            // Over a Cancel task question, or a cancel on its way, those stay.
            app.taskDetail?.takeIf { it.key == key }?.let { app = app.copy(taskDetail = it.reloaded(loaded)) }
        }
    }

    /**
     * The intake requests and where each one is, for Admin Settings.
     *
     * Every visit to the list, unlike the release notes: a task's
     * status changes minute to minute. Opening one person is the same
     * view and does not ask again. Sibling of Android's `loadTasks`.
     */
    private fun loadTasks() {
        if (app.tasks.busy || app.tasks.fresh) return
        app = app.copy(tasks = app.tasks.loading())
        scope.launch {
            app = try {
                val found = api.tasks(token())
                app.copy(tasks = app.tasks.loaded(found).at(kotlin.js.Date.now().toLong()))
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                app.copy(tasks = app.tasks.failed(e.message ?: "that did not work"))
            }
        }
        tasksClock?.cancel()
        tasksClock = scope.launch {
            while (true) {
                delay(60_000)
                if (app.view != View.ADMIN || app.route.rest.isNotEmpty()) break
                app = app.copy(tasks = app.tasks.at(kotlin.js.Date.now().toLong()))
            }
        }
    }

    /**
     * The account's saved Fetch lists, so the ones saved on the phone
     * are here too. Sibling of Android's `syncFetchLists`.
     */
    private fun syncFetchLists() {
        val who = app.admin.account ?: return
        if (fetchSyncJob?.isActive == true) return
        fetchSyncJob = scope.launch {
            app = try {
                val theirs = api.fetchLists(token())
                val merge = FetchListState.firstSync(store)
                val next = app.copy(fetch = app.fetch.adopted(theirs, merge))
                FetchListState.syncedAs(store, who.key)
                next
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                app.fetchListsFailedToLoad(e.message ?: "that did not work")
            }
            // A send that failed goes again. With the last list deleted
            // there is no next change to carry it, and the list came
            // back on the next launch.
            if (app.fetch.unsent) sendFetchLists()
        }
    }

    /**
     * Every saved list to the account, after a change. A tick is a
     * change, so a run of them is one send: each cancels the one before.
     */
    private fun sendFetchLists() {
        fetchSendJob?.cancel()
        fetchSendJob = scope.launch {
            delay(FetchListState.SEND_MS)
            try {
                // Read first, and send the account's lists with this
                // page's changes laid over them. The lists go as one
                // set, so sending this page's copy of all of them wrote
                // its older copy of a list over one saved elsewhere
                // since. See `FetchListState.adopted`.
                val merged = app.fetch.adopted(api.fetchLists(token()), merge = false).saved
                api.saveFetchLists(token(), merged)
                app = app.copy(fetch = app.fetch.adopted(merged, merge = false))
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                app = app.fetchListsFailedToSave(e.message ?: "that did not work")
            }
        }
    }

    /**
     * The Fetch list: the owned printings of every card on the list,
     * and every rarity Scryfall knows them at, filed by `FetchList`.
     */
    private fun fetchCards() {
        // Onto the list's own page first, so what follows — the
        // loading view, the answer or what went wrong — is drawn there.
        val s = app.findingFetch()
        app = s
        val q = FetchList.query(s.fetch.entries.map { it.key }, s.viewing)
        if (q == null) {
            app = app.copy(fetch = app.fetch.failed(FetchList.NO_COLLECTION))
            return
        }
        app = app.fetching(View.FETCH)
        val list = s.fetch.list
        intoPage(View.FETCH) {
            // The filing goes on screen as soon as the collection
            // answers; Scryfall's Also check follows. See `FetchList.find`.
            val done = FetchList.find(api, scryfall, s.fetch.entries, s.viewing) { filed ->
                app = app.copy(fetch = app.fetch.filed(list, filed))
            }
            app.copy(fetch = app.fetch.checked(list, done))
        }
    }

    private suspend fun loadStats(s: AppState): AppState {
        val scope = s.statsScope()
        val r = api.query(StatsQueries.totals(scope))
        // Every stack, for the charts. Either failing fails the page,
        // so the totals never sit over charts from another collection.
        val c = api.query(StatsQueries.cards(scope))
        return app.copy(
            stats = app.stats.scopedTo(scope.owner)
                .loaded(StatsQueries.decode(r.cols, r.rows), StatsQueries.decodeCards(c.cols, c.rows)),
        )
    }

    // ------------------------------------------------------ card detail

    private fun openCard(row: CardRow) {
        openNamed(row.fullName, row.nameNorm, row.owner)
    }

    /**
     * A card opened from somewhere that knows its `name_norm`.
     *
     * `openFound` lowercases the display name to get one, which is
     * near enough for the palette and wrong for anything with an
     * accent or an em dash in it. A deck list has the real column.
     */
    private fun openNamed(name: String, nameNorm: String, owner: String) {
        // The owner is what the row was found under, not part of the
        // card: the page shows every owner's copies.
        app = app.openCard(CardRef(nameNorm), name)
        work { loadCard(nameNorm, name) }
    }

    /**
     * "Full details" on the carousel's sheet.
     *
     * The carousel's history entry is **forgotten** rather than
     * popped. `OverlayHistory` closes an overlay by calling
     * `history.back()`, which is asynchronous — so closing the
     * carousel and opening the card in the same gesture queued a pop
     * that landed after the card's own address had been pushed and
     * took it straight back off. The card page appeared and vanished
     * and the address bar still said the deck.
     *
     * The card's address supersedes the entry instead: `forget`
     * brings the depth down without asking the browser for anything,
     * and the push that follows is what the back gesture lands on.
     */
    /**
     * Who is signed in, asked of the server rather than remembered.
     *
     * The session is an HttpOnly cookie this page cannot read, which
     * is the point of it — so the only way to know is to ask, and the
     * answer stays true after the cookie expires.
     *
     * `credentials: 'include'` because the API is on another domain:
     * without it the browser sends no cookie at all and everybody is
     * a stranger. Written as a cast because Kotlin's binding for the
     * enum has no member for it.
     */
    private fun loadAccount() {
        scope.launch {
            val who = runCatching { fetchAccount() }.getOrNull()
            // Settled either way: "nobody" is an answer, and the
            // scoped pages are waiting on one before they fetch.
            app = app.copy(
                admin = if (who != null) app.admin.signIn(who) else app.admin.settle(),
            )
            syncFetchLists()
            // Arrived without naming a collection? Go to your own, and
            // put its key in the address — so the link in the bar is
            // one that can be copied and handed to somebody else.
            // Replaced rather than pushed: it is where you already
            // are, not somewhere you went, so Back must not come back
            // to the address you are being moved off.
            app.homeRoute()?.let { home ->
                window.history.replaceState(null, "", home.toHash())
                app = app.copy(route = home)
            }
            // A gated route was held rather than bounced while the
            // answer was out — a bookmark to `#/entry` must not land
            // on the Library every time — so land it again now that
            // there is an answer to land it against.
            app = app.navigate(app.route)
            resolveCollection()
            // Whatever was waiting on who this is can go now.
            if (app.route.collection.isEmpty()) loadFor(app)
        }
    }

    /**
     * The key in the address, turned into whose collection it is.
     *
     * `cards.owner` holds a slug and an address holds a key, and only
     * the server knows which is which — which is the point: an
     * address names a collection and says nothing at all about who
     * may edit it.
     */
    private fun resolveCollection() {
        val key = app.route.collection
        if (key.isEmpty()) {
            app = app.browsing("")
            // An account with no key in the address is still a
            // collection: their own.
            if (app.collectionKnown) loadFor(app)
            return
        }
        scope.launch {
            val res = runCatching {
                window.fetch("${MtgApi.DEFAULT_BASE}/c/$key").await()
            }.getOrNull()
            if (res == null || !res.ok) {
                app = app.say("no collection at that address", failed = true)
                return@launch
            }
            val body = res.json().await().asDynamic()
            val found = body.key as? String ?: return@launch
            app = app.browsing(found)
            loadFor(app)
        }
    }

    private suspend fun fetchAccount(): Account? {
        val res = window.fetch(
            "${MtgApi.DEFAULT_BASE}/auth/me",
            RequestInit(credentials = "include".unsafeCast<RequestCredentials>()),
        ).await()
        if (!res.ok) return null
        val body = res.json().await().asDynamic()
        val key = (body.key as? String)?.takeIf { it.isNotEmpty() } ?: return null
        return Account(
            key = key,
            name = body.name as? String,
            avatar = body.avatar as? String,
            role = (body.role as? String) ?: "user",
        )
    }

    private fun signOut() {
        scope.launch {
            runCatching {
                window.fetch(
                    "${MtgApi.DEFAULT_BASE}/auth/logout",
                    RequestInit(method = "POST", credentials = "include".unsafeCast<RequestCredentials>()),
                ).await()
            }
            // The next account to sign in reads its own lists before
            // anything is sent on its behalf.
            fetchSendJob?.cancel()
            app = app.copy(admin = app.admin.signOut(), fetch = app.fetch.copy(synced = false)).navigate(app.route)
        }
    }

    private fun openFromCarousel(card: PeekCard) {
        OverlayHistory.forget(1)
        app = app.closing(Overlay.CARD_PEEK)
        openNamed(card.title, card.nameNorm, app.decks.open?.owner.orEmpty())
    }

    private fun openFound(found: Found) {
        val norm = found.name.lowercase()
        app = app.closing(Overlay.PALETTE).openCard(CardRef(norm), found.name)
        work { loadCard(norm, found.name) }
    }

    private suspend fun loadCard(nameNorm: String, label: String): AppState {
        val answers = Load.card(nameNorm, app.cardScope).map { api.query(it).let { a -> a.cols to a.rows } }
        return app.showing(Load.cardDetail(nameNorm, label, answers))
    }

    /**
     * A commander's rank among commanders, from EDHREC through the
     * Worker. `:core` says which card; this only asks. A failure is no
     * rank rather than a toast: it is a detail on a page that works
     * without it. Sibling of Android's `askCommanderRank`.
     */
    private fun askCommanderRank(name: String) {
        app = app.askingCommanderRank(name)
        scope.launch {
            val found = try {
                api.commanderRank(name)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                CommanderRank(null, null)
            }
            app = app.commanderRankFound(name, found)
        }
    }

    // ---------------------------------------------------- find and hint

    /** Debounced, and the one in flight is abandoned when a newer starts. */
    private fun find(term: String) {
        findJob?.cancel()
        findJob = scope.launch {
            delay(Completion.DEBOUNCE_MS.toLong())
            try {
                val r = api.query(PaletteQueries.find(term))
                // `term` and not the current one: a slow answer to a word
                // that has since been typed over is dropped rather than
                // shown under what is now in the box.
                app = app.copy(
                    palette = app.palette.found(PaletteQueries.decode(r.cols, r.rows), term),
                )
            } catch (e: Exception) {
                // Typing fast. Not worth an error in a convenience.
            }
        }
    }

    /**
     * The card-name box changed.
     *
     * Against `app`, which is now, rather than against a state the
     * composition captured, which is whenever it last drew. Two edits
     * inside one frame — type a name, clear it — compared the new
     * name with itself, decided nothing had moved, and left the
     * narrowed results on screen under an empty box.
     *
     * Only a real change asks the database again. Everything else the
     * suggestion list reports is a list opening or closing, and a
     * search for each of those turned every touch on a phone into a
     * reload.
     */
    private fun nameTyped(c: Completion) {
        val was = app.complete.term
        app = app.typedCardName(c)
        if (c.term == was) return
        if (c.worthAsking) lookup(c.term)
        searchSoon()
    }

    /**
     * The commander box, which has its own suggestions.
     *
     * Separate from the Library's: typing a commander here must not
     * rewrite the search filter on a screen nobody is looking at.
     */
    private fun commanderTyped(c: Completion) {
        val was = app.newDeck.hint.term
        app = app.copy(newDeck = app.newDeck.hinting(c))
        if (c.term == was || !c.worthAsking) return
        commanderJob?.cancel()
        commanderJob = scope.launch {
            delay(Completion.DEBOUNCE_MS.toLong())
            val names = scryfall.complete(c.term)
            app = app.copy(newDeck = app.newDeck.copy(hint = app.newDeck.hint.suggested(names)))
        }
    }

    /**
     * A file dropped on the wizard's card list.
     *
     * The same reading and the same limits as mass entry, landing in
     * the wizard instead of the entry box.
     */
    private fun readDeckFiles(files: List<File>) {
        // `AppState.uploaded` sends it to the deck's list while the
        // wizard is open — the same rule Android's one picker follows.
        readFiles(files)
    }

    private fun lookup(term: String) {
        lookupJob?.cancel()
        lookupJob = scope.launch {
            delay(Completion.DEBOUNCE_MS.toLong())
            val names = scryfall.complete(term)
            app = app.copy(complete = app.complete.suggested(names))
        }
    }

    // ---------------------------------------------------------- export

    private suspend fun exportList(s: AppState, where: ExportTo): AppState {
        val r = api.query(Export.query(s.library.filters))
        val text = Export.decklist(Rows.cards(r.cols, r.rows))
        return when (where) {
            ExportTo.FILE -> {
                download(Export.filename(today()), text)
                app.say("Exported ${r.rows.size} cards")
            }

            ExportTo.CLIPBOARD -> {
                if (copy(text)) app.say("${r.rows.size} cards copied")
                else app.say("could not reach the clipboard", failed = true)
            }
        }
    }

    /**
     * The open deck, handed over.
     *
     * The link is this page. The list is the deck itself, which is
     * what somebody wants when they are going to build it rather than
     * read about it — and it needs no read, because the cards are
     * already on screen.
     */
    private suspend fun shareDeck(s: AppState, what: ShareWhat, where: ExportTo): AppState {
        val deck = s.decks.open ?: return s.say("No deck open", failed = true)
        val text = when (what) {
            ShareWhat.LINK -> Share.link(s)
            ShareWhat.DECKLIST -> Export.deck(s.decks.cards)
        }
        val name = when (what) {
            ShareWhat.LINK -> Export.deckFilename(deck.name, "link")
            ShareWhat.DECKLIST -> Export.deckFilename(deck.name, today())
        }
        return when (where) {
            ExportTo.FILE -> {
                download(name, text)
                app.say(if (what == ShareWhat.LINK) "Link downloaded" else "${s.decks.totalCards} cards exported")
            }

            ExportTo.CLIPBOARD ->
                if (copy(text)) {
                    app.say(if (what == ShareWhat.LINK) "Link copied" else "${s.decks.totalCards} cards copied")
                } else {
                    app.say("could not reach the clipboard", failed = true)
                }
        }
    }

    /**
     * A link to what is on screen, on the clipboard.
     *
     * The share sheet where there is one — a phone browser — and the
     * clipboard everywhere else, which is what a desk actually wants.
     */
    private fun share() {
        val url = Share.link(app)
        val nav = window.navigator.asDynamic()
        if (nav.share != null) {
            try {
                nav.share(js("({})").unsafeCast<Any>().also {
                    it.asDynamic().title = Share.title(app)
                    it.asDynamic().url = url
                })
                return
            } catch (e: Throwable) {
                // No share sheet after all. The clipboard still works.
            }
        }
        scope.launch { app = if (copy(url)) app.say("Link copied") else app.say(url) }
    }

    /** True when it landed. `writeText` is a promise and can be refused. */
    private suspend fun copy(text: String): Boolean = try {
        val clip = window.navigator.asDynamic().clipboard
        if (clip == null) {
            false
        } else {
            (clip.writeText(text) as kotlin.js.Promise<Unit>).await()
            true
        }
    } catch (e: Throwable) {
        false
    }

    private fun download(name: String, text: String) {
        val blob = Blob(arrayOf(text), BlobPropertyBag(type = "text/plain"))
        val url = org.w3c.dom.url.URL.createObjectURL(blob)
        val a = document.createElement("a") as HTMLAnchorElement
        a.href = url
        a.setAttribute("download", name)
        document.body?.appendChild(a)
        a.click()
        a.remove()
        org.w3c.dom.url.URL.revokeObjectURL(url)
    }

    // ------------------------------------------------------------ files

    private fun readFiles(files: List<File>) {
        if (files.isEmpty()) return
        scope.launch {
            val chunks = mutableListOf<String>()
            val names = mutableListOf<String>()
            for (f in files) {
                val bytes = (f.size as Number).toLong()
                if (Upload.tooBig(bytes)) {
                    app = app.say("${f.name} is too big (${Upload.size(bytes)})", failed = true)
                    continue
                }
                val text = readText(f)
                if (text == null) app = app.say("could not read ${f.name}", failed = true)
                else { chunks += text; names += f.name }
            }
            if (chunks.isEmpty()) return@launch
            app = app.uploaded(names, chunks.joinToString("\n"))
        }
    }

    /**
     * Files for the New task page, read whole as base64. One too big
     * is handed on unread, so `NewTask.attach` refuses it by name.
     */
    private fun readTaskFiles(files: List<File>) {
        if (files.isEmpty()) return
        scope.launch {
            val read = mutableListOf<TaskFile>()
            for (f in files) {
                val bytes = (f.size as Number).toLong()
                val data = if (bytes > NewTask.MAX_BYTES) "" else readBase64(f)
                if (data == null) {
                    app = app.say("could not read ${f.name}", failed = true)
                    continue
                }
                read += TaskFile(f.name, f.type.ifBlank { "application/octet-stream" }, bytes, data)
            }
            app = app.copy(newTask = app.newTask.attach(read))
        }
    }

    private suspend fun readBase64(file: File): String? = suspendCancellableCoroutine { cont ->
        val reader = FileReader()
        reader.onload = { cont.resume((reader.result as? String)?.substringAfter("base64,", "")) }
        reader.onerror = { cont.resume(null) }
        reader.readAsDataURL(file)
    }

    /**
     * Cancel a task: its row says cancelled, and the laptop kills its
     * agent off that within a minute. A refusal leaves it as it was and
     * says why. Sibling of Android's `cancelTask`.
     */
    private fun cancelTask(key: String) {
        val detail = app.taskDetail?.takeIf { it.key == key } ?: return
        app = app.copy(taskDetail = detail.confirmCancel())
        scope.launch {
            app = try {
                api.cancelTask(token(), key)
                app.taskCancelled(key).say(TaskDetail.CANCELLED)
            } catch (e: Exception) {
                val why = e.message ?: "that did not cancel"
                app.copy(taskDetail = app.taskDetail?.takeIf { it.key == key }?.cancelRefused()).say(why, failed = true)
            }
        }
    }

    /** Send it. A refusal stays on the page with everything typed. */
    private fun sendTask() {
        if (!app.newTask.canSend) return
        app = app.copy(newTask = app.newTask.sending())
        scope.launch {
            app = try {
                api.sendTask(token(), app.newTask)
                app.taskSent().also { loadFor(it) }
            } catch (e: Exception) {
                val why = e.message ?: "that did not send"
                app.copy(newTask = app.newTask.failed(why)).say(why, failed = true)
            }
        }
    }

    private suspend fun readText(file: File): String? = suspendCancellableCoroutine { cont ->
        val reader = FileReader()
        reader.onload = { cont.resume(reader.result as? String) }
        reader.onerror = { cont.resume(null) }
        reader.readAsText(file)
    }

    // ------------------------------------------------------------ decks

    private fun editDeck(key: String) {
        val deck = app.decks.decks.firstOrNull { it.key == key } ?: return
        app = app.copy(deckEdit = DeckEditState.of(deck, app.decks.cards)).opening(Overlay.DECK_EDIT)
    }

    // ------------------------------------------------ one card at a time

    /**
     * Maintenance on the deck's own page.
     *
     * There is no per-card endpoint and there does not need to be:
     * `/decks/list` takes the whole list and works out the
     * difference, so a swap goes through the same checking, the same
     * sourcing and the same record as a full rewrite.
     */
    private fun startTweak(card: DeckCard?, kind: Tweak?) {
        val deck = app.decks.open ?: return
        val commander = app.decks.cards.filter { it.role == "commander" }
            .joinToString(" // ") { it.name }
            .ifEmpty { deck.commanderName.orEmpty() }
        val tweak = if (card == null) {
            DeckTweak.add(deck, commander)
        } else {
            DeckTweak.on(deck, commander, card, kind)
        }
        app = app.copy(deckTweak = tweak).opening(Overlay.DECK_TWEAK)
    }

    /** Debounced, and the one in flight is abandoned when a newer starts. */
    private fun findForTweak(term: String) {
        tweakJob?.cancel()
        tweakJob = scope.launch {
            delay(Completion.DEBOUNCE_MS.toLong())
            try {
                val r = api.query(PaletteQueries.find(term))
                val owned = PaletteQueries.decode(r.cols, r.rows)
                app = app.copy(deckTweak = app.deckTweak?.searched(owned))
                // And anything else that is a real card. A deck can
                // want one nobody owns yet; the plan calls that "to
                // buy" and says so before it writes.
                val named = scryfall.complete(term)
                app = app.copy(deckTweak = app.deckTweak?.searched(owned, named))
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                // A finder that cannot reach the server is not an
                // error worth a dialog; the box still takes typing.
            }
        }
    }

    private suspend fun planTweak(s: AppState): AppState {
        val t = s.deckTweak ?: return app
        app = app.copy(deckTweak = t.working())
        return try {
            val plan = api.setDeckList(token(), t.key, t.commander, t.listAfter(s.decks.cards), dryRun = true)
            app.copy(deckTweak = app.deckTweak?.planned(plan))
        } catch (ex: ApiFailure) {
            app.copy(deckTweak = app.deckTweak?.failed(ex.message ?: "that did not work"))
        }
    }

    private suspend fun applyTweak(s: AppState): AppState {
        val t = s.deckTweak ?: return app
        app = app.copy(deckTweak = t.working())
        return try {
            val plan = api.setDeckList(token(), t.key, t.commander, t.listAfter(s.decks.cards), dryRun = false)
            // Reopen the deck so the list on screen is the list that
            // is now stored, rather than the one that was.
            openDeck(app.copy(deckTweak = app.deckTweak?.finished()), t.key)
                .closing(Overlay.DECK_TWEAK)
                .say(t.summary + if (plan.buying > 0) " — ${plan.buying} bought" else "")
        } catch (ex: ApiFailure) {
            app.copy(deckTweak = app.deckTweak?.failed(ex.message ?: "that did not work"))
        }
    }

    /**
     * Plus or minus under a card, straight to the server.
     *
     * No preview: one copy either way is the whole change, and the
     * number on screen is the confirmation. Then the thing on screen
     * is read again in place — the deck's rows, the Library's rows or
     * the card — rather than through `openDeck`, which navigates and
     * would shut the carousel under your thumb.
     */
    private fun count(write: CountWrite) {
        claim(!app.counting, { app.countingStarted() }) {
            try {
                when (write) {
                    is CountWrite.DeckList -> {
                        api.setDeckList(token(), write.deck, write.commander, write.list, dryRun = false)
                        val r = api.query(DeckQueries.cards(write.deck))
                        app = app.copy(decks = app.decks.opened(write.deck, DeckQueries.decodeCards(r.cols, r.rows)))
                    }
                    is CountWrite.Cards -> {
                        api.cards(token(), write.direction, write.collection, write.line, dryRun = false)
                        if (app.peek.open && app.peek.of == PeekOf.LIBRARY) app = search(app)
                        app.card?.takeIf { app.view == View.CARD }?.let { c -> app = loadCard(c.nameNorm, c.name) }
                    }
                }
                app.countingDone().say(write.summary)
            } catch (e: Exception) {
                app.countingDone().say(e.message ?: "that did not work", failed = true)
            }
        }
    }

    private suspend fun reviewDeck(s: AppState): AppState {
        val e = s.deckEdit ?: return app
        app = app.copy(deckEdit = e.working())
        return try {
            val plan = api.setDeckList(token(), e.key, e.commander, e.list, dryRun = true)
            app.copy(deckEdit = app.deckEdit?.planned(plan))
        } catch (ex: ApiFailure) {
            app.copy(deckEdit = app.deckEdit?.failed(ex.message ?: "that did not work"))
        }
    }

    private suspend fun saveDeck(s: AppState): AppState {
        val e = s.deckEdit ?: return app
        app = app.copy(deckEdit = e.working())
        return try {
            val plan = api.setDeckList(token(), e.key, e.commander, e.list, dryRun = false)
            openDeck(app.copy(deckEdit = app.deckEdit?.finished(plan)), e.key)
                .closing(Overlay.DECK_EDIT)
                .say("Saved — ${plan.cardCount} cards" + if (plan.buying > 0) ", ${plan.buying} bought" else "")
        } catch (ex: ApiFailure) {
            app.copy(deckEdit = app.deckEdit?.failed(ex.message ?: "that did not work"))
        }
    }

    private fun askRename(key: String) {
        val deck = app.decks.decks.firstOrNull { it.key == key } ?: return
        app = app.copy(rename = RenameState(key = deck.key, was = deck.name))
            .opening(Overlay.RENAME)
    }

    /**
     * Write the new name, then follow the deck to its new address.
     *
     * The slug moves with the name, so staying where we are would
     * leave the page pointing at a deck that is no longer there.
     */
    private suspend fun renameDeck(s: AppState): AppState {
        val r = s.rename ?: return app
        return try {
            val done = api.renameDeck(token(), r.key, r.name.trim())
            app = app.copy(rename = app.rename?.finished())
            loadDecks()
                .closing(Overlay.RENAME)
                .navigate(Route(View.DECKS, done.key))
                .say("Renamed to ${done.name}")
        } catch (ex: ApiFailure) {
            app.copy(rename = app.rename?.failed(ex.message ?: "that did not work"))
        }
    }

    private fun askDisassemble(key: String) {
        // The overlay covers the button it was pressed from, but not
        // until the next frame — two presses in one frame were two dry
        // runs against the same deck.
        if (app.disassemble?.busy == true) return
        val deck = app.decks.decks.firstOrNull { it.key == key } ?: return
        app = app.copy(
            disassemble = DisassembleState(key, deck.name, deck.ownerName.ifEmpty { deck.owner }).working(),
        ).opening(Overlay.DISASSEMBLE)
        work {
            val plan = api.disassemble(token(), key, dryRun = true)
            app.copy(disassemble = app.disassemble?.planned(plan))
        }
    }

    private suspend fun disassemble(s: AppState): AppState {
        val d = s.disassemble ?: return app
        app = app.copy(disassemble = d.working())
        return try {
            val r = api.disassemble(token(), d.key, dryRun = false)
            app = app.copy(disassemble = app.disassemble?.finished())
            loadDecks()
                .closing(Overlay.DISASSEMBLE)
                .navigate(View.DECKS)
                .say("Disassembled ${d.deckName} — ${r.freed} back in bulk")
        } catch (ex: ApiFailure) {
            app.copy(disassemble = app.disassemble?.failed(ex.message ?: "that did not work"))
        }
    }

    private suspend fun checkNames(s: AppState): AppState {
        val n = s.newDeck
        app = app.copy(newDeck = n.working("Checking every name…"))
        return try {
            val v = api.validateRaw(n.commander + "\n" + n.list)
            app.copy(newDeck = app.newDeck.validated(v))
        } catch (ex: ApiFailure) {
            app.copy(newDeck = app.newDeck.failed(ex.message ?: "that did not work"))
        }
    }

    private suspend fun createDeck(s: AppState): AppState {
        val n = s.newDeck
        app = app.copy(newDeck = n.working("Creating…"))
        return try {
            val made = api.createDeck(
                token = token(),
                name = n.name,
                format = n.format!!.slug,
                collection = app.viewing,
                commander = n.commander.ifBlank { null },
                list = n.list,
                dryRun = false,
            )
            // Out of the wizard and onto the deck it made.
            //
            // The wizard's history entry is given up rather than
            // popped, the way `openFromCarousel` does it: a pop is
            // asynchronous, lands after the deck's address is pushed,
            // and takes it straight back off to the entry wizard.
            OverlayHistory.forget(app.historyDepth)
            app = loadDecks().deckCreated(made.key.orEmpty(), n.name)
            openCreated(made.key.orEmpty())
        } catch (ex: ApiFailure) {
            app.copy(newDeck = app.newDeck.failed(ex.message ?: "that did not work"))
        }
    }

    /**
     * The deck just made, read in. `openDeck` navigates, which takes
     * the toast with it, so "Created" is said again after. A read that
     * fails says so on the deck page, the same as any visit to one.
     */
    private suspend fun openCreated(key: String): AppState {
        val said = app.toast
        app = app.fetching(View.DECKS)
        return try {
            openDeck(app, key).say(said)
        } catch (ex: ApiFailure) {
            app.fetchFailed(ex.message ?: "that did not work", View.DECKS).say(said)
        }
    }

    // ----------------------------------------------------------- odds

    private fun routeFromHash() = Route.parse(window.location.hash)

    private fun now(): String = js("new Date().toISOString()") as String

    private fun today(): String = now().substringBefore('T')
}

/**
 * `localStorage`, behind the core's own interface.
 *
 * Wrapped in a try because a private window with site data blocked
 * throws on the accessor itself, and the history panel not working is
 * not a reason for the app not to start.
 */
private class BrowserStore : Store {
    override fun get(key: String): String? = try {
        window.localStorage.getItem(key)
    } catch (e: Throwable) {
        null
    }

    override fun put(key: String, value: String) {
        try {
            window.localStorage.setItem(key, value)
        } catch (e: Throwable) {
            // Full, or blocked. Nothing here is worth failing over.
        }
    }

    override fun remove(key: String) {
        try {
            window.localStorage.removeItem(key)
        } catch (e: Throwable) {
        }
    }
}

/**
 * Keeping the history stack the same depth as the overlay stack.
 *
 * An overlay that opens pushes an entry, so back pops it and closes the
 * overlay rather than leaving the route. An overlay closed by its own X
 * takes the entry back off, so the history never fills with dead steps
 * — and the pop that causes must not then close a second overlay,
 * which is what the counter is for.
 */
private object OverlayHistory {
    private var depth = 0
    private var pending = 0

    /**
     * Give up an entry without popping it.
     *
     * For an overlay whose entry is about to be superseded by a real
     * navigation — see `openFromCarousel`. Popping it would undo the
     * navigation that replaced it.
     */
    fun forget(n: Int) {
        depth = (depth - n).coerceAtLeast(0)
    }

    fun sync(want: Int) {
        while (depth < want) {
            window.history.pushState(null, "")
            depth++
        }
        while (depth > want) {
            pending++
            depth--
            window.history.back()
        }
    }

    /** True when this pop was one we asked for. */
    fun expected(): Boolean {
        if (pending == 0) {
            if (depth > 0) depth--
            return false
        }
        pending--
        return true
    }
}

fun main() {
    window.asDynamic().mtgApp = MtgApp
    // Kept for the page that mounts only the wizard.
    window.asDynamic().mtgEntry = MtgApp
}
