package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.engine.EngineResultStatus;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackGenerator;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackInput;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackItem;

import java.util.List;
import java.util.Optional;

/**
 * Student-facing explanation of a confirmed compilation failure, built from the
 * raw runner outcome retained with the execution. It reuses the internal
 * generator, so the text is parsed, localized and bounded as a legacy
 * correction does. A retained run with no compiler error never becomes a
 * failure.
 */
@SuppressWarnings("PMD.AtLeastOneConstructor")
public final class CompilationFailureFeedback {

    /** Same localization, ordering and bounds the internal correction uses. */
    private static final FeedbackGenerator GENERATOR = new FeedbackGenerator();

    /**
     * Reads the compiler diagnostics of a retained outcome.
     * @param stored retained runner outcome, or null when the execution kept none
     * @return items pointing at the student's code, or empty without a compiler error
     */
    public static Optional<List<FeedbackItem>> of(StoredRunnerResult stored) {
        if (stored == null || stored.compilationError() == null || stored.compilationError().isBlank()) {
            return Optional.empty();
        }
        List<FeedbackItem> items = GENERATOR.generateItems(FeedbackInput.builder()
                .status(EngineResultStatus.NO_COMPILE)
                .compilationError(stored.compilationError())
                .build());
        return Optional.of(List.copyOf(items));
    }
}
