package ar.edu.utn.frc.tup.p4.assessment.evidence.application;

import ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.AiUsageFeedbackResponse;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.exceptions.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.services.CorrectionQueryService;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Solo un intento cerrado y legible por quien llama devuelve feedback. */
class AiUsageFeedbackQueryServiceTest {

    private final CorrectionQueryService attempts = mock(CorrectionQueryService.class);
    private final AiUsageProfileService profiles = mock(AiUsageProfileService.class);
    private final AiUsageFeedbackQueryService service = new AiUsageFeedbackQueryService(attempts, profiles);

    @Test
    void anOpenAttemptHasNoFeedbackAndNothingIsComputed() {
        AttemptEntity open = AttemptEntity.builder().id("a1").studentId("s1").build();
        when(attempts.authorizedAttempt("a1", "s1", true, false)).thenReturn(open);

        assertThat(service.find("a1", "s1", true)).isEmpty();
        verifyNoInteractions(profiles);
    }

    @Test
    void aClosedAttemptReturnsTheFeedback() {
        AttemptEntity closed = AttemptEntity.builder().id("a1").studentId("s1")
                .submissionDatetime(Instant.parse("2026-11-09T12:00:00Z")).build();
        when(attempts.authorizedAttempt("a1", "s1", true, false)).thenReturn(closed);
        var body = new AiUsageFeedbackResponse("a1", false, "aiu-v1", null, List.of());
        when(profiles.feedback("a1")).thenReturn(body);

        assertThat(service.find("a1", "s1", true)).containsSame(body);
    }

    @Test
    void anAttemptTheCallerCannotReadFailsAsNotFoundBeforeAnythingIsComputed() {
        when(attempts.authorizedAttempt("a1", "other", true, false)).thenThrow(new AttemptNotFoundException("a1"));

        assertThatThrownBy(() -> service.find("a1", "other", true)).isInstanceOf(AttemptNotFoundException.class);
        verifyNoInteractions(profiles);
    }
}
