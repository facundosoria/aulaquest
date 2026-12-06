package ar.edu.utn.frc.tup.p4.assessment.review.application;

import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.PairingCodeHasher;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** The ticket binds a review code to the teacher and the attempt, and it is short lived. */
class ReviewTicketServiceTest {

    private static final String ATTEMPT = "attempt-1";
    private static final String TEACHER = "professor-1";
    private static final String CODE_HASH = "hash";

    private PairingCodeHasher signer;
    private ReviewTicketService service;
    private Instant now;

    @BeforeEach
    void setUp() {
        now = Instant.parse("2026-11-19T12:00:00Z");
        signer = mock(PairingCodeHasher.class);
        when(signer.hash(anyString())).thenAnswer(call -> "sig:" + call.getArgument(0, String.class));
        service = new ReviewTicketService(signer, Clock.fixed(now, ZoneOffset.UTC), Duration.ofMinutes(15));
    }

    @Test
    void aTicketMatchesItsOwnAttemptTeacherAndCode() {
        String ticket = service.issue(ATTEMPT, TEACHER, CODE_HASH);

        assertThat(service.matches(ticket, ATTEMPT, TEACHER, CODE_HASH)).isTrue();
    }

    @Test
    void aTicketDoesNotMatchAnotherAttemptTeacherOrCode() {
        String ticket = service.issue(ATTEMPT, TEACHER, CODE_HASH);

        assertThat(service.matches(ticket, "other-attempt", TEACHER, CODE_HASH)).isFalse();
        assertThat(service.matches(ticket, ATTEMPT, "other-teacher", CODE_HASH)).isFalse();
        assertThat(service.matches(ticket, ATTEMPT, TEACHER, "other-hash")).isFalse();
    }

    @Test
    void aTicketExpires() {
        String ticket = service.issue(ATTEMPT, TEACHER, CODE_HASH);
        ReviewTicketService later = new ReviewTicketService(signer,
                Clock.fixed(now.plus(Duration.ofMinutes(16)), ZoneOffset.UTC), Duration.ofMinutes(15));

        assertThat(later.matches(ticket, ATTEMPT, TEACHER, CODE_HASH)).isFalse();
    }

    @Test
    void aTamperedTicketIsRefused() {
        String ticket = service.issue(ATTEMPT, TEACHER, CODE_HASH);
        String tampered = ticket.substring(0, ticket.length() - 1) + (ticket.endsWith("0") ? "1" : "0");

        assertThat(service.matches(tampered, ATTEMPT, TEACHER, CODE_HASH)).isFalse();
    }

    @Test
    void aMissingOrMalformedTicketIsRefused() {
        assertThat(service.matches(null, ATTEMPT, TEACHER, CODE_HASH)).isFalse();
        assertThat(service.matches("  ", ATTEMPT, TEACHER, CODE_HASH)).isFalse();
        assertThat(service.matches("no-dot", ATTEMPT, TEACHER, CODE_HASH)).isFalse();
        assertThat(service.matches("***.sig", ATTEMPT, TEACHER, CODE_HASH)).isFalse();
        assertThat(service.matches(".sig", ATTEMPT, TEACHER, CODE_HASH)).isFalse();
    }
}
