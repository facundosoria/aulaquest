package com.utn.socialnotifications.notifications.channels.mail.entities;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class MailLogTest {

    private final MailLog log = new MailLog(
            UUID.randomUUID(),
            UUID.randomUUID(),
            "user@example.com",
            "EMAIL_2FA",
            "tema-01-payments",
            Instant.now());

    @Test
    void startsPendingWithZeroAttempts() {
        assertEquals(MailStatus.PENDING, log.getStatus());
        assertEquals(0, log.getAttempts());
        assertEquals("user@example.com", log.getRecipient());
        assertEquals("EMAIL_2FA", log.getTemplateId());
        assertEquals("tema-01-payments", log.getProducer());
        assertNull(log.getSentAt());
        assertNull(log.getCorrelationId());
        assertNull(log.getNotifiedStatus());
        assertTrue(log.toString().contains("EMAIL_2FA"));
    }

    @Test
    void jpaConstructorExists() {
        MailLog empty = new MailLog();

        assertNull(empty.getId());
        assertNull(empty.getEventId());
    }

    @Test
    void recordsAttempts() {
        log.recordAttempt();
        log.recordAttempt();
        assertEquals(2, log.getAttempts());
    }

    @Test
    void markRetryingSetsStatusAndReason() {
        log.markRetrying(FailureReason.RENDER_ERROR, "boom");
        assertEquals(MailStatus.RETRYING, log.getStatus());
        assertEquals(FailureReason.RENDER_ERROR, log.getFailureReason());
    }

    @Test
    void markSentClearsFailureInfo() {
        log.markRetrying(FailureReason.RENDER_ERROR, "boom");
        boolean changed = log.markSent(Instant.parse("2026-10-04T12:00:00Z"));
        assertTrue(changed);
        assertEquals(MailStatus.SENT, log.getStatus());
        assertEquals(Instant.parse("2026-10-04T12:00:00Z"), log.getSentAt());
        assertNull(log.getFailureReason());
        assertNull(log.getLastError());
    }

    @Test
    void sentOrFailedOrBouncedRowsDoNotGoBackToSent() {
        log.markSent(Instant.now());
        assertFalse(log.markSent(Instant.now()));

        MailLog failed = freshLog();
        failed.markFailed(FailureReason.RENDER_ERROR, "boom");
        assertFalse(failed.markSent(Instant.now()));

        MailLog bounced = freshLog();
        bounced.markSent(Instant.now());
        bounced.markBounced(BounceKind.HARD, "gone", Instant.now());
        assertFalse(bounced.markSent(Instant.now()));
    }

    @Test
    void markFailedSetsStatusAndReason() {
        log.markFailed(FailureReason.RECIPIENT_QUOTA, "quota exceeded");
        assertEquals(MailStatus.FAILED, log.getStatus());
        assertEquals(FailureReason.RECIPIENT_QUOTA, log.getFailureReason());
    }

    @Test
    void markFailedDoesNotDowngradeAnAlreadyFailedLog() {
        log.markFailed(FailureReason.RENDER_ERROR, "render boom");
        log.markFailed(FailureReason.TRANSPORT_TRANSIENT, "sent to DLT");
        assertEquals(FailureReason.RENDER_ERROR, log.getFailureReason());
        assertEquals(MailStatus.FAILED, log.getStatus());
    }

    @Test
    void failedOrBouncedRowsDoNotChangeFailureReason() {
        log.markSent(Instant.now());
        log.markBounced(BounceKind.HARD, "gone", Instant.now());

        assertFalse(log.markFailed(FailureReason.RENDER_ERROR, "render boom"));
        assertEquals(MailStatus.BOUNCED, log.getStatus());
    }

    @Test
    void lateHardBounceMovesSentMailToBounced() {
        log.markSent(Instant.parse("2026-10-04T12:00:00Z"));
        boolean changed = log.markBounced(BounceKind.HARD, "550 user unknown", Instant.parse("2026-10-04T13:00:00Z"));
        assertTrue(changed);
        assertEquals(MailStatus.BOUNCED, log.getStatus());
        assertEquals(BounceKind.HARD, log.getBounceKind());
        assertEquals("550 user unknown", log.getBounceReason());
        assertEquals(Instant.parse("2026-10-04T13:00:00Z"), log.getBouncedAt());
    }

    @Test
    void secondBounceDoesNotChangeTheRow() {
        log.markSent(Instant.now());
        log.markBounced(BounceKind.SOFT, "full", Instant.now());
        boolean changed = log.markBounced(BounceKind.HARD, "gone", Instant.now());
        assertFalse(changed);
        assertEquals(BounceKind.SOFT, log.getBounceKind());
    }

    @Test
    void bounceRequiresSentStatusAndKind() {
        assertFalse(log.markBounced(BounceKind.HARD, "gone", Instant.now()));
        log.markSent(Instant.now());
        assertFalse(log.markBounced(null, "gone", Instant.now()));
    }

    @Test
    void resultPublicationIsClaimedOncePerFinalStatus() {
        assertFalse(log.claimResultPublication());

        log.markSent(Instant.now());
        assertTrue(log.claimResultPublication());
        assertEquals(MailStatus.SENT, log.getNotifiedStatus());
        assertFalse(log.claimResultPublication());
    }

    @Test
    void attachCorrelationSetsTheId() {
        log.attachCorrelation("corr-1");

        assertEquals("corr-1", log.getCorrelationId());
    }

    private MailLog freshLog() {
        return new MailLog(UUID.randomUUID(), UUID.randomUUID(), "user@example.com", "EMAIL_2FA",
                "tema-01-payments", Instant.now());
    }
}
