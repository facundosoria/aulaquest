package ar.edu.utn.frc.tup.p4.sokoban.domain;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GateCodeValidatorTest {

    private static final Duration BUDGET = Duration.ofSeconds(2);

    private final List<GateCheck> checks = List.of(
            new GateCheck("Map<\\w+,\\s*\\w+>", "Declare a Map"),
            new GateCheck("\\.put\\(", "Call put"),
            new GateCheck("for\\s*\\(", "Iterate with a for"));

    @Test
    void passesOnlyWhenEveryPatternMatches() {
        String code = "Map<String, Integer> m = new HashMap<>(); m.put(\"a\", 1); for (var e : m.entrySet()) {}";

        assertTrue(GateCodeValidator.failedMessages(checks, code, BUDGET).isEmpty());
    }

    @Test
    void returnsTheMessagesOfTheFailedChecksOnly() {
        List<String> failed = GateCodeValidator.failedMessages(checks, "Map<String, Integer> m;", BUDGET);

        assertEquals(List.of("Call put", "Iterate with a for"), failed);
    }

    @Test
    void matchingIsCaseSensitive() {
        List<String> failed = GateCodeValidator.failedMessages(
                List.of(new GateCheck("HashMap", "Use a HashMap")), "new hashmap<>()", BUDGET);

        assertEquals(List.of("Use a HashMap"), failed);
    }

    @Test
    void aNullSnippetFailsEveryCheck() {
        assertEquals(3, GateCodeValidator.failedMessages(checks, null, BUDGET).size());
    }

    @Test
    void aPatternThatExhaustsTheBudgetCountsAsNotMatched() {
        List<GateCheck> catastrophic = List.of(new GateCheck("(a+)+$", "Never matches in time"));
        String hostile = "a".repeat(5_000) + "!";

        List<String> failed = GateCodeValidator.failedMessages(catastrophic, hostile, Duration.ofMillis(50));

        assertEquals(List.of("Never matches in time"), failed);
    }
}
