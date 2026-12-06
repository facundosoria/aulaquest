package ar.edu.utn.frc.tup.p4.assessment.session.application;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionEndReason;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionScope;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentAccessDeniedException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.InvalidExchangeRequestException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.SessionExpiredException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.SessionRevokedException;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentSessionEntity;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.SessionStore;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Only the device of the current session may submit (S3-HU16, gap G1). */
class SubmitSignatureVerifierTest {

    private static final String ATTEMPT = "attempt-1";
    private static final String SIGNED_AT = "2026-10-16T12:00:00Z";
    private static final UUID CURRENT = UUID.randomUUID();
    private static final SessionPrincipal PRINCIPAL = new SessionPrincipal(CURRENT, ATTEMPT, "student-1", "key-id",
            "spki", Set.of(SessionScope.SUBMIT));

    private final DeviceSignedRequestVerifier signatures = mock(DeviceSignedRequestVerifier.class);
    private final SessionStore sessions = mock(SessionStore.class);
    private final SubmitSignatureVerifier verifier = new SubmitSignatureVerifier(signatures, sessions);

    @Test
    @DisplayName("The current session's device signs with the submit prefix and its own key")
    void verifiesTheCurrentSessionWithItsKey() {
        verifier.verify(PRINCIPAL, CURRENT.toString(), SIGNED_AT, "sig");

        verify(signatures).verifyFresh(CURRENT, "spki", SIGNED_AT, "sig",
                SubmitSignatureVerifier.SUBMIT_SIGNED_PREFIX);
    }

    @Test
    @DisplayName("A replaced session is refused with the reason it was revoked")
    void refusesAReplacedSessionWithItsReason() {
        UUID replaced = UUID.randomUUID();
        AssessmentSessionEntity old = session(replaced, ATTEMPT, SessionEndReason.SUPERSEDED);
        when(sessions.findById(replaced)).thenReturn(Optional.of(old));

        assertThatThrownBy(() -> verifier.verify(PRINCIPAL, replaced.toString(), SIGNED_AT, "sig"))
                .isInstanceOfSatisfying(SessionRevokedException.class,
                        refused -> org.assertj.core.api.Assertions.assertThat(refused.getReason())
                                .isEqualTo(SessionEndReason.SUPERSEDED));
        verifyNoInteractions(signatures);
    }

    @Test
    @DisplayName("A session that ended without a revocation is refused as expired")
    void refusesAnEndedSessionAsExpired() {
        UUID ended = UUID.randomUUID();
        AssessmentSessionEntity expired = session(ended, ATTEMPT, SessionEndReason.EXPIRED);
        when(sessions.findById(ended)).thenReturn(Optional.of(expired));

        assertThatThrownBy(() -> verifier.verify(PRINCIPAL, ended.toString(), SIGNED_AT, "sig"))
                .isInstanceOf(SessionExpiredException.class);
    }

    @Test
    @DisplayName("An unknown session, or one of another attempt, is an access denial")
    void refusesUnknownOrForeignSessions() {
        UUID unknown = UUID.randomUUID();
        UUID foreign = UUID.randomUUID();
        AssessmentSessionEntity ofAnotherAttempt = session(foreign, "attempt-2", SessionEndReason.SUPERSEDED);
        when(sessions.findById(unknown)).thenReturn(Optional.empty());
        when(sessions.findById(foreign)).thenReturn(Optional.of(ofAnotherAttempt));

        assertThatThrownBy(() -> verifier.verify(PRINCIPAL, unknown.toString(), SIGNED_AT, "sig"))
                .isInstanceOf(AssessmentAccessDeniedException.class);
        assertThatThrownBy(() -> verifier.verify(PRINCIPAL, foreign.toString(), SIGNED_AT, "sig"))
                .isInstanceOf(AssessmentAccessDeniedException.class);
    }

    @Test
    @DisplayName("A missing or malformed session id is a validation error, before any lookup")
    void validatesTheSessionId() {
        assertThatThrownBy(() -> verifier.verify(PRINCIPAL, null, SIGNED_AT, "sig"))
                .isInstanceOf(InvalidExchangeRequestException.class);
        assertThatThrownBy(() -> verifier.verify(PRINCIPAL, " ", SIGNED_AT, "sig"))
                .isInstanceOf(InvalidExchangeRequestException.class);
        assertThatThrownBy(() -> verifier.verify(PRINCIPAL, "not-a-uuid", SIGNED_AT, "sig"))
                .isInstanceOf(InvalidExchangeRequestException.class);
        verifyNoInteractions(sessions, signatures);
    }

    private static AssessmentSessionEntity session(UUID id, String attemptId, SessionEndReason reason) {
        AssessmentSessionEntity session = mock(AssessmentSessionEntity.class);
        when(session.getId()).thenReturn(id);
        when(session.getAttemptId()).thenReturn(attemptId);
        when(session.getEndReason()).thenReturn(reason);
        return session;
    }
}
