package org.mattshoe.mtg.core

/**
 * Wizards' five categories of Game Changer, from the Commander Brackets
 * update of 14 December 2026, in Wizards' order and under Wizards'
 * names. Bracket 3 turns away [FAST_MANA] and bracket 4 takes up to
 * three of them, so a card has to say which it is.
 */
enum class GameChangerKind(val title: String) {
    DISRUPTION("Disruption"),
    TUTOR("Tutors"),
    RESOURCE("Resource Advantage"),
    FAST_MANA("Permanent Fast Mana"),
    COMBO("Combo Pieces"),
}

/**
 * Commander's Game Changers: the cards that lift a deck out of the
 * lower brackets on their own.
 *
 * Matt: "add a guide section for game changers. it should be a list
 * of cards just like a deck page. tapping any of them should pop a
 * carousel like any other cards".
 *
 * Written down here rather than read from the collection, which only
 * holds the ones somebody owns. The list is Wizards', as the Commander
 * Brackets update of 14 December 2026 gave it: Griselbrand, Sylvan
 * Primordial, Entomb, Demonic Consultation, Tainted Pact, Displacer
 * Kitten, Mana Drain, Mox Opal, Mox Amber and Gemstone Caverns on, and
 * Biorhythm, Coalition Victory, Consecrated Sphinx and Panoptic Mirror
 * off. Scryfall's `is:gamechanger` had not caught up that day. One
 * printing each so the row and the carousel have art. When Wizards
 * change it, this changes.
 *
 * As [DeckCard]s, so the page is grouped and ordered by exactly the
 * rules a deck list is, and both shells draw it from here.
 */
object GameChangers {

    /** The line over the list, the same on both shells. */
    const val ABOUT = "Wizards' list of the cards that warp a Commander game on their own. " +
        "Brackets 1 and 2 allow none, bracket 3 allows up to three but no Permanent Fast Mana, " +
        "4 up to six with at most three of those, and 5 any number. Tap a card to see it."

    /**
     * What a carousel and a deck row call a game changer. Matt: "i want
     * a clear indicator in carousels and deck lists for any game
     * changer cards".
     */
    const val MARK = "Game Changer"

    /** The same mark on a deck row, where the name needs the room. Read aloud as [MARK]. */
    const val SHORT = "GC"

    /**
     * Whether a card is on the list. By its front face, in any
     * capitals, so a deck's or the Library's two-faced card finds it
     * whichever way it is named, as [Banned.formatsOf] does.
     */
    fun isOne(name: String): Boolean = front(name) in names

    private fun front(name: String): String = name.substringBefore(" // ").trim().lowercase()

    /** Which of Wizards' five categories a Game Changer is in, by its front face; null for any other card. */
    fun kindOf(name: String): GameChangerKind? = kinds[front(name)]

    /** The carousel's line for a Game Changer, its category, on every carousel. Nothing for any other card. */
    fun tag(name: String): PeekTag? = kindOf(name)?.let { PeekTag(it.title) }

