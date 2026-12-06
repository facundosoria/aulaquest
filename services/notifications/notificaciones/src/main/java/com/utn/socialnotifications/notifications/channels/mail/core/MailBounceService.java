package com.utn.socialnotifications.notifications.channels.mail.core;

import com.utn.socialnotifications.notifications.channels.mail.dto.BounceReport;
import com.utn.socialnotifications.notifications.channels.mail.entities.MailLog;
import com.utn.socialnotifications.notifications.channels.mail.entities.MailStatus;
import com.utn.socialnotifications.notifications.channels.mail.repositories.MailLogRepository;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

@Service
public class MailBounceService {

    private static final Logger LOGGER = LoggerFactory.getLogger(MailBounceService.class);

    private final MailLogRepository repository;
    private final MailOutcomeRecorder outcomeRecorder;

    public MailBounceService(final MailLogRepository mailLogRepository, final MailOutcomeRecorder recorder) {
        this.repository = mailLogRepository;
        this.outcomeRecorder = recorder;
    }

    public BounceResult record(final BounceReport report) {
        Optional<MailLog> match = locate(report);
        if (match.isEmpty()) {
            LOGGER.warn("Unmatched mail bounce");
            return BounceResult.UNMATCHED;
        }
        MailLog log = match.get();
        if (!log.markBounced(report.kind(), report.reason(), Instant.now())) {
            LOGGER.warn("Ignored mail bounce for event {} in status {}", log.getEventId(), log.getStatus());
            return BounceResult.IGNORED;
        }
        outcomeRecorder.save(log);
        return BounceResult.RECORDED;
    }

    private Optional<MailLog> locate(final BounceReport report) {
        if (report.eventId() != null) {
            return repository.findByEventId(report.eventId());
        }
        if (report.correlationId() != null && !report.correlationId().isBlank()) {
            return repository.findFirstByCorrelationIdOrderByCreatedAtDesc(report.correlationId());
        }
        if (report.recipient() == null || report.recipient().isBlank()) {
            return Optional.empty();
        }
        List<MailLog> sent = repository.findByRecipientAndStatus(report.recipient(), MailStatus.SENT);
        if (sent.size() == 1) {
            return Optional.of(sent.get(0));
        }
        return Optional.empty();
    }

    public enum BounceResult {
        RECORDED,
        UNMATCHED,
        IGNORED
    }
}
