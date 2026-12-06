package com.utn.socialnotifications.chat.retention.repository;

import com.utn.socialnotifications.chat.retention.model.ChannelRetention;
import com.utn.socialnotifications.chat.retention.model.RetentionStatus;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

/**
 * Spring Data JPA repository for {@link ChannelRetention} lifecycle records (HU 5/2 - T01, T05).
 */
@Repository
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidDuplicateLiterals"})
public interface ChannelRetentionRepository extends JpaRepository<ChannelRetention, UUID> {

    /**
     * Finds channels currently in a given retention status.
     *
     * @param status lifecycle status.
     * @return matching channel retention records.
     */
    List<ChannelRetention> findByRetentionStatus(RetentionStatus status);

    /**
     * Finds channels in a given status that expire on or before the given threshold timestamp.
     *
     * @param status lifecycle status.
     * @param threshold maximum expiration timestamp.
     * @return matching channel retention records.
     */
    List<ChannelRetention> findByRetentionStatusAndRetentionExpiresAtLessThanEqual(RetentionStatus status,
                                                                                  Instant threshold);

    /**
     * Finds all channel retention records bound to a given course.
     *
     * @param courseId course identifier.
     * @return matching channel retention records.
     */
    List<ChannelRetention> findByCourseId(UUID courseId);

    /**
     * Finds channels due for expiration, ordered by expiration timestamp (HU 5/2 - T05).
     *
     * @param status lifecycle status.
     * @param now current cutoff instant.
     * @param pageable page limit.
     * @return channels due for expiration.
     */
    @Query("""
            SELECT r FROM ChannelRetention r
            WHERE r.retentionStatus = :status AND r.retentionExpiresAt <= :now
            ORDER BY r.retentionExpiresAt ASC
            """)
    List<ChannelRetention> findDueForExpiration(@Param("status") RetentionStatus status,
                                                @Param("now") Instant now,
                                                Pageable pageable);

    /**
     * Finds channels due for pre-expiration warning, ordered by expiration timestamp (HU 5/2 - T05).
     *
     * <p>Identifies channels within the warning window:
     * {@code retention_expires_at - warningWindow <= now < retention_expires_at},
     * equivalent to index range {@code retention_expires_at > now AND retention_expires_at <= warningThreshold}
     * where {@code warningThreshold = now + warningWindow}.</p>
     *
     * @param status lifecycle status.
     * @param now current cutoff instant.
     * @param warningThreshold maximum expiration instant within warning window (now + warningWindow).
     * @param pageable page limit.
     * @return channels due for warning.
     */
    @Query("""
            SELECT r FROM ChannelRetention r
            WHERE r.retentionStatus = :status AND r.warningSent = false
              AND r.retentionExpiresAt > :now AND r.retentionExpiresAt <= :warningThreshold
            ORDER BY r.retentionExpiresAt ASC
            """)
    List<ChannelRetention> findDueForWarning(@Param("status") RetentionStatus status,
                                            @Param("now") Instant now,
                                            @Param("warningThreshold") Instant warningThreshold,
                                            Pageable pageable);

    /**
     * Claims rows due for expiration locking them against other replicas (HU 5/2 - T05).
     *
     * @param now current cutoff instant.
     * @param batch maximum batch size.
     * @return locked channels due for expiration.
     */
    @Query(value = """
            SELECT * FROM chat_channel_retention
            WHERE retention_status = 'VIGENTE' AND retention_expires_at <= :now
            ORDER BY retention_expires_at ASC
            LIMIT :batch
            FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    List<ChannelRetention> claimExpired(@Param("now") Instant now, @Param("batch") int batch);

    /**
     * Lists the organizations that own channels still waiting for a pre-expiration warning.
     *
     * <p>The warning window is a per-organization parameter, so the warning sweep iterates the
     * organizations explicitly instead of applying one window to every row.</p>
     *
     * @return organization identifiers, without duplicates.
     */
    @Query("""
            SELECT DISTINCT c.organizationId FROM ChannelRetention r, ChatChannel c
            WHERE c.id = r.channelId AND r.warningSent = false
              AND r.retentionStatus = com.utn.socialnotifications.chat.retention.model.RetentionStatus.VIGENTE
            """)
    List<UUID> findOrganizationsAwaitingWarning();

    /**
     * Claims rows of one organization due for warning, locking them against other replicas (HU 5/2 - T05).
     *
     * <p>Matches channels in the warning window: {@code retention_expires_at - warningWindow <= now < retention_expires_at}.</p>
     *
     * @param organizationId organization that owns the channels.
     * @param now current cutoff instant.
     * @param warningThreshold maximum expiration instant within warning window (now + warningWindow).
     * @param batch maximum batch size.
     * @return locked channels due for warning.
     */
    @Query(value = """
            SELECT r.* FROM chat_channel_retention r
            JOIN chat_channel c ON c.id = r.channel_id
            WHERE c.organization_id = :organizationId
              AND r.retention_status = 'VIGENTE' AND r.warning_sent = false
              AND r.retention_expires_at > :now AND r.retention_expires_at <= :warningThreshold
            ORDER BY r.retention_expires_at ASC
            LIMIT :batch
            FOR UPDATE OF r SKIP LOCKED
            """, nativeQuery = true)
    List<ChannelRetention> claimDueForWarning(@Param("organizationId") UUID organizationId,
                                             @Param("now") Instant now,
                                             @Param("warningThreshold") Instant warningThreshold,
                                             @Param("batch") int batch);
}