    /** As Wizards sorted them on 14 December 2026. Tainted Pact is a tutor and a combo piece; Wizards filed it under Tutors. */
    private val kinds: Map<String, GameChangerKind> by lazy {
        mapOf(
            GameChangerKind.DISRUPTION to listOf(
                "Aura Shards", "Braids, Cabal Minion", "Cyclonic Rift", "Drannith Magistrate", "Farewell",
                "Fierce Guardianship", "Force of Will", "Glacial Chasm", "Grand Arbiter Augustin IV", "Humility",
                "Narset, Parter of Veils", "Notion Thief", "Opposition Agent", "Orcish Bowmasters",
                "Teferi's Protection", "Tergrid, God of Fright", "The Tabernacle at Pendrell Vale",
            ),
            GameChangerKind.TUTOR to listOf(
                "Crop Rotation", "Demonic Consultation", "Demonic Tutor", "Enlightened Tutor", "Entomb", "Gamble",
                "Gifts Ungiven", "Imperial Seal", "Intuition", "Mystical Tutor", "Natural Order",
                "Survival of the Fittest", "Tainted Pact", "Vampiric Tutor", "Worldly Tutor",
            ),
            GameChangerKind.RESOURCE to listOf(
                "Bolas's Citadel", "Field of the Dead", "Griselbrand", "Jeska's Will", "Mana Drain", "Necropotence",
                "Rhystic Study", "Seedborn Muse", "Smothering Tithe", "Sylvan Primordial", "The One Ring",
            ),
            GameChangerKind.FAST_MANA to listOf(
                "Ancient Tomb", "Chrome Mox", "Gaea's Cradle", "Gemstone Caverns", "Grim Monolith",
                "Lion's Eye Diamond", "Mana Vault", "Mishra's Workshop", "Mox Amber", "Mox Diamond", "Mox Opal",
                "Serra's Sanctum",
            ),
            GameChangerKind.COMBO to listOf("Ad Nauseam", "Displacer Kitten", "Thassa's Oracle", "Underworld Breach"),
        ).flatMap { (kind, names) -> names.map { front(it) to kind } }.toMap()
    }

    private val names: Set<String> by lazy { cards.map { front(it.name) }.toSet() }

    /** The line above the list while a name is searched. */
    fun count(n: Int): String = "$n of ${cards.size} cards"

    /** What the page says when no name has every word. */
    fun none(query: String): String = "No game changer is called \"${GuideSearch.words(query).joinToString(" ")}\"."

