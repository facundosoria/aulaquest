package ar.edu.utn.frc.tup.p4.sql.engine;

import ar.edu.utn.frc.tup.p4.sql.remote.SandboxSqlExecution;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class SqlExecutionHealthIndicatorTest {
    @Test
    void reportsRemoteCapabilityRatherThanAnInProcessSqlPool() {
        SandboxSqlExecution remote = mock(SandboxSqlExecution.class);
        var health = new SqlExecutionHealthIndicator(remote, SqlTestProperties.enabled());
        assertThat(health.health().getStatus()).isEqualTo(SqlExecutionHealthIndicator.DEGRADED);
        assertThat(health.health().getDetails()).containsEntry("local_execution", false)
                .containsEntry("remote_available", false);
        when(remote.available()).thenReturn(true);
        assertThat(health.health().getStatus().getCode()).isEqualTo("UP");
    }
}
