package com.utn.socialnotifications.chat.moderation.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class AhoCorasickAutomatonTest {

    private static AhoCorasickAutomaton automaton(final String... keywords) {
        final AhoCorasickAutomaton.Builder builder = AhoCorasickAutomaton.builder();
        for (final String keyword : keywords) {
            builder.addKeyword(keyword);
        }
        return builder.build();
    }

    @Test
    @DisplayName("Null and empty text yield no matches")
    void nullAndEmptyTextYieldNothing() {
        final AhoCorasickAutomaton ac = automaton("bad");
        assertTrue(ac.parseText(null).isEmpty());
        assertTrue(ac.parseText("").isEmpty());
    }

    @Test
    @DisplayName("Null and empty keywords are ignored by the builder")
    void nullAndEmptyKeywordsAreIgnored() {
        final AhoCorasickAutomaton ac = automaton(null, "", "bad");
        assertEquals(List.of("bad"), ac.parseText("so bad"));
    }

    @Test
    @DisplayName("A keyword is matched only on word boundaries")
    void matchesOnlyOnWordBoundaries() {
        final AhoCorasickAutomaton ac = automaton("ass");
        assertTrue(ac.parseText("class").isEmpty());
        assertTrue(ac.parseText("assassin").isEmpty());
        assertEquals(List.of("ass"), ac.parseText("you ass!"));
        assertEquals(List.of("ass"), ac.parseText("ass"));
    }

    @Test
    @DisplayName("Digits count as word characters for the boundary check")
    void digitsAreWordCharacters() {
        final AhoCorasickAutomaton ac = automaton("bad");
        assertTrue(ac.parseText("bad1").isEmpty());
        assertTrue(ac.parseText("1bad").isEmpty());
        assertEquals(List.of("bad"), ac.parseText("1-bad-1"));
    }

    @Test
    @DisplayName("A keyword that is a suffix of another is reported through failure links, boundary permitting")
    void suffixKeywordsRespectBoundaries() {
        final AhoCorasickAutomaton ac = automaton("she", "he");
        // Inside "she" the "he" suffix is preceded by a letter, so only "she" is a whole-word match.
        assertEquals(List.of("she"), ac.parseText("she"));
        // Standing alone, "he" is reachable through the same automaton.
        assertEquals(List.of("he"), ac.parseText("oh he"));
    }

    @Test
    @DisplayName("The same keyword is reported once per occurrence")
    void reportsEveryOccurrence() {
        final AhoCorasickAutomaton ac = automaton("no");
        assertEquals(List.of("no", "no"), ac.parseText("no no"));
    }

    @Test
    @DisplayName("Matching is case sensitive; callers are expected to normalize")
    void isCaseSensitive() {
        final AhoCorasickAutomaton ac = automaton("bad");
        assertTrue(ac.parseText("BAD").isEmpty());
    }

    @Test
    @DisplayName("Scanning recovers after a partial match that fails")
    void recoversAfterPartialMatch() {
        final AhoCorasickAutomaton ac = automaton("abcd");
        assertEquals(List.of("abcd"), ac.parseText("abc abcd"));
    }

    @Test
    @DisplayName("An automaton with no keywords never matches")
    void emptyAutomatonNeverMatches() {
        assertTrue(automaton().parseText("anything at all").isEmpty());
    }
}
