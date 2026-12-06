package ar.edu.utn.frc.tup.p4.attempts.service;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.AiPolicy;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptMode;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Decision table of the effective AI assistance policy (contract 04). */
class AiPolicyRulesTest {

    static Stream<Arguments> decisionTable() {
        return Stream.of(
                // llmAllowed (cohort, node and challenge combined), node policy, challenge tutor mode, expected
                Arguments.of(false, AiPolicy.AGENT, AiPolicy.AGENT, AiPolicy.NONE),
                Arguments.of(false, null, AiPolicy.ASSISTED, AiPolicy.NONE),
                Arguments.of(true, AiPolicy.NONE, AiPolicy.AGENT, AiPolicy.NONE),
                Arguments.of(true, AiPolicy.SOCRATIC_TUTOR, AiPolicy.AGENT, AiPolicy.SOCRATIC_TUTOR),
                Arguments.of(true, AiPolicy.ASSISTED, AiPolicy.SOCRATIC_TUTOR, AiPolicy.ASSISTED),
                Arguments.of(true, AiPolicy.AGENT, AiPolicy.SOCRATIC_TUTOR, AiPolicy.AGENT),
                Arguments.of(true, AiPolicy.AGENT, null, AiPolicy.AGENT),
                Arguments.of(true, null, AiPolicy.SOCRATIC_TUTOR, AiPolicy.SOCRATIC_TUTOR),
                Arguments.of(true, null, AiPolicy.ASSISTED, AiPolicy.ASSISTED),
                Arguments.of(true, null, AiPolicy.AGENT, AiPolicy.AGENT),
                Arguments.of(true, null, null, AiPolicy.SOCRATIC_TUTOR));
    }

    @ParameterizedTest
    @MethodSource("decisionTable")
    void theNodePolicyWinsThenTheChallengeTutorModeAndTheCohortKeepsItsVeto(boolean llmAllowed, AiPolicy node,
            AiPolicy tutorMode, AiPolicy expected) {
        assertThat(AiPolicyRules.effective(llmAllowed, node, tutorMode)).isEqualTo(expected);
    }

    @Test
    void readsTheReportedPolicyAndFailsClosedOnUnknownValues() {
        assertThat(AiPolicy.reported("AGENT", true)).isEqualTo(AiPolicy.AGENT);
        assertThat(AiPolicy.reported("ASSISTED", null)).isEqualTo(AiPolicy.ASSISTED);
        assertThat(AiPolicy.reported("SUPERVISED", true)).isEqualTo(AiPolicy.NONE);
        assertThat(AiPolicy.reported("", true)).isNull();
        assertThat(AiPolicy.reported("  ", false)).isEqualTo(AiPolicy.NONE);
        assertThat(AiPolicy.reported(" ", null)).isNull();
        assertThat(AiPolicy.reported("NONE", true)).isEqualTo(AiPolicy.NONE);
    }

    @Test
    void aNodeWithoutPolicyInheritsTheChallengeUnlessTheGateSaysAiIsNotAllowed() {
        assertThat(AiPolicy.reported(null, true)).isNull();
        assertThat(AiPolicy.reported(null, false)).isEqualTo(AiPolicy.NONE);
        assertThat(AiPolicy.reported(null, null)).isNull();
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void marksExamsAsAssessment(boolean exam) {
        assertThat(AiPolicyRules.mode(exam)).isEqualTo(exam ? AttemptMode.ASSESSMENT : AttemptMode.PRACTICE);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "FULL", "none?"})
    void policyParsingFailsClosed(String raw) {
        assertThat(AiPolicy.parseOrNone(raw)).isEqualTo(AiPolicy.NONE);
    }

    @Test
    void ordersThePoliciesFromNoneToAgent() {
        assertThat(AiPolicy.values()).containsExactly(
                AiPolicy.NONE, AiPolicy.SOCRATIC_TUTOR, AiPolicy.ASSISTED, AiPolicy.AGENT);
        assertThat(AiPolicy.parseOrNone(" agent ")).isEqualTo(AiPolicy.AGENT);
    }
}
