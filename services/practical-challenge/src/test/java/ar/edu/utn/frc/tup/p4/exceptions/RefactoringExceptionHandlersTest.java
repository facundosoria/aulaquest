package ar.edu.utn.frc.tup.p4.exceptions;

import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringBaselineException;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import static org.assertj.core.api.Assertions.assertThat;

class RefactoringExceptionHandlersTest {

    private static final RefactoringBaselineException FAILURE = new RefactoringBaselineException(
            HttpStatus.CONFLICT, PracticalErrorCode.PRACTICAL_REFACTORING_BASELINE_NOT_READY, "not ready");

    @Test
    void thePracticalAdviceMapsTheRefusal() {
        var response = new PracticalChallengeExceptionHandler().refactoringBaseline(FAILURE);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(response.getBody()).isNotNull();
    }

    @Test
    void theEngineAdviceMapsTheRefusal() {
        var response = new EngineExceptionHandler().refactoringBaseline(FAILURE);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(response.getBody()).isNotNull();
    }
}
