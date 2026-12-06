package ar.edu.utn.frc.tup.p4.shared.persistence.repository;

import ar.edu.utn.frc.tup.p4.shared.persistence.entity.OutboxEventEntity;
import jakarta.persistence.EntityManager;
import java.sql.Connection;
import java.sql.SQLException;
import javax.sql.DataSource;

/**
 * Inserts closures atomically on PostgreSQL through the partial unique index
 * {@code uq_outbox_event_attempt_active}; H2 test schemas lack that index.
 */
class ClosureOutboxInsertsImpl implements ClosureOutboxInserts {

    /** Aggregate type of attempt closures. */
    private static final String ATTEMPT = "Attempt";

    /** Atomic insert that skips only the active Attempt closure uniqueness guard. */
    private static final String INSERT_SQL = """
            INSERT INTO outbox_event (id, organization_id, aggregate_type, aggregate_id, message_key,
                event_type, payload, status, created_by, created_at, attempt_count)
            VALUES (:id, :organizationId, :aggregateType, :aggregateId, :messageKey,
                :eventType, :payload, :status, :createdBy, :createdAt, :attemptCount)
            ON CONFLICT (aggregate_type, aggregate_id)
                WHERE aggregate_type = 'Attempt' AND deleted_at IS NULL DO NOTHING
            """;

    /** Active closure lookup used where the partial index does not exist. */
    private static final String ACTIVE_JPQL = """
            SELECT COUNT(e) FROM OutboxEventEntity e
            WHERE e.aggregateType = :type AND e.aggregateId = :aggregateId AND e.deletedAt IS NULL
            """;

    /** Persistence context of the current transaction. */
    private final EntityManager entityManager;

    /** Whether the database is PostgreSQL. */
    private final boolean postgres;

    /**
     * Creates the fragment.
     *
     * @param manager persistence context
     * @param source application data source, inspected once for its product
     */
    ClosureOutboxInsertsImpl(EntityManager manager, DataSource source) {
        this.entityManager = manager;
        try (Connection connection = source.getConnection()) {
            this.postgres = "PostgreSQL".equalsIgnoreCase(connection.getMetaData().getDatabaseProductName());
        } catch (SQLException exception) {
            throw new IllegalStateException("Cannot resolve the database product", exception);
        }
    }

    @Override
    public int insertClosureIfAbsent(OutboxEventEntity event) {
        entityManager.flush();
        if (postgres) {
            return entityManager.createNativeQuery(INSERT_SQL)
                    .setParameter("id", event.getId())
                    .setParameter("organizationId", event.getOrganizationId())
                    .setParameter("aggregateType", event.getAggregateType())
                    .setParameter("aggregateId", event.getAggregateId())
                    .setParameter("messageKey", event.getMessageKey())
                    .setParameter("eventType", event.getEventType())
                    .setParameter("payload", event.getPayload())
                    .setParameter("status", event.getStatus().name())
                    .setParameter("createdBy", event.getCreatedBy())
                    .setParameter("createdAt", event.getCreatedAt())
                    .setParameter("attemptCount", event.getAttemptCount())
                    .executeUpdate();
        }
        // shortcut: check-then-insert is not atomic; only H2 test schemas take this path.
        Long active = entityManager.createQuery(ACTIVE_JPQL, Long.class)
                .setParameter("type", ATTEMPT)
                .setParameter("aggregateId", event.getAggregateId())
                .getSingleResult();
        if (active > 0) {
            return 0;
        }
        entityManager.persist(event);
        entityManager.flush();
        return 1;
    }
}
