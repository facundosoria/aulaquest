package ar.edu.utn.frc.tup.p4.attempts.service;

import jakarta.persistence.EntityManager;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.UUID;
import javax.sql.DataSource;
import org.springframework.stereotype.Component;

/**
 * PostgreSQL transaction-scoped advisory lock serializing streak evaluations
 * for a student in a course cohort.
 */
@Component
public class StreakScopeLock {

    /** PostgreSQL transaction-scoped advisory lock query. */
    private static final String LOCK_SQL = "SELECT 1 FROM pg_advisory_xact_lock(?1)";

    /** Persistence context of the current transaction. */
    private final EntityManager entityManager;

    /** Whether PostgreSQL advisory locks exist on the database. */
    private final boolean postgres;

    /**
     * Creates the lock resolver.
     *
     * @param manager persistence context
     * @param source application data source
     */
    public StreakScopeLock(EntityManager manager, DataSource source) {
        this.entityManager = manager;
        try (Connection connection = source.getConnection()) {
            this.postgres = "PostgreSQL".equalsIgnoreCase(connection.getMetaData().getDatabaseProductName());
        } catch (SQLException exception) {
            throw new IllegalStateException("Cannot resolve the database product", exception);
        }
    }

    /**
     * Acquires the transaction advisory lock for the student in the cohort.
     *
     * @param courseCohortId course cohort identifier
     * @param studentId student identifier
     */
    public void lock(UUID courseCohortId, UUID studentId) {
        if (!postgres) {
            return;
        }
        String scope = "streak:" + courseCohortId + ":" + studentId;
        long key = UUID.nameUUIDFromBytes(scope.getBytes(StandardCharsets.UTF_8)).getMostSignificantBits();
        entityManager.createNativeQuery(LOCK_SQL).setParameter(1, key).getSingleResult();
    }
}
