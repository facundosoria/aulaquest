package ar.edu.utn.frc.tup.p4.llm.score;

import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.llm.motor.MotorAiProperties;
import ar.edu.utn.frc.tup.p4.llm.outbox.KafkaCorrelationContext;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Service;

import java.util.UUID;

/**
 * Derives the terminal NO_CHAT result when the student never opened the tutor.
 * Motor waits for a terminal tutor result of every attempt that had the tutor enabled. When there is no
 * chat there is nothing for T07 to evaluate, so T05 itself reports {@code SCORE_NOT_EVALUATED} instead
 * of leaving Motor waiting until its correction deadline.
 */
@Service
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class LlmNoChatTerminal {

    /** Rollout gates of the Motor delivery. */
    private final MotorAiProperties motorProperties;
    /** Stores and forwards the result with the same rules as a result received from T07. */
    private final LlmScoreProcessor processor;

    /**
     * Records the NO_CHAT result of a closed attempt when both rollout gates are open.
     * @param attemptId closed attempt that had the tutor enabled and an empty transcript
     * @param correlation request and trace context to propagate
     * @return true when this call stored the result
     */
    public boolean derive(UUID attemptId, KafkaCorrelationContext.Correlation correlation) {
        if (!motorProperties.isEnabled() || !motorProperties.isNoChatTerminalEnabled()) {
            return false;
        }
        return processor.applyNoChat(attemptId, correlation);
    }

    /**
     * Convenience for callers holding the attempt entity.
     * @param attempt closed attempt
     * @param correlation request and trace context to propagate
     * @return true when this call stored the result
     */
    public boolean derive(AttemptEntity attempt, KafkaCorrelationContext.Correlation correlation) {
        return derive(UUID.fromString(attempt.getId()), correlation);
    }
}
