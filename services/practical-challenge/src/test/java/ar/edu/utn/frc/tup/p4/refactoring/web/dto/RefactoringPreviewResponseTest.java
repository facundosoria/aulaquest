package ar.edu.utn.frc.tup.p4.refactoring.web.dto;

import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringPreviewView;
import ar.edu.utn.frc.tup.p4.refactoring.domain.BaselineOutcome;
import ar.edu.utn.frc.tup.p4.refactoring.domain.BaselineStatus;
import ar.edu.utn.frc.tup.p4.refactoring.domain.RefactoringMetrics;
import ar.edu.utn.frc.tup.p4.workspace.application.PreviewFailureStage;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class RefactoringPreviewResponseTest {

    @Test
    void exposesTheDraftBaselineDeltaAndThresholds() {
        RefactoringMetrics baseline = new RefactoringMetrics(BigDecimal.valueOf(50), BigDecimal.valueOf(70),
                5, 2, 1, 1);
        RefactoringMetrics draft = new RefactoringMetrics(BigDecimal.valueOf(60), BigDecimal.valueOf(70),
                4, 2, 0, 1);

        RefactoringPreviewResponse response = RefactoringPreviewResponse.from(RefactoringPreviewView.builder()
                .previewId("preview-1").status(BaselineStatus.READY).metrics(draft).baselineMetrics(baseline)
                .complexityImprovementPct(BigDecimal.valueOf(20)).styleRegressionPct(BigDecimal.ZERO)
                .minComplexityImprovementPct(BigDecimal.TEN).maxStyleRegressionPct(BigDecimal.ZERO)
                .failingTests(List.of()).passingTests(List.of("T#a")).requestedAt(Instant.now()).build());

        assertThat(response.baselineMetrics()).isNotNull();
        assertThat(response.complexityImprovementPct()).isEqualByComparingTo("20");
        assertThat(response.minComplexityImprovementPct()).isEqualByComparingTo("10");
        assertThat(response.maxStyleRegressionPct()).isEqualByComparingTo("0");
    }

    @ParameterizedTest
    @EnumSource(PreviewFailureStage.class)
    void exposesStageCodesInSnakeCaseWithoutChangingTheOutcome(PreviewFailureStage stage) {
        var response = RefactoringPreviewResponse.from(RefactoringPreviewView.builder()
                .previewId("preview-1").status(BaselineStatus.FAILED).reason(stage.reason()).build());
        var json = JsonMapper.builder().build().readTree(JsonMapper.builder().build().writeValueAsString(response));
        assertThat(json.get("error_code").asString()).isEqualTo(PreviewFailureStage.codeOf(stage.reason()).code());
        assertThat(json.has("errorCode")).isFalse();
        assertThat(response.status()).isEqualTo("FAILED");
    }

    @Test
    void exposesTheLocalDraftRefusalCode() {
        var response = RefactoringPreviewResponse.from(RefactoringPreviewView.builder()
                .previewId("preview-1").status(BaselineStatus.FAILED)
                .reason(PreviewFailureStage.LOCAL_DRAFT_UNSUPPORTED_REASON).build());
        assertThat(response.errorCode()).isEqualTo("PRACTICAL_PREVIEW_LOCAL_DRAFT_UNSUPPORTED");
    }

    @Test
    void aCompilationFailureHasItsOwnCodeApartFromInfrastructureFailures() {
        var response = RefactoringPreviewResponse.from(RefactoringPreviewView.builder()
                .previewId("preview-1").status(BaselineStatus.FAILED)
                .reason(BaselineOutcome.COMPILATION_PREFIX + "Foo.java:3: error").build());
        assertThat(response.errorCode()).isEqualTo("PRACTICAL_REFACTORING_PREVIEW_COMPILATION_FAILED");
    }

    @Test
    void unknownHistoricalFailuresKeepTheirGenericFallback() {
        var response = RefactoringPreviewResponse.from(RefactoringPreviewView.builder()
                .previewId("preview-1").status(BaselineStatus.FAILED).reason("historical reason").build());
        assertThat(response.errorCode()).isNull();
    }
}
