package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.engine.motor.MotorCorrectionPublisher;
import ar.edu.utn.frc.tup.p4.enums.EngineCorrectionStatus;

import lombok.RequiredArgsConstructor;

import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/** Writes Motor delivery in the same transaction as the first safe LLM publication. */
@Component
@RequiredArgsConstructor
public class LlmGradingMotorListener {
    /** Existing durable Motor delivery, not a second transport. */
    private final MotorCorrectionPublisher publisher;

    /**
     * Publishes the correction and its per-criterion breakdown,
     * with the mandatory-condition veto when it failed.
     * A null engine id makes Motor read the effective one.
     * @param event published LLM feedback
     */
    @EventListener
    public void onPublished(LlmGradingFeedbackService.FeedbackPublished event) {
        if (event.typeGateFailed()) {
            publisher.publishVetoed(event.attemptId(), EngineCorrectionStatus.COMPLETED, event.grade(), null,
                    event.criteria());
            return;
        }
        publisher.publish(event.attemptId(), EngineCorrectionStatus.COMPLETED, event.grade(), null,
                event.criteria());
    }
}
