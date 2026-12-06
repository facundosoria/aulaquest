package ar.edu.utn.frc.tup.p4.assessment.review.application;

import ar.edu.utn.frc.tup.p4.assessment.review.domain.exception.ReviewTokenInvalidException;
import ar.edu.utn.frc.tup.p4.assessment.review.infrastructure.ReviewSessionEntity;
import ar.edu.utn.frc.tup.p4.assessment.review.infrastructure.ReviewSessionStore;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Tokens are opaque, stored as a digest and bound to one session and one attempt. */
class ReviewTokenServiceTest {

    private static final UUID REVIEW = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final String ATTEMPT = "attempt-1";
    private static final String TEACHER = "professor-1";

    private ReviewSessionStore store;
    private ReviewTokenService service;

    @BeforeEach
    void setUp() {
        store = mock(ReviewSessionStore.class);
        service = new ReviewTokenService(store);
    }

    @Test
    void issuesAnOpaqueTokenAndStoresOnlyItsDigest() {
        ReviewTokenService.IssuedToken first = service.issue();
        ReviewTokenService.IssuedToken second = service.issue();

        assertThat(first.value()).hasSizeGreaterThanOrEqualTo(40);
        assertThat(first.digest()).hasSize(64);
        assertThat(first.value()).isNotEqualTo(second.value());
        assertThat(first.digest()).isNotEqualTo(second.digest());
        assertThat(service.digest(first.value())).isEqualTo(first.digest());
    }

    @Test
    void acceptsATokenOfTheSessionItNames() {
        ReviewSessionEntity session = session(ATTEMPT);
        when(store.findByTokenHash(anyString())).thenReturn(Optional.of(session));
        when(store.requireLiveToken(session)).thenReturn(session);

        assertThat(service.authenticateForSession("Bearer token", REVIEW)).isSameAs(session);
        assertThat(service.authenticateForAttempt("Bearer token", ATTEMPT)).isSameAs(session);
    }

    @Test
    void refusesATokenOfAnotherSessionOrAttempt() {
        ReviewSessionEntity session = session(ATTEMPT);
        when(store.findByTokenHash(anyString())).thenReturn(Optional.of(session));
        when(store.requireLiveToken(session)).thenReturn(session);

        assertThatThrownBy(() -> service.authenticateForSession("Bearer token", UUID.randomUUID()))
                .isInstanceOf(ReviewTokenInvalidException.class);
        assertThatThrownBy(() -> service.authenticateForAttempt("Bearer token", "attempt-2"))
                .isInstanceOf(ReviewTokenInvalidException.class);
    }

    @Test
    void refusesAMissingOrUnknownToken() {
        assertThatThrownBy(() -> service.authenticateForAttempt(null, ATTEMPT))
                .isInstanceOf(ReviewTokenInvalidException.class);
        assertThatThrownBy(() -> service.authenticateForAttempt("Basic abc", ATTEMPT))
                .isInstanceOf(ReviewTokenInvalidException.class);
        when(store.findByTokenHash(anyString())).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.authenticateForAttempt("Bearer token", ATTEMPT))
                .isInstanceOf(ReviewTokenInvalidException.class);
    }

    @Test
    void refusesAnExpiredToken() {
        ReviewSessionEntity session = session(ATTEMPT);
        when(store.findByTokenHash(anyString())).thenReturn(Optional.of(session));
        when(store.requireLiveToken(session)).thenThrow(new ReviewTokenInvalidException());

        assertThatThrownBy(() -> service.authenticateForAttempt("Bearer token", ATTEMPT))
                .isInstanceOf(ReviewTokenInvalidException.class);
    }

    private static ReviewSessionEntity session(String attemptId) {
        return ReviewSessionEntity.builder()
                .id(REVIEW)
                .attemptId(attemptId)
                .teacherId(TEACHER)
                .tokenExpiresAt(Instant.parse("2099-01-01T00:00:00Z"))
                .build();
    }
}
