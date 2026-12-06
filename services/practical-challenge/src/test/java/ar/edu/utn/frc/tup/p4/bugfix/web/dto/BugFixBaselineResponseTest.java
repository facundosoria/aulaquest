package ar.edu.utn.frc.tup.p4.bugfix.web.dto;

import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixBaselineView;
import ar.edu.utn.frc.tup.p4.bugfix.domain.BaselineStatus;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

class BugFixBaselineResponseTest {

    @ParameterizedTest
    @MethodSource("historicalFailures")
    void classifiesHistoricalBaselineFailureReasons(String reason, String expectedCode) {
        BugFixBaselineView view = BugFixBaselineView.builder()
                .status(BaselineStatus.FAILED)
                .reason(reason)
                .build();

        assertThat(BugFixBaselineResponse.from(view).getErrorCode()).isEqualTo(expectedCode);
    }

    static Stream<Arguments> historicalFailures() {
        return Stream.of(
                Arguments.of("The original-code run did not finish before its deadline; run it again",
                        "PRACTICAL_BUG_FIX_PREVIEW_TIMEOUT"),
                Arguments.of("The sandbox is not available; run the original code again later",
                        "PRACTICAL_BUG_FIX_PREVIEW_EXECUTION_UNAVAILABLE"));
    }
}
