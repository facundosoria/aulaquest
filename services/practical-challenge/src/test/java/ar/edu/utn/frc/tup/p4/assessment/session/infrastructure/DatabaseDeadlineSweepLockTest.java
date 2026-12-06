package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.sql.SQLException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import javax.sql.DataSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** SES-016 off PostgreSQL: a single instance, so the lock degrades to an in-process one. */
class DatabaseDeadlineSweepLockTest {

    private static DataSource h2() {
        return new DriverManagerDataSource("jdbc:h2:mem:sweep-lock;DB_CLOSE_DELAY=-1", "sa", "");
    }

    @Test
    void itRunsTheWorkOnH2() {
        AtomicInteger runs = new AtomicInteger();

        boolean ran = new DatabaseDeadlineSweepLock(h2()).runExclusive(runs::incrementAndGet);

        assertThat(ran).isTrue();
        assertThat(runs).hasValue(1);
    }

    @Test
    void aSweepInsideASweepOfTheSameInstanceIsANoOp() {
        DatabaseDeadlineSweepLock lock = new DatabaseDeadlineSweepLock(h2());
        AtomicBoolean nestedRan = new AtomicBoolean(true);

        lock.runExclusive(() -> nestedRan.set(lock.runExclusive(() -> { })));

        assertThat(nestedRan).isFalse();
        assertThat(lock.runExclusive(() -> { })).isTrue();
    }

    @Test
    void theInProcessHoldIsReleasedWhenTheWorkFails() {
        DatabaseDeadlineSweepLock lock = new DatabaseDeadlineSweepLock(h2());

        assertThatThrownBy(() -> lock.runExclusive(() -> {
            throw new IllegalStateException("boom");
        })).isInstanceOf(IllegalStateException.class);

        assertThat(lock.runExclusive(() -> { })).isTrue();
    }

    @Test
    void anUnreachableDatabaseIsReportedAndReleasesTheInProcessHold() throws SQLException {
        DataSource broken = mock(DataSource.class);
        when(broken.getConnection()).thenThrow(new SQLException("down"));
        DatabaseDeadlineSweepLock lock = new DatabaseDeadlineSweepLock(broken);

        assertThatThrownBy(() -> lock.runExclusive(() -> { })).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> lock.runExclusive(() -> { })).isInstanceOf(IllegalStateException.class);
    }
}
