package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.services.OutboxRelayClusterLock;
import ar.edu.utn.frc.tup.p4.services.impl.PostgresAdvisoryOutboxRelayLock;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.SQLException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Task #14249: the relay lock is chosen once at startup from the database product.
 */
@DisplayName("Task #14249: OutboxRelayLockConfig")
class OutboxRelayLockConfigTest {

    private final OutboxRelayLockConfig config = new OutboxRelayLockConfig();

    private static DataSource dataSourceOf(String productName) throws SQLException {
        DataSource dataSource = mock(DataSource.class);
        Connection connection = mock(Connection.class);
        DatabaseMetaData metaData = mock(DatabaseMetaData.class);
        when(dataSource.getConnection()).thenReturn(connection);
        when(connection.getMetaData()).thenReturn(metaData);
        when(metaData.getDatabaseProductName()).thenReturn(productName);
        return dataSource;
    }

    @Test
    @DisplayName("PostgreSQL gets the advisory lock")
    void postgres_should_getTheAdvisoryLock() throws SQLException {
        OutboxRelayClusterLock lock = config.outboxRelayClusterLock(dataSourceOf("PostgreSQL"));

        assertThat(lock).isInstanceOf(PostgresAdvisoryOutboxRelayLock.class);
    }

    @Test
    @DisplayName("H2 gets the pass-through")
    void h2_should_getThePassThrough() throws SQLException {
        OutboxRelayClusterLock lock = config.outboxRelayClusterLock(dataSourceOf("H2"));

        assertThat(lock).isSameAs(OutboxRelayClusterLock.PASS_THROUGH);
    }

    @Test
    @DisplayName("an unreachable database at startup falls back to the pass-through instead of failing")
    void unreachableDatabase_should_fallBackToThePassThrough() throws SQLException {
        DataSource dataSource = mock(DataSource.class);
        when(dataSource.getConnection()).thenThrow(new SQLException("database down"));

        OutboxRelayClusterLock lock = config.outboxRelayClusterLock(dataSource);

        assertThat(lock).isSameAs(OutboxRelayClusterLock.PASS_THROUGH);
    }
}
