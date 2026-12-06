package ar.edu.utn.frc.tup.p4.assessment.session.application;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentAccessDeniedException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.PairingCodeIssueConflictException;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.PairingCodeStore;

import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PairingCodeServiceRetryTest {

    private static final IssuedPairingCode ISSUED = new IssuedPairingCode("ABCD-2345",
            Instant.parse("2026-10-03T12:05:00Z"), "tpi-assessment://pair?code=ABCD-2345");

    private final PairingCodeIssuer issuer = mock(PairingCodeIssuer.class);

    private final PairingCodeService service = new PairingCodeService(issuer, mock(PairingCodeStore.class),
            Clock.fixed(Instant.parse("2026-10-03T12:00:00Z"), ZoneOffset.UTC), mock(SessionMetrics.class));

    @Test
    void triesAgainWhenAUniqueValueCollidedWithAnotherRequest() {
        when(issuer.issueOnce("attempt", "student"))
                .thenThrow(new DataIntegrityViolationException("collision"))
                .thenReturn(ISSUED);

        assertThat(service.issue("attempt", "student")).isEqualTo(ISSUED);
        verify(issuer, times(2)).issueOnce("attempt", "student");
    }

    @Test
    void answersAConflictInsteadOfAnUnhandledErrorWhenItKeepsColliding() {
        when(issuer.issueOnce("attempt", "student")).thenThrow(new DataIntegrityViolationException("collision"));

        assertThatThrownBy(() -> service.issue("attempt", "student"))
                .isInstanceOf(PairingCodeIssueConflictException.class);
        verify(issuer, times(3)).issueOnce("attempt", "student");
    }

    @Test
    void doesNotRetryABusinessRefusal() {
        when(issuer.issueOnce("attempt", "student")).thenThrow(new AssessmentAccessDeniedException());

        assertThatThrownBy(() -> service.issue("attempt", "student"))
                .isInstanceOf(AssessmentAccessDeniedException.class);
        verify(issuer, times(1)).issueOnce("attempt", "student");
    }
}
