package ar.edu.utn.frc.tup.p4.community.integration.kafka.dedup;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Objects;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Tracks processed event ids so the same event is processed only once.
 */
@Component
public class ProcessedEventRepository {

    /** Template used to query and insert processed events. */
    private final JdbcTemplate jdbcTemplate;

    /**
     * Constructor with dependency injection.
     *
     * @param pJdbcTemplate template used to query and insert processed events
     */
    public ProcessedEventRepository(final JdbcTemplate pJdbcTemplate) {
        this.jdbcTemplate = pJdbcTemplate;
    }

    /**
     * Tells whether an event was processed by this topic for this organization.
     * @param eventId id of the event
     * @param consumerId stable consumer identifier, currently its topic
     * @param organizationId organization identifier
     * @return true when the event was already processed in this scope
     */
    @Transactional(readOnly = true)
    public boolean exists(final UUID eventId, final String consumerId, final UUID organizationId) {
        Objects.requireNonNull(organizationId, "organizationId");
        final Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(1) FROM processed_events WHERE event_id = ? AND consumer_id = ? "
                        + "AND organization_id = ?",
                Integer.class,
                eventId,
                consumerId,
                organizationId);
        return count != null && count > 0;
    }

    /**
     * Marks an event processed for one organization and topic.
     * @param eventId id of the event
     * @param topic source topic and stable consumer identifier
     * @param organizationId organization identifier
     * @return true when newly inserted, false when already present
     */
    @Transactional
    public boolean markProcessed(final UUID eventId, final String topic, final UUID organizationId) {
        Objects.requireNonNull(organizationId, "organizationId");
        final int rowsAffected = jdbcTemplate.update(
                "INSERT INTO processed_events (event_id, topic, consumer_id, organization_id, processed_at) "
                        + "VALUES (?, ?, ?, ?, ?) "
                        + "ON CONFLICT (organization_id, consumer_id, event_id) DO NOTHING",
                eventId,
                topic,
                topic,
                organizationId,
                OffsetDateTime.now(ZoneOffset.UTC));
        return rowsAffected > 0;
    }
}
