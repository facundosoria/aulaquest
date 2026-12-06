package com.utn.socialnotifications.notifications.channels.mail.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.notifications.channels.mail.dto.BounceReport;
import com.utn.socialnotifications.notifications.channels.mail.entities.BounceKind;
import com.utn.socialnotifications.notifications.channels.mail.entities.MailLog;
import com.utn.socialnotifications.notifications.channels.mail.entities.MailStatus;
import com.utn.socialnotifications.notifications.channels.mail.repositories.MailLogRepository;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

class MailBounceServiceTest {

    private final MailLogRepository repository = Mockito.mock(MailLogRepository.class);
    private final MailOutcomeRecorder recorder = Mockito.mock(MailOutcomeRecorder.class);
    private final MailBounceService service = new MailBounceService(repository, recorder);

    @Test
    void hardBounceAfterSentPublishesBounced() {
        UUID eventId = UUID.randomUUID();
        MailLog log = sent(eventId);
        when(repository.findByEventId(eventId)).thenReturn(Optional.of(log));

        MailBounceService.BounceResult result = service.record(
                new BounceReport(eventId, null, null, BounceKind.HARD, "550 user unknown"));

        assertEquals(MailBounceService.BounceResult.RECORDED, result);
        assertEquals(MailStatus.BOUNCED, log.getStatus());
        assertEquals(BounceKind.HARD, log.getBounceKind());
        verify(recorder).save(log);
    }

    @Test
    void softBounceIsDistinguishable() {
        UUID eventId = UUID.randomUUID();
        MailLog log = sent(eventId);
        when(repository.findByEventId(eventId)).thenReturn(Optional.of(log));

        service.record(new BounceReport(eventId, null, null, BounceKind.SOFT, "452 mailbox full"));

        assertEquals(BounceKind.SOFT, log.getBounceKind());
        assertEquals("452 mailbox full", log.getBounceReason());
    }

    @Test
    void unmatchedBounceIsLoggedAndDoesNotPublish() {
        when(repository.findByEventId(any(UUID.class))).thenReturn(Optional.empty());

        MailBounceService.BounceResult result = service.record(
                new BounceReport(UUID.randomUUID(), null, null, BounceKind.HARD, "550"));

        assertEquals(MailBounceService.BounceResult.UNMATCHED, result);
        verify(recorder, never()).save(any(MailLog.class));
    }

    @Test
    void lateBounceUpdatesASentRowMatchedByCorrelation() {
        MailLog log = sent(UUID.randomUUID());
        when(repository.findFirstByCorrelationIdOrderByCreatedAtDesc("roster-1")).thenReturn(Optional.of(log));

        MailBounceService.BounceResult result = service.record(
                new BounceReport(null, "roster-1", null, BounceKind.HARD, "550"));

        assertEquals(MailBounceService.BounceResult.RECORDED, result);
        assertEquals(MailStatus.BOUNCED, log.getStatus());
    }

    @Test
    void ambiguousRecipientDoesNotGuess() {
        when(repository.findByRecipientAndStatus("a@b.com", MailStatus.SENT))
                .thenReturn(List.of(sent(UUID.randomUUID()), sent(UUID.randomUUID())));

        MailBounceService.BounceResult result = service.record(
                new BounceReport(null, null, "a@b.com", BounceKind.SOFT, "full"));

        assertEquals(MailBounceService.BounceResult.UNMATCHED, result);
        verify(recorder, never()).save(any(MailLog.class));
    }

    private MailLog sent(final UUID eventId) {
        MailLog log = new MailLog(UUID.randomUUID(), eventId, "a@b.com", "EMAIL_2FA", "prod", Instant.now());
        log.markSent(Instant.now());
        return log;
    }
}
