package ar.edu.utn.frc.tup.p4.shared.domain.enums;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Unit tests covering behavioral logic and enum invariants for domain enums.
 */
class DomainEnumsTest {

    @Test
    @DisplayName("ResultsVisibility.ON_CORRECTION is always visible regardless of closing instant")
    void onCorrectionAlwaysVisible() {
        ResultsVisibility visibility = ResultsVisibility.ON_CORRECTION;
        Instant now = Instant.now();

        assertThat(visibility.isVisibleAt(null, now)).isTrue();
        assertThat(visibility.isVisibleAt(now.plusSeconds(3600), now)).isTrue();
        assertThat(visibility.isVisibleAt(now.minusSeconds(3600), now)).isTrue();
    }

    @Test
    @DisplayName("ResultsVisibility.AFTER_CLOSE requires closesAt and now >= closesAt")
    void afterCloseRequiresClosingPastOrPresent() {
        ResultsVisibility visibility = ResultsVisibility.AFTER_CLOSE;
        Instant now = Instant.now();

        assertThat(visibility.isVisibleAt(null, now)).isFalse();
        assertThat(visibility.isVisibleAt(now.plusSeconds(3600), now)).isFalse();
        assertThat(visibility.isVisibleAt(now.minusSeconds(3600), now)).isTrue();
        assertThat(visibility.isVisibleAt(now, now)).isTrue();
    }

    @Test
    @DisplayName("TimeLimitAction enumerates all supported actions")
    void timeLimitActionContainsAllConstants() {
        assertThat(TimeLimitAction.valueOf("SUBMIT")).isEqualTo(TimeLimitAction.SUBMIT);
        assertThat(TimeLimitAction.valueOf("CLOSE")).isEqualTo(TimeLimitAction.CLOSE);
        assertThat(TimeLimitAction.valueOf("MARK_LATE")).isEqualTo(TimeLimitAction.MARK_LATE);
    }

    @Test
    @DisplayName("LatePolicy enumerates standard submission late policies")
    void latePolicyContainsAllConstants() {
        assertThat(LatePolicy.valueOf("ACCEPT")).isEqualTo(LatePolicy.ACCEPT);
        assertThat(LatePolicy.valueOf("ACCEPT_WITH_PENALTY")).isEqualTo(LatePolicy.ACCEPT_WITH_PENALTY);
        assertThat(LatePolicy.valueOf("REJECT")).isEqualTo(LatePolicy.REJECT);
    }

    @Test
    @DisplayName("AttemptType maps the LLM lives profile to its category")
    void attemptTypeMapsLlmProfile() {
        JsonMapper mapper = JsonMapper.builder().findAndAddModules().build();

        assertThat(mapper.readValue("\"LLM\"", AttemptType.class)).isEqualTo(AttemptType.LLM);
        assertThat(AttemptType.LLM.toChallengeCategory()).isEqualTo(ChallengeCategory.LLM);
        assertThat(AttemptType.EXAM.toChallengeCategory()).isEqualTo(ChallengeCategory.NORMAL);
    }

    @Test
    @DisplayName("AttemptType still rejects an unknown wire value")
    void attemptTypeRejectsUnknownWireValue() {
        JsonMapper mapper = JsonMapper.builder().findAndAddModules().build();

        assertThatThrownBy(() -> mapper.readValue("\"RECOVERY\"", AttemptType.class))
                .isInstanceOfAny(JacksonException.class, IllegalArgumentException.class);
    }
}
