package ar.edu.utn.frc.tup.p4.workspace.provisioning;

import ar.edu.utn.frc.tup.p4.exceptions.AttemptContextChangedException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class StartFailuresTest {

    @Test
    void reconstructsAContextChangeIntoItsOwnException() {
        RuntimeException failure = StartFailures.of(
                PracticalErrorCode.PRACTICAL_ATTEMPT_CONTEXT_CHANGED.code());

        assertThat(failure).isInstanceOf(AttemptContextChangedException.class);
        assertThat(failure.getMessage()).contains("changed");
    }

    @Test
    void keepsTheRepositoryRaceOnItsOwnException() {
        RuntimeException failure = StartFailures.of(PracticalErrorCode.PRACTICAL_REPOSITORY_CONFLICT.code());

        assertThat(failure).isInstanceOf(
                ar.edu.utn.frc.tup.p4.workspace.domain.exception.RepositoryConflictException.class);
    }
}
