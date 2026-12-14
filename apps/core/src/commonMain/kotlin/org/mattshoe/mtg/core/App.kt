package org.mattshoe.mtg.core

import kotlinx.serialization.json.JsonArray

/**
 * The whole app's state, and the one object that knows how to fill it.
 *
 * Every screen's state hangs off this, and `load` is the only thing that
 * talks to the API on their behalf. Both platforms drive the same
 * object, so "what does the Decks tab do when you open it" has one
 * answer rather than two that drift.
 */
data class AppState(
    val route: Route = Route(View.DEFAULT),
    val admin: Admin = Admin(),
    val library: Library = Library(),
    val decks: DecksState = DecksState(),
    val stats: StatsState = StatsState(),
    /** A deck list, where each of its cards is filed, and the lists kept. See `FetchList.kt`. */
    val fetch: FetchListState = FetchListState(),
    val console: ConsoleState = ConsoleState(),
    val logs: LogsState = LogsState(),
    val entry: MassEntry = MassEntry(),
    val newDeck: NewDeck = NewDeck(),
    val history: EntryHistory = EntryHistory(),
    val complete: Completion = Completion(),
    val facets: Facets = Facets(),
    val palette: PaletteState = PaletteState(),
    val card: CardDetail? = null,
    val deckEdit: DeckEditState? = null,
    /** One card being added, swapped, counted or taken out. */
    val deckTweak: DeckTweak? = null,
    val disassemble: DisassembleState? = null,
    val rename: RenameState? = null,
    /** A plus or a minus is on its way to the server. See `CountStep.kt`. */
    val counting: Boolean = false,
    /** Where the card carousel is over an open deck. See [peekAt]. */
    val peek: Peek = Peek(),
    /**
     * Whose collection is on screen, as the owner's public key, once
     * `GET /c/:key` has said that key belongs to somebody.
     *
     * `Route.collection` is what the address says; this is the same
     * key after the server confirmed it. Neither is permission: the
     * account behind it is an id the app never holds, and a write is
     * decided by the session alone.
     *
     * Empty means nobody named a collection — see [viewing].
     */
    val resolvedCollection: String = "",
    /** Who is there, for the Admin Settings screen. */
    val people: People = People(),
    /** Everybody's collections, for the Users tab. See `Users.kt`. */
    val users: UsersState = UsersState(),
    /** Every build that shipped, for the release notes on Admin Settings. */
    val releases: Releases = Releases(),
    /** The Guide's rules page: the Comprehensive Rules, once fetched, and what was searched. */
    val rules: Rules = Rules(),
    /** What is typed in the Guide's search bar. See `GuideSearch.kt`. */
    val guideSearch: String = "",
    /** What is typed in the Game Changers page's search bar. See `GameChangers.kt`. */
    val gameChangerSearch: String = "",
    /** What is typed in the banned cards page's search bar. See `Banned.kt`. */
    val bannedSearch: String = "",
    /** Intake requests and where each one is, for Admin Settings. */
    val tasks: Tasks = Tasks(),
    /** The task being written on Admin Settings' New task page. */
    val newTask: NewTask = NewTask(),
    /** One task's own page, while it is open. */
    val taskDetail: TaskDetail? = null,
    /** What is on top, and therefore what back closes. */
    val overlays: Overlays = Overlays(),
    /** Set when a share arrived and has not been used yet. */
    val sharedList: String? = null,
    /**
     * The page a card was opened from, for the button that goes back
     * to it. Null when the card was opened from a link somebody sent,
     * which has nothing behind it.
     */
    val from: Route? = null,
    val toast: String? = null,
    /**
     * Whether `toast` is reporting a failure.
     *
     * Both platforms used to say a dropped request and a finished
     * save in the same voice — a toast is a toast. On the web that
     * meant `.toast.ok` and `.toast.bad` sat in the stylesheet unused,
     * because nothing ever told the DOM which one it was drawing.
     */
    val toastFailed: Boolean = false,
    /** The page a pull to refresh is waiting on. See [refreshed]. */
    val pulled: View? = null,
    /** Commanders' ranks among commanders, from EDHREC. See `CommanderRank.kt`. */
    val commanderRanks: CommanderRanks = CommanderRanks(),
) {
    val view: View get() = route.view

    /** Where a route actually lands, given the lock. */
    fun navigate(to: Route): AppState {
        val landed = admin.land(to)
        // A route change takes the overlays with it, and an overlay
        // that goes has to let go of what it was holding the same way
        // it would if its own X had been pressed. Clearing only the
        // stack left a half-typed new deck and a stale palette answer
        // sitting behind the nav bar, so the next `/` showed rows that
        // answered a search from two screens ago.
        val next = overlays.stack.fold(this) { s, o -> s.forget(o) }.copy(
            route = landed,
            toast = null,
            toastFailed = false,
            overlays = overlays.clear(),
            card = null,
            // A route that does not name a deck has no deck open.
            // The open deck lives in `decks`, not in the route, so
            // going back from a deck to the list left the detail on
            // screen over an address that said list.
            // A card is opened from a deck as often as from the
            // library, and closing the deck here would throw its
            // cards away and re-read them on the way back.
            decks = if (landed.namesADeck || landed.view == View.CARD) decks else decks.close(),
            // Landing where it already is is not a new visit to the
            // task list; anywhere else is. See `Tasks.fresh`.
            tasks = if (landed == route) tasks else tasks.stale(),
            // The suggestion list is drawn under the Library's name box
            // and nowhere else. Left open on the way out, it went on
            // answering `back()` from screens that cannot show it, and
            // the first press anywhere after was spent closing it.
            complete = if (landed == route) complete else complete.closed(),
        )
        // The Library's rows answer a collection as well as its
        // filters. Going from your cards to somebody's on the Users
        // tab changes only the first, so without this the rows on
        // screen would be "fresh" and the wrong person's.
        // A card is not a collection; coming back from one keeps them.
        // A filter on one named deck goes too: it is somebody's deck,
        // and the panel over the next collection does not list it, so
        // it would narrow the rows with nothing on screen saying so.
        if (landed.view == View.CARD || route.view == View.CARD || next.viewing == viewing) return next
        val filters = next.library.filters
        val namesADeck = filters.deck.isNotBlank() && !filters.deck.startsWith("_")
        return next.copy(
            library = next.library.copy(
                loadedFor = null,
                filters = if (namesADeck) filters.copy(deck = "") else filters,
            ),
        )
    }

    fun navigate(view: View, rest: String = "") = navigate(Route(view, rest))

    /**
     * Where the address bar should point right now.
     *
     * The Library's filters live in the query string, so a plain
     * `Route.toHash()` for that view drops them — leave the tab and
     * come back and the URL no longer describes what is on screen.
     */
    fun hash(): String =
        if (view == View.LIBRARY) FilterUrl.toHash(library.filters) else route.toHash()

    /**
     * Is this somewhere new, rather than the same place rewritten?
     *
     * The address bar gains an entry for a step and rewrites one for
     * everything else. A different screen is a step, and so is a
     * different deck or a different card, because each is its own
     * route. A filter changing on every keystroke is not.
     */
    fun isAStepFrom(was: AppState): Boolean =
        route.view != was.route.view || route.rest != was.route.rest

    /** Which card the address names, if it names one. */
    val cardRef: CardRef? get() = if (view == View.CARD) CardRef.parse(route.rest) else null

    /**
     * Open a card, remembering the page it was opened from.
     *
     * The card is its own destination, so this is an ordinary
     * navigation: the address says the card and nothing else, back
     * leaves the way it came, and the link is the card alone rather
     * than the card plus whatever deck happened to be underneath.
     */
    fun openCard(ref: CardRef, name: String = ref.nameNorm): AppState =
        navigate(Route(View.CARD, ref.encoded())).copy(
            card = CardDetail(name = name, nameNorm = ref.nameNorm).loading(),
            // Where the *run* of cards started, not the last card.
            // Going card to card kept overwriting this with nothing,
            // so one step along a deck left back with nowhere to go.
            from = if (route.view == View.CARD) from else route,
        )

    /**
     * The deck this card is being read as part of, in page order.
     *
     * Empty unless the card was opened from the deck that is still
     * loaded — a card reached from the Library or a link belongs to
     * no run and gets no next and no previous.
     */
    val deckRun: List<DeckCard>
        get() {
            val key = from?.takeIf { it.view == View.DECKS }?.rest ?: return emptyList()
            if (key.isEmpty() || key != decks.openKey) return emptyList()
            return decks.pageOrder
        }

    /** Where this card sits in that run, or -1 if it is not in one. */
    val cardAt: Int
        get() = cardRef?.nameNorm?.let { norm -> deckRun.indexOfFirst { it.nameNorm == norm } } ?: -1

    val previousCard: DeckCard? get() = cardAt.takeIf { it > 0 }?.let { deckRun[it - 1] }
    val nextCard: DeckCard? get() = cardAt.takeIf { it in 0 until deckRun.size - 1 }?.let { deckRun[it + 1] }

    // ------------------------------------------------ whose collection

    /**
     * The collection on screen.
     *
     * The address wins, because a public collection having an address
     * is the whole point of it. Otherwise it is your own — which is
     * the bit that was missing, and why somebody signed in was being
     * shown everybody's decks at once.
     *
     * Empty for a visitor who has named nobody: every collection, the
     * way it has always been for somebody who has not said who they
     * are.
     */
    val viewing: String
        get() = browsing ?: resolvedCollection.ifEmpty { admin.account?.key.orEmpty() }

    /**
     * Whose decks the card page's "In decks" lists, for `Load.card`.
     *
     * The collection on screen. Every collection only for a reader the
     * server has said is nobody, as on the Decks page; and `""`, which
     * lists nothing, while it has not said yet. The card page is not a
     * collection view, so it loads before `/auth/me` answers, and both
     * shells load it again when it does.
     */
    val cardScope: String
        get() = if (!collectionKnown) "" else viewing.ifEmpty { DeckQueries.EVERY }

    /**
     * Whose Library the Users tab has open, `#/users/<key>`, or null.
     *
     * Only while you are on it. Your own Library tab stays yours,
     * which is the difference between this and following a shared
     * link: that names the collection the whole app is about.
     */
    private val browsing: String?
        get() = route.rest.takeIf { view == View.USERS && it.isNotBlank() }

    /** The person whose Library is open on the Users tab, once the list has them. */
    val browsed: Collector? get() = browsing?.let { users.find(it) }

    /**
     * The tiles the Users tab draws: everybody but you.
     *
     * Matt: "when browsing users in the Users tab, you should not see
     * your own account". Your own cards are the Library tab.
     */
    val others: UsersState get() = users.without(admin.account?.key)

    /** A tile tapped: their Library, under the Users tab. */
    fun browseUser(key: String): AppState = navigate(Route(View.USERS, key))

    /**
     * Where to send somebody who arrived without naming a collection.
     *
     * Their own, with its key in the address, so the link in the bar
     * is one they can copy and hand to somebody else. Null when there
     * is nothing to do: nobody signed in, or an address that already
     * names a collection — being bounced off a shared link onto your
     * own is exactly what makes a shared link worthless.
     */
    fun homeRoute(): Route? {
        if (route.collection.isNotEmpty()) return null
        val key = admin.account?.key?.takeIf { it.isNotEmpty() } ?: return null
        return route.copy(collection = key)
    }

    /**
     * The person whose page is open, when the address names one.
     *
     * `#/admin` is the list and `#/admin/<key>` is one account, the
     * same shape the decks page has. Matt: "tapping one needs to open
     * a user details page where i can assign roles".
     */
    val person: Person?
        get() = if (view != View.ADMIN || route.rest.isBlank()) null
        else people.rows.firstOrNull { it.key == route.rest }

    /**
     * The Worker deleted that account.
     *
     * It leaves Admin Settings' list and the Users tab, and nobody else
     * moves. Their page, if it is the one open, goes back to the list:
     * it is a page about somebody who is not there any more.
     */
    fun accountDeleted(key: String): AppState {
        val name = people.rows.firstOrNull { it.key == key }?.shownName ?: return copy(people = people.deleted(key))
        val onTheirPage = view == View.ADMIN && route.rest == key
        val next = copy(people = people.deleted(key), users = users.without(key))
        return (if (onTheirPage) next.navigate(Route(View.ADMIN)) else next).say("Deleted $name's account")
    }

    /** The delete was refused or never arrived: the spinner stops and the page says why. */
    fun deleteFailed(message: String): AppState =
        copy(people = people.deleteRefused(message)).say(message, failed = true)

    /** On Admin Settings' New task page, `#/admin/new-task`. */
    val writingTask: Boolean get() = view == View.ADMIN && route.rest == NewTask.ROUTE

    /** The New task button. Landing still checks the role. */
    fun startingATask(): AppState = navigate(Route(View.ADMIN, NewTask.ROUTE))

    /** Sent: back to Admin Settings with an empty form, saying where it went. */
    fun taskSent(): AppState = copy(newTask = NewTask()).navigate(Route(View.ADMIN))
        .say("Task sent. It is a request within five minutes.")

    /** Look at somebody's collection. Theirs or anybody's. */
    fun browsing(key: String): AppState = copy(resolvedCollection = key)

    /**
     * Whether it is yet known whose collection this is.
     *
     * False for the moment between the page opening and the server
     * answering who this session is. Nothing collection-scoped is
     * fetched while it is false, and that is the fix for Matt: "why
     * are kaylas decks showing for me in the web app?!?!?!"
     *
     * The answer was not that the app asked the wrong question, it is
     * that it asked before there was an answer. An unanswered
     * `/auth/me` and "nobody is signed in" are the same empty owner,
     * every scoped query read an empty owner as "no WHERE clause",
     * and so the first load of the decks page was every deck in the
     * database — Kayla's included. On a slow answer that unscoped
     * result is the one that lands last and stays.
     *
     * A key in the address settles it without an account, because
     * that key names a collection outright: a link somebody sent
     * works for a stranger, which is the whole point of having one.
     */
    val collectionKnown: Boolean get() = admin.settled || resolvedCollection.isNotEmpty() || browsing != null

    /**
     * Which collection the stats are about: the one on screen.
     *
     * Not a choice. The page used to carry a Both / Matt / Kayla
     * switch, which was a list of the only two people there would
     * ever be and a third option nobody owns.
     *
     * A rest on a stats route still wins, because that is how the
     * switch used to spell itself into the address and somebody's
     * bookmark still says `#/stats/kayla`.
     */
    fun statsScope(): StatsScope =
        if (view == View.STATS && route.rest.isNotBlank()) Load.scopeFrom(route.rest)
        else StatsScope(viewing.takeIf { it.isNotEmpty() })

    /**
     * May you change what is on screen?
     *
     * About *this* collection and no other. It used to ask
     * `admin.unlocked` — "are you unlocked" — which a stored password
     * answered yes for everybody's cards, so the edit buttons were on
     * Kayla's decks too. The server never allowed the write; the app
     * was offering it.
     */
    val canEdit: Boolean get() = admin.account?.owns(viewing) == true

    /**
     * Whether the decks page offers its edits: the open deck's owner
     * decides, not the collection in view. A deck somebody shared is
     * theirs on your screen — Matt's Liliana deck opened on Kayla's
     * phone offered her Edit list, Rename and Disassemble, which the
     * server refuses. With no deck open it is the shelf, and [canEdit].
     */
    val canEditDeck: Boolean
        get() = decks.open?.takeIf { route.rest.isNotEmpty() }
            ?.let { admin.account?.owns(it.owner) == true }
            ?: canEdit

    /**
     * What the Library's filter panel offers.
     *
     * The decks of the collection on screen. Matt: "the collection
     * filter shows ALL decks and NOT the deck the user owns". No decks
     * at all until it is known whose collection this is, because an
     * unanswered question read as nobody is every deck in the database.
     */
    val panelFacets: Facets
        get() = if (collectionKnown) facets.forCollection(viewing) else facets.copy(decks = emptyList())

    /**
     * The Library, scoped to the collection being looked at.
     *
     * With no collection it keeps `both`, which is the deliberate
     * pooled read — the word, not an empty string. An empty owner is
     * "nobody said", and `conditions` refuses it rather than
     * quietly dropping the clause.
     */
    fun scopedLibrary(): Library =
        viewing.takeIf { it.isNotEmpty() }
            ?.let { library.copy(filters = library.filters.copy(owner = it)) }
            ?: library

    // --------------------------------------------------- the carousel

    /**
     * Where the carousel is, as a position in whichever run it is
     * over.
     *
     * A number and not the card itself. The sheet under the carousel
     * sets counts, swaps cards and removes them, so a held copy
     * would be stale the moment it was used and the carousel would
     * be showing a card the deck no longer has.
     */
    fun peekAt(index: Int, of: PeekOf = PeekOf.DECK): AppState {
        if (index !in runFor(of).indices) return this
        return opening(Overlay.CARD_PEEK).copy(peek = Peek(index, of))
    }

    /** The deck row that was tapped, by the card on it. */
    fun peekCard(card: DeckCard): AppState =
        peekAt(decks.pageOrder.indexOfFirst { it.nameNorm == card.nameNorm }, PeekOf.DECK)

    /**
     * A bar in the deck's Creature types chart: the carousel over that
     * type alone, in page order, from the first.
     *
     * Matt: "tapping a 'human' bar would bring up a carousel with all
     * human creatures".
     */
    fun peekTribe(type: String): AppState {
        if (runFor(PeekOf.DECK, type).isEmpty()) return this
        return opening(Overlay.CARD_PEEK).copy(peek = Peek(0, PeekOf.DECK, tribe = type))
    }

    /** The Library tile that was tapped, by the row behind it. */
    fun peekRow(row: CardRow): AppState =
        peekAt(
            library.rows.indexOfFirst { it.owner == row.owner && it.nameNorm == row.nameNorm },
            PeekOf.LIBRARY,
        )

    /**
     * A swipe. Clamped, because a carousel has two ends, and refused
     * while the card is zoomed: Matt, "swiping to the next card should
     * only work while fully zoomed out".
     */
    fun peekTo(index: Int): AppState {
        val run = runFor(peek.of, peek.tribe)
        if (run.isEmpty() || !peek.open || peek.zoom.zoomed) return this
        val to = index.coerceIn(0, run.lastIndex)
        // The next card opens face up: its back is not what you
        // swiped to see.
        return copy(peek = peek.copy(at = to, flipped = peek.flipped && to == peek.at))
    }

    /**
     * Turns the card on show over, and back again. Matt: "an icon
     * overlaid on double sided cards that allows you to flip the card
     * so you can see the opposite side back and forth". A card with
     * one printed side has nothing to turn over to.
     */
    fun peekFlip(): AppState =
        if (peeked?.twoSided != true) this else copy(peek = peek.copy(flipped = !peek.flipped))

    /** The card on show is showing its back. */
    val peekFlipped: Boolean get() = peek.flipped && peeked?.twoSided == true

    /** The picture of the card on show, whichever side is up. */
    val peekArt: String? get() = peeked?.picture(back = peekFlipped)

    /** Fingers on the card on show. See [CardZoom]. */
    fun peekZoom(zoom: CardZoom): AppState =
        if (!peek.open) this else copy(peek = peek.copy(zoom = zoom))

    /**
     * How many history entries the website should be holding: one per
     * overlay, and one more for a zoomed carousel card, so the
     * browser's back zooms out before it closes anything.
     */
    val historyDepth: Int get() = overlays.historyDepth + if (peek.zoom.zoomed) 1 else 0

    private fun runFor(of: PeekOf, tribe: String? = null): List<DeckCard> = when (of) {
        PeekOf.DECK -> tribe?.let { t -> decks.pageOrder.filter { t in DeckAnalysis.creatureTypesOf(it) } }
            ?: decks.pageOrder
        // Sized only; the Library's own rows are mapped in `peekRun`.
        PeekOf.LIBRARY -> library.rows.map { DeckCard(it.name, 0, null, 0, it.nameNorm) }
        PeekOf.GAME_CHANGERS -> gameChangerOrder
        PeekOf.BANNED -> banned.flatMap { it.cards }
        PeekOf.FETCH -> fetch.pageOrder.map { DeckCard(it.name, it.want, null, it.have, it.nameNorm) }
        PeekOf.FETCH_MISSING -> fetch.result?.missing.orEmpty().map { DeckCard(it.name, it.short, null, it.have, it.key) }
    }

    /** Every card the carousel can reach from here, in the order it draws them. */
    val peekRun: List<PeekCard>
        get() = when (peek.of) {
            PeekOf.DECK -> runFor(PeekOf.DECK, peek.tribe).map { card ->
                // Where the stepper says how many, a tag saying it
                // again is the "1x in deck" Matt called redundant.
                val stepped = stepsDeckRow(card)
                PeekCard(
                    title = card.shown,
                    nameNorm = card.nameNorm,
                    scryfallId = card.scryfallId,
                    typeLine = card.knownTypeLine,
                    printing = card.printing,
                    price = card.price,
                    tags = listOfNotNull(
                        PeekTag("${card.qty}× in deck").takeUnless { stepped },
                        // The one bad fact a deck row can state: the
                        // deck wants more than the collection holds.
                        PeekTag("${card.owned} owned", bad = card.short > 0),
                        commanderRanks[card.shown]?.rank?.let { PeekTag.commander(it) },
                        PeekTag.edhrec(card.edhrecRank),
                        GameChangers.tag(card.name),
                        Banned.tag(card.name),
                    ),
                    inDeck = card,
                    stepped = stepped,
                    facts = PeekFact.line(card.knownTypeLine, card.knownColorIdentity, card.rarity),
                    twoSided = CardQueries.twoSided(card.layout),
                )
            }

            PeekOf.LIBRARY -> library.rows.map { row ->
                val stepped = stepsLibraryRow(row)
                PeekCard(
                    title = row.fullName,
                    nameNorm = row.nameNorm,
                    scryfallId = row.scryfallId,
                    typeLine = row.typeLine,
                    printing = row.printing,
                    price = row.price,
                    tags = listOfNotNull(
                        PeekTag("${row.qty} owned").takeUnless { stepped },
                        row.free?.let { PeekTag("$it free") },
                        commanderRanks[row.fullName]?.rank?.let { PeekTag.commander(it) },
                        PeekTag.edhrec(row.edhrecRank),
                        GameChangers.tag(row.name),
                        Banned.tag(row.name),
                    ),
                    stepped = stepped,
                    facts = PeekFact.line(row.typeLine, row.colorIdentity, row.rarity),
                    twoSided = CardQueries.twoSided(row.layout),
                )
            }

            // A reference, not a holding: nothing to count and nothing
            // to swap, so only how much it is played.
            PeekOf.GAME_CHANGERS, PeekOf.BANNED -> runFor(peek.of).map { card ->
                PeekCard(
                    title = card.shown,
                    nameNorm = card.nameNorm,
                    scryfallId = card.scryfallId,
                    typeLine = card.typeLine,
                    printing = card.printing,
                    price = null,
                    tags = listOfNotNull(PeekTag.edhrec(card.edhrecRank), GameChangers.tag(card.name), Banned.tag(card.name)),
                    facts = PeekFact.line(card.typeLine, card.colorIdentity, card.rarity),
                    twoSided = CardQueries.twoSided(card.layout),
                )
            }

            // Not in the collection, so no printing to draw from: the
            // picture is asked for by name, and the box checks it off.
            PeekOf.FETCH_MISSING -> fetch.result?.missing.orEmpty().map { card ->
                PeekCard(
                    title = card.name,
                    nameNorm = card.key.ifEmpty { card.name.lowercase() },
                    scryfallId = null,
                    typeLine = null,
                    printing = null,
                    price = null,
                    tags = listOfNotNull(
                        PeekTag("${card.short}× missing", bad = true),
                        PeekTag("you have ${card.have}").takeIf { card.have > 0 },
                        GameChangers.tag(card.name),
                        Banned.tag(card.name),
                    ),
                    tick = PeekTick(fetch.isMissingTicked(card.name), fetch.missingProgress),
                    byName = card.name,
                )
            }

            // The list's own facts, and the box that ticks it found.
            PeekOf.FETCH -> fetch.result?.sections.orEmpty().flatMap { section ->
                section.cards.map { card ->
                    PeekCard(
                        title = card.name,
                        nameNorm = card.nameNorm.ifEmpty { card.name.lowercase() },
                        scryfallId = card.scryfallId,
                        typeLine = card.types,
                        printing = null,
                        price = null,
                        tags = listOfNotNull(
                            PeekTag("${card.want}× on the list"),
                            PeekTag("have ${card.have}", bad = true).takeIf { card.have < card.want },
                            card.alsoCheck.takeIf { it.isNotEmpty() }?.let { PeekTag(card.alsoCheckLine) },
                            card.decksLine?.let { PeekTag(it) },
                            GameChangers.tag(card.name),
                            Banned.tag(card.name),
                        ),
                        facts = PeekFact.line(card.types ?: section.type.label, section.colors, section.rarity.slug),
                        tick = PeekTick(fetch.isTicked(card.name), fetch.progress),
                        twoSided = CardQueries.twoSided(card.layout),
                    )
                }
            }
        }

    /**
     * The card under the carousel.
     *
     * Clamped rather than nulled when the run gets shorter: removing
     * the card you are looking at, or searching again under an open
     * carousel, should show whatever took its place. The only
     * alternative is a blank screen at the exact moment you pressed
     * something.
     */
    val peeked: PeekCard?
        get() {
            if (!peek.open) return null
            val run = peekRun
            return run.getOrNull(peek.at.coerceAtMost(run.lastIndex))
        }

    /** "7 of 99", under the carousel. */
    val peekPlace: String?
        get() = peeked?.let {
            val run = peekRun
            "${peek.at.coerceAtMost(run.lastIndex) + 1} of ${run.size}"
        }

    /** "7 of 99", for somebody halfway down a deck. */
    val cardPlace: String? get() = cardAt.takeIf { it >= 0 }?.let { "${it + 1} of ${deckRun.size}" }

    /** Where the card's back button goes. The library, for a link with nothing behind it. */
    fun leaveCard(): AppState = navigate(from ?: Route(View.DEFAULT))

    /**
     * What the header says you are looking at.
     *
     * In the bar rather than repeated as a heading at the top of
     * every page — a label floating over the content was saying the
     * same thing the address bar already said, twice.
     */
    val title: String
        get() = when {
            view == View.DECKS && decks.open != null -> decks.open!!.title
            view == View.CARD -> card?.name.orEmpty().ifBlank { View.CARD.label }
            guideTile != null -> guideTile!!.title
            else -> view.label
        }

    /**
     * The title, for a chrome that already names where you are.
     *
     * Android has a bottom bar now, and the bar prints the current
     * view's label four inches below the header — so every page read
     * its own name twice, "Library / Library". Matt: "Why THE FUCK
     * does it say library twice?!?!"
     *
     * A title that only repeats a tab gives way to the app's name. A
     * title the bar cannot say — which deck, which card, a screen
     * that is not in the bar at all — is still worth printing, and
     * still printed. Pass an empty bar and nothing changes, which is
     * the web: it shows no list of places, so it has nothing to
     * duplicate.
     */
    fun titleBeside(bar: List<View>): String =
        if (view in bar && title == view.label) Brand.NAME else title

    fun say(message: String?, failed: Boolean = false) =
        copy(toast = message, toastFailed = failed && message != null)

    /**
     * The screen a route lands on, marked as fetching.
     *
     * Both platforms went straight to their `work` helper, which
     * leaves `busy` false — so Decks rendered "No decks yet" over a
     * load that was still in flight, and kept rendering it if the load
     * failed, because the failure went to a toast. It read as the
     * decks having vanished, on and off, depending on how fast the
     * database answered.
     */
    fun fetching(view: View = this.view): AppState = when (view) {
        View.LIBRARY -> copy(library = library.loading())
        View.USERS -> if (browsing != null) copy(library = library.loading()) else copy(users = users.loading())
        View.DECKS -> copy(decks = decks.loading())
        View.STATS -> copy(stats = stats.loading())
        View.LOGS -> copy(logs = logs.loading())
        View.ADMIN -> copy(people = people.loading())
        View.CARD -> copy(card = card?.loading())
        View.ENTRY -> this
        View.FETCH -> copy(fetch = fetch.loading())
        View.GUIDE, View.TOOLS -> this
    }

    /**
     * A call failed, so nothing is in flight any more.
     *
     * Both shells' `work` helper caught the failure, raised a toast and
     * stopped — and a toast does not clear a spinner. The share-to-collection
     * flow sat on "Working / Checking…" forever after a dropped connection,
     * which is the most used feature on the phone and the third time it has
     * broken. `MassEntry.failed` and `NewDeck.failed` both exist and both
     * clear `busy`; nothing called either of them.
     *
     * Only a form that is actually waiting is touched, so a failure
     * somewhere else does not stamp an error on a wizard nobody opened.
     */
    fun broke(message: String): AppState {
        var s = say(message, failed = true)
        if (s.entry.busy != null) s = s.copy(entry = s.entry.failed(message))
        if (s.newDeck.busy != null) s = s.copy(newDeck = s.newDeck.failed(message))
        return s
    }

    /** And the same screen, told why it has nothing to show. */
    fun fetchFailed(message: String, view: View = this.view): AppState = when (view) {
        View.LIBRARY -> copy(library = library.failed(message))
        View.USERS -> if (browsing != null) copy(library = library.failed(message)) else copy(users = users.failed(message))
        View.DECKS -> copy(decks = decks.failed(message))
        View.STATS -> copy(stats = stats.failed(message))
        View.LOGS -> copy(logs = logs.failed(message))
        View.ADMIN -> copy(people = people.failed(message))
        View.CARD -> copy(card = card?.failed(message))
        View.ENTRY -> broke(message)
        View.FETCH -> copy(fetch = fetch.failed(message))
        View.GUIDE, View.TOOLS -> this
    }

    /**
     * The page on screen, pulled down to refresh.
     *
     * Matt: "Every page should be able to pull to refresh". Marked as
     * fetching here rather than by the shell, so the pull and the
     * fetch it waits on are one write — `settled` runs on every write
     * and would otherwise drop the pull before the fetch had started.
     *
     * The Library also forgets that its rows are current. The web's
     * `loadFor` skips a search whose rows already answer the filters,
     * which is right on the way back from a card and wrong here.
     *
     * Entry is a form, so a pull there has nothing to wait for and
     * ends at once.
     */
    fun refreshed(): AppState = when (view) {
        View.ENTRY, View.FETCH, View.GUIDE, View.TOOLS -> this
        View.CARD -> if (card == null) this else fetching().copy(pulled = view)
        View.LIBRARY -> copy(library = library.copy(loadedFor = null)).fetching().copy(pulled = view)
        View.USERS -> copy(library = library.copy(loadedFor = null)).fetching().copy(pulled = view)
        else -> fetching().copy(pulled = view, tasks = tasks.stale())
    }

    /**
     * Whether a pull on this page has a fetch to wait for.
     *
     * The phone's `PullToRefreshBox` only puts its circle away when
     * [refreshing] goes from true to false. On the Guide, Entry, the
     * server log and Fetch it never goes true, so the shell lets go
     * itself when this says so.
     */
    val pullWaits: Boolean get() = refreshed().refreshing

    /** Whether a pull on this page is still waiting. The spinner reads this. */
    val refreshing: Boolean get() = pulled == view && pageBusy

    /** Whether the page on screen has a fetch in flight, whoever asked for it. */
    private val pageBusy: Boolean
        get() = when (view) {
            View.LIBRARY -> library.busy
            View.USERS -> if (browsing != null) library.busy else users.busy
            View.DECKS -> decks.busy
            View.STATS -> stats.busy
            View.LOGS -> logs.busy
            View.ADMIN -> people.busy
            View.CARD -> card?.busy == true
            View.ENTRY -> false
            View.FETCH -> fetch.busy
            View.GUIDE, View.TOOLS -> false
        }

    /**
     * Let go of a pull once its fetch has landed, failed, or been left.
     *
     * Both shells run every write through this. Without it the pull
     * outlives its answer, and the next search on the same page —
     * a filter changed an hour later — spins as if it had been pulled.
     */
    fun settled(): AppState = if (pulled != null && !refreshing) copy(pulled = null) else this

    /**
     * A shared list opens the wizard with the list already in the box.
     * The direction and the owner are still unanswered, the same as
     * anything typed.
     */
    fun withShare(list: String) = copy(
        sharedList = list,
        entry = MassEntry.fromShare(list),
        route = admin.land(Route(View.ENTRY)),
    )

    fun shareUsed() = copy(sharedList = null)

    /**
     * The entry wizard's "New deck", taking whatever is in the box
     * with it.
     *
     * Matt shared a list out of ManaBox to start a deck, picked "New
     * deck", and the wizard opened on an empty card list.
     */
    fun startingADeck(): AppState {
        val opened = opening(Overlay.NEW_DECK)
        return if (entry.list.isBlank() || opened.newDeck.list.isNotBlank()) opened
        else opened.copy(newDeck = opened.newDeck.type(entry.list))
    }

    /**
     * A file read off disk, into whichever box is on screen.
     *
     * Android had one picker for both and always answered into the
     * entry box, so a file picked on the deck wizard went behind it.
     */
    fun uploaded(names: List<String>, text: String): AppState {
        val landed = if (Overlay.NEW_DECK in overlays) {
            copy(newDeck = newDeck.type(Upload.merge(newDeck.list, text)))
        } else {
            copy(entry = entry.type(Upload.merge(entry.list, text)))
        }
        return landed.say(Upload.describe(names, text)).shareUsed()
    }

    // --------------------------------------------------------- overlays

    /**
     * The name box's suggestions go away under anything that opens
     * over them. Left up, they were what the next back closed — Matt,
     * "i always have to hit back twice to get out of the carousel".
     * `closed()`, so what was typed stays in the box.
     */
    fun opening(o: Overlay) =
        copy(overlays = overlays.open(o), toast = null, toastFailed = false, complete = complete.closed())

    fun closing(o: Overlay) = copy(overlays = overlays.close(o)).forget(o)

    /**
     * Back, or escape.
     *
     * Returns null when there was nothing to dismiss, which is how a
     * platform knows to let the gesture through to its own navigation
     * rather than swallowing it.
     */
    fun dismissTop(): AppState? {
        val top = overlays.top ?: return null
        // Matt: "tapping back should fully zoom out". A zoomed card
        // comes back to the whole card first, and the next press
        // closes the carousel.
        if (top == Overlay.CARD_PEEK && peek.zoom.zoomed) return copy(peek = peek.copy(zoom = CardZoom()))
        return copy(overlays = overlays.pop()).forget(top)
    }

    /**
     * One press of back, wherever you are.
     *
     * Returns null when there is nothing left to go back to and the
     * app should close.
     *
     * The order is the one a browser's history produces, which is
     * what the website gets for free and the phone has to be told:
     * put the suggestion list away, then take off whatever is on top,
     * then leave a card the way its own Close does, then come out of
     * an open deck, then back to the default view, then out.
     *
     * The suggestion list goes first, and it goes first for the same
     * reason an overlay does: it floats over the screen, and while it
     * is up it is what a press is aimed at. Nothing used to ask about
     * it at all — `dismissTop` has never heard of `complete` — so a
     * press on Back with the card-name list open skipped it and acted
     * on whatever was behind it instead: a deck closing, or the app
     * leaving, while the suggestions stayed exactly where they were.
     *
     * A card is checked before a deck, and that ordering is the whole
     * point. Reading a card from inside a deck, the deck is still
     * open behind it, so a rule that asked about the deck first threw
     * the deck away while leaving the card on screen — one press that
     * visibly did nothing, and a second that fell through to Library.
     * `leaveCard` goes to the route the card was opened from, which
     * is the deck.
     */
    fun back(): AppState? = when {
        // `closed()` and not a rebuilt `Completion`: closing has to
        // leave the typed term alone. A press that handed back a whole
        // new `Completion` would carry whatever term the frame it was
        // built in happened to be drawing, which is how the web's
        // version used to put a search you had just cleared back on
        // the screen.
        complete.open -> copy(complete = complete.closed())
        // Inside the deck wizard, Back is a step first and a close
        // second — the same rule the entry wizard gets below, and
        // for the same reason: one press used to throw away every
        // answer in a seven-step flow.
        overlays.top == Overlay.NEW_DECK && newDeck.previousStep != null ->
            copy(newDeck = newDeck.goTo(newDeck.previousStep!!))
        overlays.any -> dismissTop()
        view == View.CARD -> leaveCard()
        // Back to the list as a route, not just by emptying `decks`.
        // The open deck is in the address — that is what lets a card
        // opened from it know where it came from — so closing it has
        // to put the address back too, or the screen says list and
        // the address still says deck.
        decks.openKey != null -> navigate(Route(View.DECKS))
        // The task page is a page of Admin Settings, so back is Admin
        // Settings — the same as its own Cancel.
        writingTask -> navigate(Route(View.ADMIN))
        // A task's own page is the same: back is the list it came from.
        openTaskKey != null -> navigate(Route(View.ADMIN))
        // And a person's page. It had a "← Everybody" button and back
        // fell through to the Library; the button is gone, so the
        // gesture has to go where it went.
        view == View.ADMIN && route.rest.isNotBlank() -> navigate(Route(View.ADMIN))
        // Inside the entry wizard, Back is a step and not an exit.
        // It had never heard of the wizard, so the gesture went
        // straight from step four to the Library and whatever was
        // half-filled in went with it. `previousStep` is null on the
        // first question and on the receipt, which is how this falls
        // through to leaving the screen at the ends.
        view == View.ENTRY && entry.previousStep != null ->
            copy(entry = entry.goTo(entry.previousStep!!))
        // The Fetch list's own page: an open Edit closes first, then
        // back is the entry box it came from.
        onFetchList && fetch.editing != null -> copy(fetch = fetch.cancelEdit())
        onFetchList -> leaveFetchList()
        // A profile is opened from a section, so back is that section.
        storyPage is StoryPage.Profile -> openStory("")
        // A Guide tile is a page of the Guide, so back is the tiles it
        // was among: Lore's for a story, the front page's for the rest.
        guideTile != null -> guideUp()
        view != View.DEFAULT -> navigate(View.DEFAULT)
        else -> null
    }

    /**
     * Would the next `back()` actually leave the app, with a pasted
     * list still sitting unsent in Mass Entry?
     *
     * Matt: "if you get to exit early, i want you to alert the user
     * that the changes will not be saved." `back()` only answers
     * *where* the press goes; a platform that just forwards a null
     * straight to its own exit — which is what Android's `BackHandler`
     * did — closes over whatever is unsaved without ever asking.
     * `entry.unsaved` is already the one rule for what counts as work
     * worth losing (`MassEntry`'s own gate, not a second one invented
     * here); this only tells a shell *when* that rule is the thing to
     * check — on the press that would otherwise walk out the door,
     * not on every press, and not on a press that is only moving to
     * another tab. The web's `beforeunload` asks the same question a
     * different way, by checking `entry.unsaved` against an event
     * that only fires on an actual tab close — this is that same
     * check, written so a second platform does not have to re-derive
     * when "leaving" is.
     */
    val wouldExitWithUnsavedEntry: Boolean get() = back() == null && entry.unsaved

    /** Closing an overlay throws away whatever it was holding. */
    private fun forget(o: Overlay): AppState = when (o) {
        Overlay.PALETTE -> copy(palette = palette.closed())
        Overlay.DECK_EDIT -> copy(deckEdit = null)
        Overlay.DECK_TWEAK -> copy(deckTweak = null)
        Overlay.DISASSEMBLE -> copy(disassemble = null)
        Overlay.NEW_DECK -> copy(newDeck = NewDeck())
        Overlay.RENAME -> copy(rename = null)
        Overlay.CARD_PEEK -> copy(peek = Peek())
        Overlay.CHEATSHEET -> this
    }

    // ------------------------------------------------------- the name box

    /**
     * A character typed into the card name box.
     *
     * Both the suggestion state and the filter hold that word, and
     * they have to move together in ONE copy. Done as two calls —
     * `onComplete(c)` then `onState(library)` — both build on the
     * `AppState` captured before the keystroke, so whichever lands
     * second throws the other away. That is what stopped the box
     * accepting a single character: `complete.term` never advanced,
     * and the input is bound to it.
     */
    /**
     * A whole search arriving from a link or a cold start.
     *
     * Not just `library.restoredFrom`: the card name box is bound to
     * `complete.term`, not to `filters.q`, so restoring only the
     * filters left the search applied with an empty box above it — no
     * way to see what was filtering and no way to clear it by hand.
     */
    fun restoredSearch(f: Filters): AppState = copy(
        library = library.restoredFrom(f),
        complete = complete.copy(term = f.q, items = emptyList(), open = false),
    )

    /**
     * The Library changed by anything other than the name box — a
     * filter, the sort, the pager, "Reset everything".
     *
     * The box is bound to `complete.term`, so when the name in the
     * filters moves the box has to move with it. Reset only cleared
     * `filters.q`, and the old name sat above an unfiltered grid.
     */
    fun filtered(next: Library): AppState = copy(
        library = next,
        complete = if (next.filters.q == complete.term) complete
        else complete.copy(term = next.filters.q, items = emptyList(), open = false),
    )

    fun typedCardName(c: Completion): AppState = copy(
        complete = c,
        library = library.where(library.filters.copy(q = c.term)),
    )

    // --------------------------------------------------------- shortcuts

    /**
     * A key, and what the whole app becomes because of it.
     *
     * Both platforms route their keyboard through this, so `d` cannot
     * mean decks in one build and nothing in the other. Unhandled keys
     * come back null.
     */
    fun onKey(key: String, typing: Boolean = false, meta: Boolean = false, ctrl: Boolean = false): AppState? {
        val chord = Shortcuts.ofChord(key, meta, ctrl)
        val action = chord ?: Shortcuts.of(key, typing, admin, overlays.any) ?: return null
        return when (action) {
            is Action.Go -> navigate(action.view)
            Action.OpenPalette -> opening(Overlay.PALETTE).copy(palette = palette.opened())
            Action.ShowHelp -> say(Shortcuts.help(admin))
            Action.Close -> dismissTop()
        }
    }

    // ------------------------------------------------------------ entry

    /**
     * A finished entry becomes a history row.
     *
     * Recorded here rather than by whichever screen happened to call
     * apply, so a share that writes from the Android activity and a
     * paste that writes from the web land in the same list.
     */
    fun recordEntry(now: String): AppState =
        if (entry.result == null) this
        else copy(history = history.remember(EntryHistory.of(entry, now, viewing)))

    /**
     * A write that came back. The wizard is over, so it goes.
     *
     * Matt: "when a 'entry' flow of any kind finishes, DO NOT fucking
     * ask for more ... just exit the fucking flow back to home". It
     * used to end on a receipt whose only button was "Enter more".
     *
     * The one time it stays is when the server dropped cards: the
     * receipt is the only place that says which, and leaving would
     * throw that away. Its button leaves too — see [leftEntry].
     */
    fun entryApplied(a: Applied, now: String): AppState {
        val done = copy(entry = entry.finished(a)).shareUsed().recordEntry(now)
        if (a.failed > 0 || a.errors.isNotEmpty()) return done
        return done.leftEntry().say(done.entry.receipt)
    }

    /**
     * Out of the entry wizard and home, with nothing of the last run
     * kept. The Library is told its rows are old, because the write
     * that just landed is exactly what changed them.
     */
    fun leftEntry(): AppState =
        copy(entry = MassEntry(), library = library.copy(loadedFor = null)).navigate(View.LIBRARY)

    /**
     * A deck the server has made. The wizard closes and the deck it
     * made is where you land, rather than a "Created" step with a
     * Done button in front of it.
     *
     * A deck started from the entry wizard's third answer leaves that
     * wizard behind too, or going back to Entry would find the list
     * the deck was made from still sitting in it.
     */
    fun deckCreated(key: String, name: String): AppState {
        val entryLeft = if (entry.startingADeck) copy(entry = MassEntry()) else this
        return entryLeft.navigate(Route(View.DECKS, key)).say("Created $name")
    }

    companion object {
        /**
         * How long a toast says its piece before it goes on its own.
         *
         * One number, shared by both platforms, because a `5000`
         * hard-coded twice is exactly how a web fade and an Android
         * fade drift apart. Long enough to read a sentence, short
         * enough to stop mattering.
         */
        const val TOAST_MS = 5_000L
    }

}