    val cards: List<DeckCard> = listOf(
        gc("Ad Nauseam", "a9f2c53e-ff58-4aa8-89a6-4f45628cc571", "Instant", "B", "{3}{B}{B}", "rare", 1362L, "2xm", "76"),
        gc("Ancient Tomb", "bd3d4b4b-cf31-4f89-8140-9650edb03c7b", "Land", "", "", "rare", 69L, "uma", "236"),
        gc("Aura Shards", "a6222cc6-996e-4b73-af87-e837bf1eb921", "Enchantment", "GW", "{1}{G}{W}", "uncommon", 1060L, "cmd", "182"),
        gc("Bolas's Citadel", "d2124603-d20e-40eb-97f0-a66323397ac2", "Legendary Artifact", "B", "{3}{B}{B}{B}", "rare", 276L, "war", "79"),
        gc("Braids, Cabal Minion", "27691efa-052d-4afe-b9ef-159858ca660f", "Legendary Creature — Human Minion", "B", "{2}{B}{B}", "rare", 4734L, "mh2", "273"),
        gc("Chrome Mox", "f340cbf7-5bbe-45b9-a4bf-d1caa500ff93", "Artifact", "", "{0}", "mythic", 156L, "2xm", "240"),
        gc("Crop Rotation", "523414cb-f8db-407a-808a-01454e03d8b9", "Instant", "G", "{G}", "uncommon", 217L, "dmr", "154"),
        gc("Cyclonic Rift", "dfb7c4b9-f2f4-4d4e-baf2-86551c8150fe", "Instant", "U", "{1}{U}", "mythic", 58L, "rvr", "40"),
        gc("Demonic Consultation", "1d779f19-3068-4976-b96b-8f93d156900b", "Instant", "B", "{B}", "uncommon", 936L, "me2", "85"),
        gc("Demonic Tutor", "a24b4cb6-cebb-428b-8654-74347a6a8d63", "Sorcery", "B", "{1}{B}", "mythic", 64L, "cmm", "150"),
        gc("Displacer Kitten", "c7a401b8-29fb-46ef-a663-427f66724d5c", "Creature — Cat Beast", "U", "{3}{U}", "rare", 547L, "clb", "63"),
        gc("Drannith Magistrate", "98b0a4a8-9319-451b-9b79-b0bca7a41e91", "Creature — Human Wizard", "W", "{1}{W}", "rare", 759L, "iko", "11"),
        gc("Enlightened Tutor", "1c9675fb-1a89-420f-aea8-50e0642f549c", "Instant", "W", "{W}", "rare", 123L, "dmr", "6"),
        gc("Entomb", "3caa9c55-5e3b-436b-84a9-b7ccebf63799", "Instant", "B", "{B}", "rare", 320L, "dmr", "82"),
        gc("Farewell", "114d2180-093b-4838-97ad-badbc8ee50b0", "Sorcery", "W", "{4}{W}{W}", "rare", 177L, "mkc", "64"),
        gc("Field of the Dead", "470ca3f4-29aa-4c4c-8ff2-8cdd70c69943", "Land", "", "", "rare", 490L, "m20", "247"),
        gc("Fierce Guardianship", "f7f3dd95-bd14-4e0f-a388-444f9cf1b0dc", "Instant", "U", "{2}{U}", "rare", 82L, "cmm", "94"),
        gc("Force of Will", "89f612d6-7c59-4a7b-a87d-45f789e88ba5", "Instant", "U", "{3}{U}{U}", "mythic", 201L, "dmr", "50"),
        gc("Gaea's Cradle", "25b0b816-0583-44aa-9dc5-f3ff48993a51", "Legendary Land", "G", "", "rare", 447L, "usg", "321"),
        gc("Gamble", "8e37fae5-ddd0-4e16-8581-71579f89d9c5", "Sorcery", "R", "{R}", "rare", 241L, "dmr", "121"),
        gc("Gemstone Caverns", "7f273641-c5f3-48bc-b89e-3cff52d26a0b", "Legendary Land", "", "", "mythic", 178L, "tsr", "280"),
        gc("Gifts Ungiven", "cc950b6c-0346-4939-b36b-9f10a75f7a32", "Instant", "U", "{3}{U}", "rare", 1542L, "2x2", "51"),
        gc("Glacial Chasm", "0c008129-daba-46bc-829c-d2c0c13ecdd3", "Land", "", "", "rare", 2241L, "me2", "229"),
        gc("Grand Arbiter Augustin IV", "f43748ea-1d65-4ee8-9c66-221412a284c0", "Legendary Creature — Human Advisor", "UW", "{2}{W}{U}", "rare", 1802L, "2x2", "221"),
        gc("Grim Monolith", "9ddc9fe1-17c8-4e1d-aeb8-c4214e881280", "Artifact", "", "{2}", "rare", 676L, "ulg", "126"),
        gc("Griselbrand", "4069e510-f3f3-4668-9f13-3546fa9bc7c3", "Legendary Creature — Demon", "B", "{4}{B}{B}{B}{B}", "mythic", null, "inr", "115"),
        gc("Humility", "55ad6a45-a840-45ba-89ad-066e20e983f3", "Enchantment", "W", "{2}{W}{W}", "mythic", 11708L, "tpr", "16"),
        gc("Imperial Seal", "e71a6bd3-7478-4c3a-8ae0-98352ce28492", "Sorcery", "B", "{B}", "mythic", 540L, "2x2", "79"),
        gc("Intuition", "b13e73a5-067d-4dbd-9c98-34a0db6140de", "Instant", "U", "{2}{U}", "rare", 2029L, "tpr", "54"),
        gc("Jeska's Will", "99e0c371-1024-4432-9fd9-3bc29c8d38e4", "Sorcery", "R", "{2}{R}", "rare", 107L, "mkc", "156"),
        gc("Lion's Eye Diamond", "758f95f8-bcb0-43ae-b474-56ebd855951e", "Artifact", "", "{0}", "mythic", 741L, "vma", "271"),
        gc("Mana Drain", "3c429c40-2389-41e5-8681-4bb274e25eba", "Instant", "U", "{U}{U}", "mythic", 119L, "2x2", "57"),
        gc("Mana Vault", "c1a31d52-a407-4ded-bfca-cc812f11afa0", "Artifact", "", "{1}", "mythic", 152L, "2x2", "308"),
        gc("Mishra's Workshop", "aac0c8df-f01d-4178-8d66-ee603f814d24", "Land", "", "", "mythic", 3694L, "vma", "305"),
        gc("Mox Amber", "66024e69-ad60-4c9a-a0ca-da138d33ad80", "Legendary Artifact", "", "{0}", "mythic", 198L, "dom", "224"),
        gc("Mox Diamond", "bf9fecfd-d122-422f-bd0a-5bf69b434dfe", "Artifact", "", "{0}", "mythic", 248L, "tpr", "228"),
        gc("Mox Opal", "56001a36-126b-4c08-af98-a6cc4d84210e", "Legendary Artifact", "", "{0}", "mythic", 246L, "2xm", "275"),
        gc("Mystical Tutor", "36fa9a0b-b0c9-43ea-ba11-99d7982f974e", "Instant", "U", "{U}", "rare", 162L, "dmr", "60"),
        gc("Narset, Parter of Veils", "4e6e5c63-b6e5-4756-bf23-6c6f8669442d", "Legendary Planeswalker — Narset", "U", "{1}{U}{U}", "uncommon", 977L, "cmm", "853"),
        gc("Natural Order", "bfe3329c-7faa-4925-b9d2-075a1ab27e80", "Sorcery", "G", "{2}{G}{G}", "mythic", 1534L, "ema", "177"),
        gc("Necropotence", "c89c6895-b0f8-444a-9c89-c6b4fd027b3e", "Enchantment", "B", "{B}{B}{B}", "mythic", 522L, "ima", "98"),
        gc("Notion Thief", "f675f509-4343-4568-96dd-265626cb6c2b", "Creature — Human Rogue", "BU", "{2}{U}{B}", "rare", 1210L, "znc", "96"),
        gc("Opposition Agent", "086f97e9-8b62-44f3-b467-149c2ac5ca78", "Creature — Human Rogue", "B", "{2}{B}", "rare", 592L, "cmr", "141"),
        gc("Orcish Bowmasters", "7c024bae-5631-4e20-ac69-df392ac9e109", "Creature — Orc Archer", "B", "{1}{B}", "rare", 260L, "ltr", "103"),
        gc("Rhystic Study", "9f37c5b6-a59c-45cd-9a99-e9357fe9ea1b", "Enchantment", "U", "{2}{U}", "rare", 46L, "j22", "114"),
        gc("Seedborn Muse", "76f58441-5674-4f1e-af9b-94e14ab7e619", "Creature — Spirit", "G", "{3}{G}{G}", "rare", 286L, "tdc", "268"),
        gc("Serra's Sanctum", "f7a18130-dbaa-4657-a885-3a96a985935a", "Legendary Land", "W", "", "rare", 3098L, "usg", "325"),
        gc("Smothering Tithe", "861b5889-0183-4bee-afeb-a4b2aa700a8e", "Enchantment", "W", "{3}{W}", "mythic", 66L, "cmm", "57"),
        gc("Survival of the Fittest", "4ef0d7f9-ddb9-4e83-a9bf-09bec22fc80d", "Enchantment", "G", "{1}{G}", "mythic", 2365L, "tpr", "199"),
        gc("Sylvan Primordial", "0483c869-38dc-4b0b-82f3-dd08a1ab985f", "Creature — Avatar", "G", "{5}{G}{G}", "rare", null, "gtc", "136"),
        gc("Tainted Pact", "c513f51b-a0db-4c08-8acc-1e91060b93b7", "Instant", "B", "{1}{B}", "rare", 921L, "ody", "164"),
        gc("Teferi's Protection", "483fa1cb-1e35-44f2-a143-98c0f107f5ca", "Instant", "W", "{2}{W}", "rare", 109L, "2x2", "32"),
        gc("Tergrid, God of Fright // Tergrid's Lantern", "14dc88ee-bba9-4625-af0d-89f3762a0ead", "Legendary Creature — God // Legendary Artifact", "B", "{3}{B}{B}", "rare", 1587L, "khm", "112", layout = "modal_dfc"),
        gc("Thassa's Oracle", "726e8b29-13e9-4138-b6a9-d2a0d8188d1c", "Creature — Merfolk Wizard", "U", "{U}{U}", "rare", 452L, "thb", "73"),
        gc("The One Ring", "d5806e68-1054-458e-866d-1f2470f682b2", "Legendary Artifact", "", "{4}", "mythic", 96L, "ltr", "246"),
        gc("The Tabernacle at Pendrell Vale", "cd3f7f4e-cb25-4121-96a0-a4dc530420b9", "Legendary Land", "", "", "rare", 8849L, "me3", "212"),
        gc("Underworld Breach", "0e51d796-7279-4c06-87f0-37adbdaa41df", "Enchantment", "R", "{1}{R}", "rare", 389L, "thb", "161"),
        gc("Vampiric Tutor", "34a0203f-9cce-43a4-9cb7-8ce6647895cd", "Instant", "B", "{B}", "mythic", 115L, "dmr", "108"),
        gc("Worldly Tutor", "f39aa2e9-e294-4ce6-bf5e-e1f579101a7a", "Instant", "G", "{G}", "rare", 170L, "dmr", "185"),
    )

