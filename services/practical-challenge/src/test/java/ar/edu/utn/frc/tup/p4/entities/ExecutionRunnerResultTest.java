package ar.edu.utn.frc.tup.p4.entities;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** The raw outcome is the fact of one execution and is never replaced. */
class ExecutionRunnerResultTest {

    @Test
    void theFirstCaptureWinsAndLaterWritesAreIgnored() {
        ExecutionEntity execution = ExecutionEntity.builder().build();

        assertThat(execution.recordRunnerResult("{\"cases\":[]}")).isTrue();
        assertThat(execution.getRunnerResult()).isEqualTo("{\"cases\":[]}");
        assertThat(execution.recordRunnerResult("{\"cases\":[{\"caseId\":\"other\"}]}")).isFalse();
        assertThat(execution.getRunnerResult()).isEqualTo("{\"cases\":[]}");
    }

    @Test
    void anAbsentOutcomeLeavesTheColumnEmpty() {
        ExecutionEntity execution = ExecutionEntity.builder().build();

        assertThat(execution.recordRunnerResult(null)).isFalse();
        assertThat(execution.recordRunnerResult("   ")).isFalse();
        assertThat(execution.getRunnerResult()).isNull();
    }
}
