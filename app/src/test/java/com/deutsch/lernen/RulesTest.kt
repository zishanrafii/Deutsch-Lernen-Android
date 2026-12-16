package com.deutsch.lernen

import org.junit.Assert.*
import org.junit.Test

/** Pure-logic checks of the website-compatible rules (no Android classes needed). Run with `./gradlew testDebugUnitTest`. */
class RulesTest {
    private fun words(n: Int) = List(n) { VocabWord("a1-%03d".format(it + 1), "w$it", "b$it", "") }

    @Test fun firstSubLevelIsAlwaysUnlocked() {
        val subs = VocabData.subLevels(words(60))
        assertEquals(3, subs.size)
        assertTrue(VocabData.isUnlocked(subs, 0, emptySet()))
    }

    @Test fun nextSubLevelNeeds70PercentOfPrevious() {
        val subs = VocabData.subLevels(words(60))
        val first = subs[0].map { it.id }
        assertFalse(VocabData.isUnlocked(subs, 1, first.take(13).toSet()))   // 13/20 = 65%
        assertTrue(VocabData.isUnlocked(subs, 1, first.take(14).toSet()))    // 14/20 = 70%
        assertFalse(VocabData.isUnlocked(subs, 2, first.toSet()))            // sub-level 2 itself is untouched
    }

    @Test fun wordIdsMapToTheirLevel() {
        assertEquals(VocabLevel.A1, VocabLevel.fromWordId("a1-001"))
        assertEquals(VocabLevel.C2, VocabLevel.fromWordId("c2-2400"))
        assertNull(VocabLevel.fromWordId("x9-1"))
    }

    @Test fun quizConstantsMatchTheWebsite() {
        assertEquals(20, QuizRules.PER_STUFE)
        assertEquals(70, QuizRules.PASS_PCT)
        assertEquals(10, QuizRules.XP_CORRECT)
        assertEquals(50, QuizRules.XP_BONUS)
    }
}
