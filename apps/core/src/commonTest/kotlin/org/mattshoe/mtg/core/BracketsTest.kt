package org.mattshoe.mtg.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The Guide's Commander brackets: one card per bracket, lowest first.
 *
 * Matt: "create a guide section which shows the rules on brackets ...
 * each bracket section should have its own tile or section or card or
 * something, and each should be collapsed by default ... sort them in
 * ascending order".
 *
 * As Wizards' Commander Brackets update of 14 December 2026 has them.
 * Matt: "the Bracket system has had some major updates as well".
 */
class BracketsTest {

    private val onThePage = AppState().navigate(Route.parse("#/guide/${Guide.BRACKETS}"))

    private fun bracket(n: Int): Bracket =
        Brackets.all.firstOrNull { it.number == n } ?: error("there is no bracket $n: ${Brackets.all.map { it.number }}")

    private fun says(n: Int, topic: String): BracketRule =
        bracket(n).rules.firstOrNull { it.topic == topic } ?: error("bracket $n says nothing about $topic: ${bracket(n).rules.map { it.topic }}")

    private fun allowed(topic: String) = (1..5).map { says(it, topic).allowed }

    @Test
    fun theBracketsTileComesRightAfterRulesAndBeforeGameChangers() {
        val slugs = Guide.tiles.map { it.slug }
        val at = slugs.indexOf(Guide.BRACKETS)
        assertTrue(at >= 0, "the Guide has no brackets tile: $slugs")
        assertEquals(slugs.indexOf(Guide.RULES) + 1, at, "the brackets tile is not right after Rules: $slugs")
        assertEquals(slugs.indexOf(Guide.GAME_CHANGERS) - 1, at, "the brackets tile is not right before Game Changers: $slugs")
        val tile = Guide.tiles[at]
        assertEquals("Brackets", tile.title)
        assertTrue("fast mana" in tile.blurb, "the brackets tile does not say they now ask about fast mana: ${tile.blurb}")
        assertEquals(tile, onThePage.guideTile, "#/guide/${Guide.BRACKETS} does not land on the tile")
        assertEquals("Brackets", onThePage.title)
    }

    @Test
    fun theBracketsGoOneToFiveUnderTheirDecember2026Names() {
        assertEquals(listOf(1, 2, 3, 4, 5), Brackets.all.map { it.number }, "the brackets are not in ascending order")
        assertEquals(listOf("Exhibition", "Battlecruiser", "Clash", "High-Power", "Unlimited"), Brackets.all.map { it.name })
        Brackets.all.forEach { b ->
            assertTrue(b.tagline.isNotBlank() && b.about.isNotBlank() && b.games.isNotBlank(), "bracket ${b.number} says nothing about itself: $b")
        }
        assertEquals(
            listOf("Expect around nine turns.", "Expect around eight turns.", "Expect around seven turns.", "Expect around five turns."),
            (1..4).map { bracket(it).games },
            "the turns each bracket expects are not Wizards' nine, eight, seven and five",
        )
        assertTrue("cEDH" in bracket(5).about, "bracket 5 does not say cEDH is part of it: ${bracket(5).about}")
    }

    @Test
    fun everyBracketAnswersTheSameQuestionsInTheSameOrder() {
        val topics = Brackets.all.map { b -> b.rules.map { it.topic } }.distinct()
        assertEquals(1, topics.size, "the brackets answer different questions: $topics")
        assertEquals(
            listOf("Game Changers", "Fast mana", "Two-card combos", "Mass land denial", "Extra turns"),
            topics.single(),
        )
    }

    @Test
    fun gameChangersAreNoneThenThreeThenSixThenAny() {
        assertEquals(listOf(Allowed.NO, Allowed.NO, Allowed.SOME, Allowed.SOME, Allowed.YES), allowed("Game Changers"))
        assertEquals("Up to three", says(3, "Game Changers").short)
        assertEquals("Up to six", says(4, "Game Changers").short)
        // The same as the Game Changers page says.
        listOf("bracket 3 allows up to three", "4 up to six", "5 any number").forEach {
            assertTrue(it in GameChangers.ABOUT, "the Game Changers page does not say \"$it\": ${GameChangers.ABOUT}")
        }
    }

    @Test
    fun permanentFastManaWaitsForBracketFourAndOnlyThreeOfItThere() {
        assertEquals(listOf(Allowed.NO, Allowed.NO, Allowed.NO, Allowed.SOME, Allowed.YES), allowed("Fast mana"))
        assertEquals("Up to three", says(4, "Fast mana").short)
        assertTrue(GameChangerKind.FAST_MANA.title in says(3, "Fast mana").detail, "bracket 3 does not name the category it turns away: ${says(3, "Fast mana")}")
        assertTrue("Sol Ring" in says(3, "Fast mana").detail, "bracket 3 does not say Sol Ring is still fine")
    }

    @Test
    fun combosWaitForBracketFourAndOnlyFiveAllowsLandDenial() {
        assertEquals(listOf(Allowed.NO, Allowed.NO, Allowed.NO, Allowed.YES, Allowed.YES), allowed("Two-card combos"))
        assertTrue("turn six" in says(3, "Two-card combos").detail, "bracket 3 does not say the old turn-six rule is gone")
        assertEquals(listOf(Allowed.NO, Allowed.NO, Allowed.NO, Allowed.NO, Allowed.YES), allowed("Mass land denial"))
    }

    @Test
    fun extraTurnsAreOneAtMostUntilBracketFour() {
        assertEquals(listOf(Allowed.SOME, Allowed.SOME, Allowed.SOME, Allowed.YES, Allowed.YES), allowed("Extra turns"))
        (1..3).forEach {
            assertEquals("One at most", says(it, "Extra turns").short)
            assertTrue("more than one" in says(it, "Extra turns").detail, "bracket $it does not ask whether you mean to take more than one")
        }
        val held = bracket(5).rules.filter { it.allowed != Allowed.YES }
        assertTrue(held.isEmpty(), "bracket 5 holds something back: $held")
    }
}
