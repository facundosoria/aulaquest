package ar.edu.utn.frc.tup.p4.assessment.session.domain;

import ar.edu.utn.frc.tup.p4.dtos.AttemptCreateRequest;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class AiPolicyTest {

    @Test
    void theDeclarationOrderIsThePolicyOrder() {
        assertThat(AiPolicy.values()).containsExactly(AiPolicy.NONE, AiPolicy.SOCRATIC_TUTOR, AiPolicy.ASSISTED,
                AiPolicy.AGENT);
        assertThat(AiPolicy.AGENT.atLeast(AiPolicy.ASSISTED)).isTrue();
        assertThat(AiPolicy.ASSISTED.atLeast(AiPolicy.ASSISTED)).isTrue();
        assertThat(AiPolicy.SOCRATIC_TUTOR.atLeast(AiPolicy.ASSISTED)).isFalse();
        assertThat(AiPolicy.NONE.atLeast(AiPolicy.SOCRATIC_TUTOR)).isFalse();
    }

    @Test
    void aCeilingLowersThePolicyAndNeverRaisesIt() {
        assertThat(AiPolicy.AGENT.cappedAt(AiPolicy.SOCRATIC_TUTOR)).isEqualTo(AiPolicy.SOCRATIC_TUTOR);
        assertThat(AiPolicy.SOCRATIC_TUTOR.cappedAt(AiPolicy.AGENT)).isEqualTo(AiPolicy.SOCRATIC_TUTOR);
        assertThat(AiPolicy.ASSISTED.cappedAt(AiPolicy.NONE)).isEqualTo(AiPolicy.NONE);
    }

    @ParameterizedTest
    @CsvSource({"NONE,NONE", "SOCRATIC_TUTOR,SOCRATIC_TUTOR", "assisted,ASSISTED", " AGENT ,AGENT"})
    void parsesTheFourKnownValues(String raw, AiPolicy expected) {
        assertThat(AiPolicy.parse(raw)).contains(expected);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "  ", "SUPERVISOR", "FULL", "agent_level"})
    void anAbsentOrUnknownValueDoesNotParse(String raw) {
        assertThat(AiPolicy.parse(raw)).isEmpty();
    }

    @ParameterizedTest
    @CsvSource(value = {
        "ASSISTED,true,ASSISTED", "AGENT,true,AGENT", "SOCRATIC_TUTOR,true,SOCRATIC_TUTOR", "NONE,true,NONE",
        "AGENT,false,NONE", "ASSISTED,false,NONE",
        "NULL,true,SOCRATIC_TUTOR", "NULL,false,NONE",
        "SUPERVISOR,true,NONE", "'',true,NONE"}, nullValues = "NULL")
    void theEffectivePolicyFollowsContract04(String raw, boolean llmAllowed, AiPolicy expected) {
        assertThat(AiPolicy.effective(raw, llmAllowed)).isEqualTo(expected);
    }

    @Test
    void theRequestAppliesTheSameRule() {
        AttemptCreateRequest request = AttemptCreateRequest.builder().llmAllowed(true).aiPolicy("ASSISTED")
                .attemptMode("ASSESSMENT").build();

        assertThat(request.effectiveAiPolicy()).isEqualTo("ASSISTED");
        assertThat(request.effectiveAttemptMode()).isEqualTo("ASSESSMENT");
        assertThat(AttemptCreateRequest.builder().build().effectiveAiPolicy()).isEqualTo("NONE");
        assertThat(AttemptCreateRequest.builder().llmAllowed(true).build().effectiveAiPolicy())
                .isEqualTo("SOCRATIC_TUTOR");
        assertThat(AttemptCreateRequest.builder().attemptMode("weird").build().effectiveAttemptMode())
                .isEqualTo("ASSESSMENT");
        assertThat(AttemptCreateRequest.builder().build().effectiveAttemptMode()).isEqualTo("PRACTICE");
    }

    @Test
    void anAttemptReadsItsSnapshotAndCapsItWhenTheLlmIsNotAllowed() {
        assertThat(AiPolicy.fromAttempt(AttemptEntity.builder().llmAllowed(true).aiPolicy("AGENT").build()))
                .isEqualTo(AiPolicy.AGENT);
        assertThat(AiPolicy.fromAttempt(AttemptEntity.builder().llmAllowed(false).aiPolicy("AGENT").build()))
                .isEqualTo(AiPolicy.NONE);
        assertThat(AiPolicy.fromAttempt(AttemptEntity.builder().llmAllowed(true).build()))
                .isEqualTo(AiPolicy.SOCRATIC_TUTOR);
        assertThat(AiPolicy.fromAttempt(AttemptEntity.builder().llmAllowed(true).aiPolicy("unknown").build()))
                .isEqualTo(AiPolicy.NONE);
        assertThat(AiPolicy.fromAttempt(null)).isEqualTo(AiPolicy.NONE);
        assertThat(AiPolicy.of(AttemptEntity.builder().llmAllowed(true).aiPolicy("ASSISTED").build()))
                .isEqualTo("ASSISTED");
    }

    @Test
    void anAbsentAttemptModeIsPracticeAndAnUnknownOneFailsClosedToAssessment() {
        assertThat(AttemptMode.of(null)).isEqualTo(AttemptMode.PRACTICE);
        assertThat(AttemptMode.of(" ")).isEqualTo(AttemptMode.PRACTICE);
        assertThat(AttemptMode.of("exam")).isEqualTo(AttemptMode.ASSESSMENT);
        assertThat(AttemptMode.of("practise")).isEqualTo(AttemptMode.ASSESSMENT);
        assertThat(AttemptMode.of(" practice ")).isEqualTo(AttemptMode.PRACTICE);
        assertThat(AttemptMode.of("assessment")).isEqualTo(AttemptMode.ASSESSMENT);
    }
}