/**
 * Loading a screen.
 *
 * Returns the statements a view needs, so the platforms run them and
 * hand the rows back. Keeping the SQL here rather than in two UIs is the
 * point of the whole exercise.
 */
object Load {

    /** The Library needs its page and its count, from the same search. */
    fun library(s: Library): Pair<Sql, Sql> = s.queries()

    /** Every collection's, for a reader the server has said is nobody. */
    fun decks(): Sql = DeckQueries.all(DeckQueries.EVERY)

    /** The decks of one collection. */
    fun decks(owner: String): Sql = DeckQueries.all(owner)

    fun deck(key: String): Sql = DeckQueries.cards(key)

    fun stats(scope: StatsScope): Sql = StatsQueries.totals(scope)

    /**
     * Everything the card page shows: the card itself, then the
     * printings, the decks, the legality and the rulings.
     *
     * The face is first because it is the card. Every other query
     * here is about the collection's relationship to it, and for a
     * long time those four were the only ones, which is how both
     * platforms ended up with a card page that never said what the
     * card does.
     */
    fun card(nameNorm: String, owner: String): List<Sql> = listOf(
        CardQueries.face(nameNorm),
        CardQueries.printings(nameNorm),
        CardQueries.usedIn(nameNorm, owner),
        CardQueries.legalities(nameNorm),
        CardQueries.rulings(nameNorm),
        CardQueries.facts(nameNorm),
    )

