package ar.edu.utn.frc.tup.p4.entities;

import ar.edu.utn.frc.tup.p4.enums.ExecutionStatus;
import ar.edu.utn.frc.tup.p4.enums.ExecutionType;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/** Unit tests for {@link ExecutionEntity} domain logic. */
class ExecutionEntityTest {

    private ExecutionEntity newEntity() {
        return ExecutionEntity.builder()
                .attempt(mock(AttemptEntity.class))
                .type(ExecutionType.TEST)
                .status(ExecutionStatus.WAITING)
                .creationDatetime(Instant.now())
                .build();
    }

    @Test
    void applyResultSetsStatusRamUsageAndExecutionTime() {
        var entity = newEntity();

        entity.applyResult(ExecutionStatus.DONE, 1024L, 500L);

        assertThat(entity.getStatus()).isEqualTo(ExecutionStatus.DONE);
        assertThat(entity.getRamUsage()).isEqualTo(1024L);
        assertThat(entity.getExecutionTime()).isEqualTo(500L);
    }

    @Test
    void applyResultAcceptsNullRamAndTime() {
        var entity = newEntity();

        entity.applyResult(ExecutionStatus.DONE, null, null);

        assertThat(entity.getStatus()).isEqualTo(ExecutionStatus.DONE);
        assertThat(entity.getRamUsage()).isNull();
        assertThat(entity.getExecutionTime()).isNull();
    }

    @Test
    void recordSandboxExecutionIdSetsId() {
        var entity = newEntity();

        entity.recordSandboxExecutionId("sandbox-456");

        assertThat(entity.getSandboxExecutionId()).isEqualTo("sandbox-456");
    }

    @Test
    void recordSandboxExecutionIdOverwritesPreviousId() {
        var entity = newEntity();
        entity.recordSandboxExecutionId("sandbox-old");

        entity.recordSandboxExecutionId("sandbox-new");

        assertThat(entity.getSandboxExecutionId()).isEqualTo("sandbox-new");
    }
}