    /** By type, in a deck list's order, alphabetical inside each. See `DecksState.byType`. */
    val byType: List<Pair<DeckGroup, List<DeckCard>>> = cards.groupBy { it.group }
        .toList()
        .sortedBy { (group, _) -> group.ordinal }
        .map { (group, list) -> group to list.sortedBy { it.name.lowercase() } }

    /** Every card in the order the page draws it, so the carousel's next is the next row down. */
    val pageOrder: List<DeckCard> = byType.flatMap { (_, cards) -> cards }

    /**
     * The sections with only the cards whose name has every word typed,
     * in any capitals and with or without apostrophes, so "lions eye"
     * finds Lion's Eye Diamond. A section with none left is not drawn.
     */
    fun byType(query: String): List<Pair<DeckGroup, List<DeckCard>>> {
        val words = GuideSearch.words(plain(query))
        if (words.isEmpty()) return byType
        return byType
            .map { (group, cards) -> group to cards.filter { c -> words.all { plain(c.name).contains(it, ignoreCase = true) } } }
            .filter { (_, cards) -> cards.isNotEmpty() }
    }

    private fun plain(s: String): String = s.replace("'", "").replace("’", "")

    internal fun gc(
        name: String,
        scryfallId: String,
        typeLine: String,
        identity: String,
        manaCost: String,
        rarity: String,
        edhrecRank: Long?,
        set: String,
        number: String,
        /** Only where it matters: the carousel turns a two-faced card over. */
        layout: String? = null,
    ) = DeckCard(
        name = name,
        qty = 1,
        role = null,
        owned = 0,
        nameNorm = name.lowercase(),
        typeLine = typeLine,
        scryfallId = scryfallId,
        manaCost = manaCost.ifEmpty { null },
        // A colourless identity is NULL in the collection, not "".
        colorIdentity = identity.ifEmpty { null },
        rarity = rarity,
        setCode = set,
        collectorNumber = number,
        edhrecRank = edhrecRank,
        layout = layout,
    )
}

/** The Game Changers page as it stands: every section with a card the search found. */
val AppState.gameChangers: List<Pair<DeckGroup, List<DeckCard>>> get() = GameChangers.byType(gameChangerSearch)

/** What the carousel runs over: the rows on the page, top to bottom. */
val AppState.gameChangerOrder: List<DeckCard> get() = gameChangers.flatMap { (_, cards) -> cards }

/** Whether a name is typed, so the page says how many it found. */
val AppState.gameChangersSearching: Boolean get() = GuideSearch.words(gameChangerSearch).isNotEmpty()

fun AppState.searchGameChangers(query: String): AppState = copy(gameChangerSearch = query)

/**
 * A row of the Game Changers page was tapped: the carousel over the
 * list as it stands, at that card.
 */
fun AppState.peekGameChanger(card: DeckCard): AppState =
    peekAt(gameChangerOrder.indexOfFirst { it.nameNorm == card.nameNorm }, PeekOf.GAME_CHANGERS)
