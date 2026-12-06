package ar.edu.utn.frc.tup.p4.attempts.service;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.SQLException;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;

/**
 * Unit tests for {@link StreakScopeLock} verifying advisory locking behavior across database dialects.
 */
class StreakScopeLockTest {

    @Test
    void locksWhenDatabaseIsPostgreSQL() throws SQLException {
        EntityManager em = mock(EntityManager.class);
        Query query = mock(Query.class);
        when(em.createNativeQuery(anyString())).thenReturn(query);
        when(query.setParameter(anyInt(), any())).thenReturn(query);
        when(query.getSingleResult()).thenReturn(1);

        DataSource ds = createDataSource("PostgreSQL");
        StreakScopeLock lock = new StreakScopeLock(em, ds);

        lock.lock(UUID.randomUUID(), UUID.randomUUID());

        verify(em).createNativeQuery("SELECT 1 FROM pg_advisory_xact_lock(?1)");
        verify(query).getSingleResult();
    }

    @Test
    void skipsLockWhenDatabaseIsNotPostgreSQL() throws SQLException {
        EntityManager em = mock(EntityManager.class);
        DataSource ds = createDataSource("H2");
        StreakScopeLock lock = new StreakScopeLock(em, ds);

        lock.lock(UUID.randomUUID(), UUID.randomUUID());

        verify(em, never()).createNativeQuery(anyString());
    }

    private DataSource createDataSource(String productName) throws SQLException {
        DataSource ds = mock(DataSource.class);
        Connection conn = mock(Connection.class);
        DatabaseMetaData meta = mock(DatabaseMetaData.class);
        when(ds.getConnection()).thenReturn(conn);
        when(conn.getMetaData()).thenReturn(meta);
        when(meta.getDatabaseProductName()).thenReturn(productName);
        return ds;
    }
}
