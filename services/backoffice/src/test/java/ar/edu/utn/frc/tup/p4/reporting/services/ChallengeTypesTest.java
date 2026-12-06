package ar.edu.utn.frc.tup.p4.reporting.services;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("unit")
@DisplayName("ChallengeTypes Tests")
class ChallengeTypesTest {

    @Test
    @DisplayName("LIVES and LLM have no attempt limit; NORMAL, unknown and null do")
    void unlimitedTypes() {
        assertTrue(ChallengeTypes.isUnlimited("LIVES"));
        assertTrue(ChallengeTypes.isUnlimited("LLM"));
        assertFalse(ChallengeTypes.isUnlimited("NORMAL"));
        assertFalse(ChallengeTypes.isUnlimited(null));
        assertFalse(ChallengeTypes.isUnlimited("llm"));
    }

    @Test
    @DisplayName("only LIVES is life recovery")
    void lifeRecovery() {
        assertTrue(ChallengeTypes.isLifeRecovery("LIVES"));
        assertFalse(ChallengeTypes.isLifeRecovery("LLM"));
        assertFalse(ChallengeTypes.isLifeRecovery(null));
    }
}
