package ar.edu.utn.frc.tup.p4.bugfix.application;

import ar.edu.utn.frc.tup.p4.bugfix.domain.BaselineOutcome;
import ar.edu.utn.frc.tup.p4.bugfix.domain.DraftPreviewVerdict;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.workspace.application.PreviewFailureStage;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

class BugFixPreviewErrorsTest {

    @ParameterizedTest
    @MethodSource("failures")
    void exposesStableCodesForPersistedFailureReasons(String reason, PracticalErrorCode expected) {
        assertThat(BugFixPreviewErrors.code(BugFixPreviewStatus.FAILED, reason)).isEqualTo(expected);
        assertThat(BugFixPreviewView.builder().status(BugFixPreviewStatus.FAILED).reason(reason)
                .build().getErrorCode()).isEqualTo(expected);
    }

    @ParameterizedTest
    @EnumSource(PreviewFailureStage.class)
    void exposesTheSharedStageCodeForBothTheViewAndTheMapper(PreviewFailureStage stage) {
        assertThat(BugFixPreviewErrors.code(BugFixPreviewStatus.FAILED, stage.reason()))
                .isEqualTo(PreviewFailureStage.codeOf(stage.reason()));
        assertThat(BugFixPreviewView.builder().status(BugFixPreviewStatus.FAILED).reason(stage.reason())
                .build().getErrorCode()).isEqualTo(PreviewFailureStage.codeOf(stage.reason()));
    }

    static Stream<Arguments> failures() {
        return Stream.of(
                Arguments.of(BaselineOutcome.COMPILATION_PREFIX + "diagnostics",
                        PracticalErrorCode.PRACTICAL_BUG_FIX_PREVIEW_COMPILATION_FAILED),
                Arguments.of(BaselineOutcome.COMPILATION_PREFIX + "component web",
                        PracticalErrorCode.PRACTICAL_BUG_FIX_PREVIEW_COMPILATION_FAILED),
                Arguments.of(DraftPreviewVerdict.NO_PRIVATE_TEST,
                        PracticalErrorCode.PRACTICAL_BUG_FIX_PREVIEW_NO_PRIVATE_TESTS),
                Arguments.of(BaselineOutcome.NO_TEST, PracticalErrorCode.PRACTICAL_BUG_FIX_PREVIEW_NO_TESTS),
                Arguments.of(BaselineOutcome.INCOMPLETE_RUN,
                        PracticalErrorCode.PRACTICAL_BUG_FIX_PREVIEW_EXECUTION_INCOMPLETE),
                Arguments.of(BugFixPreviewErrors.DEADLINE, PracticalErrorCode.PRACTICAL_BUG_FIX_PREVIEW_TIMEOUT),
                Arguments.of("The original-code run did not finish before its deadline; run it again",
                        PracticalErrorCode.PRACTICAL_BUG_FIX_PREVIEW_TIMEOUT),
                Arguments.of(BugFixPreviewErrors.UNAVAILABLE,
                        PracticalErrorCode.PRACTICAL_BUG_FIX_PREVIEW_EXECUTION_UNAVAILABLE),
                Arguments.of("The sandbox is not available; run the original code again later",
                        PracticalErrorCode.PRACTICAL_BUG_FIX_PREVIEW_EXECUTION_UNAVAILABLE),
                Arguments.of("unknown historical diagnostics", PracticalErrorCode.PRACTICAL_BUG_FIX_PREVIEW_FAILED),
                Arguments.of(null, PracticalErrorCode.PRACTICAL_BUG_FIX_PREVIEW_FAILED));
    }

    @Test
    void onlyAnExecutedInvalidResultMeansThatNoPrivateTestDetectsTheBug() {
        assertThat(BugFixPreviewErrors.code(BugFixPreviewStatus.INVALID, null))
                .isEqualTo(PracticalErrorCode.PRACTICAL_BUG_FIX_PREVIEW_INVALID);
        assertThat(BugFixPreviewErrors.code(BugFixPreviewStatus.READY, null)).isNull();
    }
}
