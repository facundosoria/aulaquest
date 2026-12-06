package ar.edu.utn.frc.tup.p4.administration.dtos.llm.model;

/**
 * LLM function a model is configured for.
 * Local copy kept by each slice; the LLM domain lives in T07.
 */
public enum LlmFunction {
    /** Interactive tutor for students. */
    TUTOR,
    /** Evaluator of student submissions. */
    EVALUATOR,
    /** Generator of challenges and content. */
    GENERATOR,
    /** Chat moderator. */
    MODERATOR
}
