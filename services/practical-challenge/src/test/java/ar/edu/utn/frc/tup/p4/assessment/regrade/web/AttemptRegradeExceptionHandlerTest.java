package ar.edu.utn.frc.tup.p4.assessment.regrade.web;

import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixBaselineException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringBaselineException;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import static org.assertj.core.api.Assertions.assertThat;

class AttemptRegradeExceptionHandlerTest {

    @Test
    void mapsAnUnavailablePinnedBaselineToConflict() {
        var response = new AttemptRegradeExceptionHandler().bugFixBaseline(new BugFixBaselineException(
                HttpStatus.CONFLICT, PracticalErrorCode.PRACTICAL_BUG_FIX_BASELINE_NOT_READY, "Baseline is pending"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getCode()).isEqualTo("PRACTICAL_BUG_FIX_BASELINE_NOT_READY");
    }

    @Test
    void mapsAnUnavailableRefactoringBaselineToConflict() {
        var response = new AttemptRegradeExceptionHandler().refactoringBaseline(new RefactoringBaselineException(
                HttpStatus.CONFLICT, PracticalErrorCode.PRACTICAL_REFACTORING_BASELINE_NOT_READY,
                "Baseline is pending"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getCode()).isEqualTo("PRACTICAL_REFACTORING_BASELINE_NOT_READY");
    }
}
