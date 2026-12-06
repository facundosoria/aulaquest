package ar.edu.utn.frc.tup.p4.services;

import org.junit.jupiter.api.Test;

import static ar.edu.utn.frc.tup.p4.services.GradingPlanRunService.ReviewReason.ofRejectedInference;
import static org.assertj.core.api.Assertions.assertThat;

class GradingPlanReviewReasonTest {

    @Test
    void aRejectedInferenceIsMappedToItsReviewReason() {
        assertThat(ofRejectedInference("OUTCOME_UNKNOWN"))
                .isEqualTo(GradingPlanRunService.ReviewReason.INFERENCE_TIMEOUT);
        assertThat(ofRejectedInference("REVIEW_FAILED"))
                .isEqualTo(GradingPlanRunService.ReviewReason.INFERENCE_UNAVAILABLE);
        assertThat(ofRejectedInference("AI_UNAVAILABLE"))
                .isEqualTo(GradingPlanRunService.ReviewReason.INFERENCE_UNAVAILABLE);
        assertThat(ofRejectedInference("FEEDBACK_REJECTED"))
                .isEqualTo(GradingPlanRunService.ReviewReason.PUBLICATION_SAFETY_REJECTED);
        assertThat(ofRejectedInference("BUDGET_EXHAUSTED"))
                .isEqualTo(GradingPlanRunService.ReviewReason.BUDGET_EXHAUSTED);
    }

    @Test
    void theExistingMappingsAreUnchanged() {
        assertThat(ofRejectedInference("REQUEST_TOO_LARGE"))
                .isEqualTo(GradingPlanRunService.ReviewReason.REQUEST_TOO_LARGE);
        assertThat(ofRejectedInference("AI_UNAVAILABLE_MANUAL"))
                .isEqualTo(GradingPlanRunService.ReviewReason.AI_UNAVAILABLE);
        assertThat(ofRejectedInference("PEER_FAILED")).isEqualTo(GradingPlanRunService.ReviewReason.INFERENCE_FAILED);
        assertThat(ofRejectedInference(null)).isEqualTo(GradingPlanRunService.ReviewReason.INFERENCE_FAILED);
    }
}
