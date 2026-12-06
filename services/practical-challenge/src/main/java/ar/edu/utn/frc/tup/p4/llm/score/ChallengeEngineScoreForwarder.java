package ar.edu.utn.frc.tup.p4.llm.score;

/**
 * Port for durable delivery of accepted AI results to Motor.
 */
public interface ChallengeEngineScoreForwarder {

    /**
     * Forwards only the latest result of an attempt.
     * @param update LLM score update
     */
    void forward(LlmScoreUpdate update);
}
