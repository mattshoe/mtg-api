package org.mattshoe.mtg.core

/**
 * How far a bracket lets a deck go on one question: not at all, a
 * little, or as far as it likes. Drawn as a mark AND a word on both
 * shells, never a hue alone, because Matt is colourblind.
 */
enum class Allowed(val mark: String) { NO("✕"), SOME("~"), YES("✓") }

/** One question a bracket answers: Game Changers, combos and so on. */
data class BracketRule(val topic: String, val allowed: Allowed, val short: String, val detail: String = "")

/** One of Commander's five brackets. */
data class Bracket(
    val number: Int,
    val name: String,
    val tagline: String,
    val about: String,
    val games: String,
    val rules: List<BracketRule>,
)

/**
 * Commander's brackets, lowest first.
 *
 * Matt: "create a guide section which shows the rules on brackets ...
 * stylish and very intuitive to quickly skim over and understand ...
 * each bracket section should have its own tile or section or card or
 * something, and each should be collapsed by default ... sort them in
 * ascending order".
 *
 * As Wizards' Commander Brackets update of 14 December 2026 has them:
 * brackets 2 to 5 renamed, the old 4 and 5 folded into a new 5 so the
 * top of bracket 3 has a 4 of its own, bracket 3 losing two-card combos
 * and the Permanent Fast Mana Game Changers, and extra turns asked as
 * "do you intend to take more than one?". Tutors are no longer one of
 * Wizards' questions, so they are not one of these.
 *
 * Every bracket answers the same five questions in the same order, so
 * two open cards can be read side by side. Both shells draw them from
 * here. When Wizards change the brackets, this changes.
 */
object Brackets {

    /** The line over the cards, the same on both shells. */
    const val ABOUT = "Wizards' five brackets say how hard a Commander deck hits, so a table can agree on a game. " +
        "Pick the bracket first and build for it. Tap a bracket to open it."

    private fun gameChangers(allowed: Allowed, short: String) = BracketRule("Game Changers", allowed, short)
    private fun fastMana(allowed: Allowed, short: String, detail: String = "") = BracketRule("Fast mana", allowed, short, detail)
    private fun combos(allowed: Allowed, short: String, detail: String = "") = BracketRule("Two-card combos", allowed, short, detail)
    private fun landDenial(allowed: Allowed, short: String) = BracketRule("Mass land denial", allowed, short)
    private fun extraTurns(allowed: Allowed, short: String, detail: String = "") = BracketRule("Extra turns", allowed, short, detail)

    private val FAST = "The Game Changers Wizards file as ${GameChangerKind.FAST_MANA.title}: Ancient Tomb, Chrome Mox, the Moxen and the like."
    private const val ONE_TURN = "No more than one extra turn meant. One Time Warp is fine. Two, or one you can recur, is not."

    private val lower = listOf(
        gameChangers(Allowed.NO, "None"),
        fastMana(Allowed.NO, "None", "No fast-mana Game Changers. Every deck still gets its Sol Ring."),
        combos(Allowed.NO, "None"),
        landDenial(Allowed.NO, "None"),
        extraTurns(Allowed.SOME, "One at most", ONE_TURN),
    )

    val all: List<Bracket> = listOf(
        Bracket(
            1, "Exhibition", "Theme first, winning second.",
            "Ultra-casual. Decks built around a theme, a joke or a story, guided by flavour rather than power. House rules the table agrees on are welcome. Talk about it before the game.",
            "Expect around nine turns.",
            lower,
        ),
        Bracket(
            2, "Battlecruiser", "Long, incremental games.",
            "Traditional Commander. Decks with a focused plan, low pressure early and wins set up over several turns. Many decks belong here.",
            "Expect around eight turns.",
            lower,
        ),
        Bracket(
            3, "Clash", "More power, still no combos.",
            "More disruption, consistency and power, and the first Game Changers, but no fast mana and no two-card combos.",
            "Expect around seven turns.",
            listOf(
                gameChangers(Allowed.SOME, "Up to three"),
                fastMana(Allowed.NO, "None", "$FAST Those wait for bracket 4. Sol Ring is still fine."),
                combos(Allowed.NO, "None", "Not even late: the old \"not before turn six\" is gone. Combos start at bracket 4."),
                landDenial(Allowed.NO, "None"),
                extraTurns(Allowed.SOME, "One at most", ONE_TURN),
            ),
        ),
        Bracket(
            4, "High-Power", "Explosive and well tuned.",
            "Powerful, tuned decks with combos, extra turns and plenty of Game Changers, short of the strongest deck you could build.",
            "Expect around five turns.",
            listOf(
                gameChangers(Allowed.SOME, "Up to six"),
                fastMana(Allowed.SOME, "Up to three", "Up to three of the six Game Changers can be fast mana. $FAST"),
                combos(Allowed.YES, "Any"),
                landDenial(Allowed.NO, "None"),
                extraTurns(Allowed.YES, "Allowed"),
            ),
        ),
        Bracket(
            5, "Unlimited", "Anything goes, built to win.",
            "The strongest decks you can build, winning above everything else, with no limits but the ban list. cEDH lives here, but not every bracket 5 deck is cEDH.",
            "A game can end on any turn.",
            listOf(
                gameChangers(Allowed.YES, "Any number"),
                fastMana(Allowed.YES, "Any"),
                combos(Allowed.YES, "Any"),
                landDenial(Allowed.YES, "Allowed"),
                extraTurns(Allowed.YES, "Allowed"),
            ),
        ),
    )
}
