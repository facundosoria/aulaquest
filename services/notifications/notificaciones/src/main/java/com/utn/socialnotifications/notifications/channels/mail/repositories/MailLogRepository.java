package com.utn.socialnotifications.notifications.channels.mail.repositories;

import com.utn.socialnotifications.notifications.channels.mail.entities.MailLog;
import com.utn.socialnotifications.notifications.channels.mail.entities.MailStatus;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

@Repository
public interface MailLogRepository extends JpaRepository<MailLog, UUID> {

    Optional<MailLog> findByEventId(UUID eventId);

    Optional<MailLog> findFirstByCorrelationIdOrderByCreatedAtDesc(String correlationId);

    List<MailLog> findByRecipientAndStatus(String recipient, MailStatus status);

    @Modifying
    @Query("delete from MailLog m where m.createdAt < :cutoff")
    int deleteOlderThan(Instant cutoff);

    long countByStatusAndCreatedAtBefore(MailStatus status, Instant cutoff);
}
