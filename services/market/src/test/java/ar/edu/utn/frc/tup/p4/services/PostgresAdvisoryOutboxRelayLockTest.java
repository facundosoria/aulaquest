package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.services.impl.PostgresAdvisoryOutboxRelayLock;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Task #14249: the protocol of the PostgreSQL advisory lock of the relay, on mocked JDBC. The real lock is exercised by
 * {@code PostgresAdvisoryOutboxRelayLockPostgresTest}, which needs Docker.
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("Task #14249: PostgresAdvisoryOutboxRelayLock")
class PostgresAdvisoryOutboxRelayLockTest {

    private static final String TRY_LOCK = "select pg_try_advisory_lock(?)";
    private static final String UNLOCK = "select pg_advisory_unlock(?)";

    @Mock
    private DataSource dataSource;

    @Mock
    private Connection connection;

    @Mock
    private PreparedStatement tryLock;

    @Mock
    private ResultSet tryLockResult;

    @Mock
    private PreparedStatement unlock;

    @Mock
    private ResultSet unlockResult;

    private PostgresAdvisoryOutboxRelayLock lock;

    private final AtomicInteger runs = new AtomicInteger();

    @BeforeEach
    void setUp() throws SQLException {
        lock = new PostgresAdvisoryOutboxRelayLock(dataSource);
        when(dataSource.getConnection()).thenReturn(connection);
        when(connection.prepareStatement(TRY_LOCK)).thenReturn(tryLock);
        when(tryLock.executeQuery()).thenReturn(tryLockResult);
        when(tryLockResult.next()).thenReturn(true);
    }

    private void lockIs(boolean taken) throws SQLException {
        when(tryLockResult.getBoolean(1)).thenReturn(taken);
    }

    private void unlockReturns(boolean released) throws SQLException {
        when(connection.prepareStatement(UNLOCK)).thenReturn(unlock);
        when(unlock.executeQuery()).thenReturn(unlockResult);
        when(unlockResult.next()).thenReturn(true);
        when(unlockResult.getBoolean(1)).thenReturn(released);
    }

    @Test
    @DisplayName("lock taken: runs once, unlocks with the same key, then closes the connection")
    void taken_should_runUnlockAndClose() throws SQLException {
        lockIs(true);
        unlockReturns(true);

        boolean ran = lock.runExclusively(runs::incrementAndGet);

        assertThat(ran).isTrue();
        assertThat(runs.get()).isEqualTo(1);
        InOrder order = inOrder(tryLock, unlock, connection);
        order.verify(tryLock).setLong(1, PostgresAdvisoryOutboxRelayLock.RELAY_LOCK_KEY);
        order.verify(unlock).setLong(1, PostgresAdvisoryOutboxRelayLock.RELAY_LOCK_KEY);
        order.verify(connection).close();
        verify(connection, never()).abort(any());
    }

    @Test
    @DisplayName("lock held by another instance: does not run, never unlocks, closes the connection")
    void missed_should_notRun() throws SQLException {
        lockIs(false);

        boolean ran = lock.runExclusively(runs::incrementAndGet);

        assertThat(ran).isFalse();
        assertThat(runs.get()).isZero();
        verify(connection, never()).prepareStatement(UNLOCK);
        verify(connection).close();
    }

    @Test
    @DisplayName("the run throws: the lock is still released and the failure propagates")
    void throwingRun_should_stillUnlock() throws SQLException {
        lockIs(true);
        unlockReturns(true);

        assertThatThrownBy(() -> lock.runExclusively(() -> {
            throw new IllegalStateException("database down");
        })).isInstanceOf(IllegalStateException.class).hasMessage("database down");

        verify(unlock).executeQuery();
        verify(connection).close();
    }

    @Test
    @DisplayName("unlock returns false: the connection is aborted then closed so the pool evicts it")
    void unlockReturningFalse_should_abortTheConnection() throws SQLException {
        lockIs(true);
        unlockReturns(false);

        lock.runExclusively(runs::incrementAndGet);

        InOrder order = inOrder(connection);
        order.verify(connection).abort(any());
        order.verify(connection).close();
    }

    @Test
    @DisplayName("unlock throws: the connection is aborted then closed so the pool evicts it")
    void unlockThrowing_should_abortTheConnection() throws SQLException {
        lockIs(true);
        when(connection.prepareStatement(UNLOCK)).thenThrow(new SQLException("connection broken"));

        lock.runExclusively(runs::incrementAndGet);

        assertThat(runs.get()).isEqualTo(1);
        InOrder order = inOrder(connection);
        order.verify(connection).abort(any());
        order.verify(connection).close();
    }
}