    /**
     * The answers to [card], handed back in its order, as the page.
     *
     * Here rather than in each shell: the website and the phone each
     * picked the five answers apart themselves, and only the website
     * remembered to take the card's real name off its printings.
     */
    fun cardDetail(
        nameNorm: String,
        label: String,
        answers: List<Pair<List<String>, List<JsonArray>>>,
    ): CardDetail {
        val (f, p, u, l, r) = answers
        val owned = CardQueries.decodePrintings(p.first, p.second)
        return CardDetail(
            name = label,
            nameNorm = nameNorm,
            printings = owned,
            usedIn = CardQueries.decodeUses(u.first, u.second),
            legalities = CardQueries.decodeLegalities(l.first, l.second),
            rulings = CardQueries.decodeRulings(r.first, r.second),
            faces = CardQueries.decodeFaces(f.first, f.second),
            facts = answers.getOrNull(5)?.let { CardQueries.decodeFacts(it.first, it.second) } ?: CardFacts(),
        ).named(owned)
    }

    fun find(term: String): Sql = PaletteQueries.find(term)

    /** The whole filtered set, unpaged, for an export. */
    fun export(filters: Filters): Sql = Export.query(filters)

    /**
     * Which route needs what.
     *
     * A platform asks this rather than deciding for itself, so opening
     * the Stats tab cannot fetch different things on Android than on the
     * web.
     */
    /**
     * What a route has to fetch before its page means anything.
     *
     * `collectionKnown` is the gate on the three scoped pages. There
     * is nothing for them to show until there is a collection to show
     * — see `AppState.collectionKnown` — and asking anyway is what
     * read every collection at once. A card is not a collection, so
     * its page still loads for a stranger following a link.
     */
    fun needs(route: Route, collectionKnown: Boolean = true): List<String> = when (route.view) {
        View.LIBRARY -> if (collectionKnown) listOf("cards", "count") else emptyList()
        // The tiles are every account; a tile's page is a Library
        // whose key is in the address, so it never waits on who you are.
        View.USERS -> if (route.rest.isEmpty()) listOf("users") else listOf("cards", "count")
        View.DECKS -> when {
            !collectionKnown -> emptyList()
            route.rest.isEmpty() -> listOf("decks")
            else -> listOf("decks", "deck")
        }
        View.STATS -> if (collectionKnown) listOf("totals") else emptyList()
        View.LOGS -> listOf("logs")
        // Not collection-scoped: it is every account there is, which
        // is why only an admin can ask for it.
        View.ADMIN -> listOf("people")
        View.CARD -> listOf("card")
        View.ENTRY -> emptyList()
        // Nothing until a list is pasted and Find is pressed.
        View.FETCH -> emptyList()
        // Everything on it is in `Guide`; it never asks the server.
        View.GUIDE, View.TOOLS -> emptyList()
    }

    /**
     * Stats scoping used to live in the route — `#/stats/matt` — back
     * when the page had a switch to set it with. The page is one
     * collection's now, so the scope comes from which collection is
     * on screen; this stays only so an old bookmark still names one.
     */
    fun scopeFrom(rest: String): StatsScope = StatsScope(rest.takeIf { it.isNotBlank() })
}
