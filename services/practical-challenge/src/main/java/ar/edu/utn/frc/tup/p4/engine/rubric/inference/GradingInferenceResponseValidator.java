package ar.edu.utn.frc.tup.p4.engine.rubric.inference;

import ar.edu.utn.frc.tup.p4.engine.rubric.GradingScoreCalculator;

/** Identity and arithmetic validation only; output still requires evidence, confidentiality and publication checks. */
@SuppressWarnings({"PMD.CommentSize", "PMD.AtLeastOneConstructor"})
public final class GradingInferenceResponseValidator {

    /** Practical-owned arithmetic uses pinned weights rather than a model-proposed final grade. */
    private final GradingScoreCalculator calculator = new GradingScoreCalculator();

    /**
     * Rejects output for another invocation or modified input before calculating any grade.
     * A matching fingerprint is correlation, not a signature or evidence of trustworthy feedback.
     * @param request exact retained request
     * @param output untrusted completed output
     * @return arithmetic result, explicitly not approved for publication
     */
    public GradingScoreCalculator.CalculatedGrade validate(GradingInferenceRequest request, GradingInferencePort.Completed output) {
        if (request == null || output == null || !request.inferenceId().equals(output.inferenceId())
                || !request.payloadHash().equals(output.payloadHash())) {
            throw new IllegalArgumentException("Inference output must match the retained request identity and input");
        }
        return calculator.calculate(request.selection().rubric(), output.scores(), output.summary());
    }
}
