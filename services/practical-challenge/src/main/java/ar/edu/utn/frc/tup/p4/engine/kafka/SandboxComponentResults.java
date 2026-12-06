package ar.edu.utn.frc.tup.p4.engine.kafka;

import ar.edu.utn.frc.tup.p4.engine.runner.ComponentOutcome;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Reads the root {@code components[]} of a multi-component answer. The contract is young and this build
 * may lag behind it, so whatever cannot be read does not fail the read and is never graded: it withholds
 * the whole grade, as an infrastructure failure of one component does.
 */
@SuppressWarnings("PMD.CommentSize")
final class SandboxComponentResults {

    /** A component whose run reached its end. */
    private static final String COMPLETED = "COMPLETED";

    /** A component cut short by its time budget. */
    private static final String TIMEOUT = "TIMEOUT";

    /** A component cut short by its memory budget. */
    private static final String OOM = "OOM";

    /** Public alias of {@link #OOM}. */
    private static final String MEMORY_LIMIT = "MEMORY_LIMIT";

    /** The outcome of every component that could be read. */
    private final List<ComponentOutcome> outcomes = new ArrayList<>();

    /** Sum of the points earned, a missing score being zero. */
    private BigDecimal earned = BigDecimal.ZERO;

    /** Sum of the points available, a missing score being zero. */
    private BigDecimal max = BigDecimal.ZERO;

    /** Whether something forbids showing any grade. */
    private boolean withheld;

    /** Whether at least one component compiled. */
    private boolean anyCompiled;

    /** Whether the code of at least one component did not compile. */
    private boolean anyCompilationFailed;

    /** Whether at least one component was cut short. */
    private boolean anyCutShort;

    /** Whether at least one completed component did not say whether it compiled. */
    private boolean anyUnknownCompilation;

    private SandboxComponentResults() {
    }

    /**
     * Reads the components of an answer.
     * @param components the non-empty {@code components[]} of the answer
     * @return what they say about the attempt
     */
    static SandboxComponentResults read(List<SandboxGradingJobPayload.ComponentPayload> components) {
        SandboxComponentResults results = new SandboxComponentResults();
        components.forEach(results::add);
        return results;
    }

    private void add(SandboxGradingJobPayload.ComponentPayload component) {
        if (component == null || component.getComponentId() == null || component.getComponentId().isBlank()) {
            withheld = true;
            return;
        }
        String status = text(component.getStatus());
        if (MEMORY_LIMIT.equals(status)) {
            status = OOM;
        }
        switch (status) {
            case COMPLETED -> addCompleted(component);
            case TIMEOUT, OOM -> {
                anyCutShort = true;
                record(component, status, null, null, component.getScore());
            }
            default -> {
                withheld = true;
            }
        }
    }

    private void addCompleted(SandboxGradingJobPayload.ComponentPayload component) {
        SandboxGradingJobPayload.CompilationPayload compilation = component.getCompilation();
        String state = compilation == null ? "" : text(compilation.getStatus());
        String reason = compilation == null ? "" : text(compilation.getReason());
        switch (state) {
            case "" -> {
                anyUnknownCompilation = true;
                record(component, COMPLETED, null, null, component.getScore());
            }
            case ComponentOutcome.COMPILATION_OK -> {
                anyCompiled = true;
                record(component, COMPLETED, ComponentOutcome.COMPILATION_OK, null, component.getScore());
            }
            case ComponentOutcome.COMPILATION_FAILED -> addNotCompiled(component, reason);
            default -> {
                withheld = true;
            }
        }
    }

    private void addNotCompiled(SandboxGradingJobPayload.ComponentPayload component, String reason) {
        if (ComponentOutcome.REASON_NO_HIDDEN_TESTS.toUpperCase(Locale.ROOT).equals(reason)) {
            record(component, COMPLETED, ComponentOutcome.COMPILATION_NO_HIDDEN_TESTS,
                    ComponentOutcome.REASON_NO_HIDDEN_TESTS, null);
            return;
        }
        anyCompilationFailed = true;
        record(component, COMPLETED, ComponentOutcome.COMPILATION_FAILED, ComponentOutcome.REASON_COMPILATION_FAILED,
                component.getScore());
    }

    private void record(SandboxGradingJobPayload.ComponentPayload component, String status, String compilationStatus,
            String compilationReason, SandboxGradingJobPayload.ScorePayload score) {
        BigDecimal componentEarned = score == null || score.getEarned() == null ? BigDecimal.ZERO : score.getEarned();
        BigDecimal componentMax = score == null || score.getMax() == null ? BigDecimal.ZERO : score.getMax();
        earned = earned.add(componentEarned);
        max = max.add(componentMax);
        outcomes.add(new ComponentOutcome(component.getComponentId(), status, compilationStatus, compilationReason,
                componentEarned, componentMax));
    }

    private static String text(String value) {
        return value == null ? "" : value.trim().toUpperCase(Locale.ROOT);
    }

    /**
     * The result of every component.
     * @return the outcomes, in the order the answer reported them
     */
    List<ComponentOutcome> componentOutcomes() {
        return List.copyOf(outcomes);
    }

    /**
     * The score of the components, for an answer whose root score cannot be used.
     * @return the sum of the scores, a missing one being zero
     */
    SandboxGradingJobPayload.ScorePayload total() {
        return new SandboxGradingJobPayload.ScorePayload(earned, max);
    }

    /**
     * Whether no grade may be shown at all.
     * @return true when a component failed in the infrastructure or cannot be read
     */
    boolean isWithheld() {
        return withheld;
    }

    /**
     * Whether at least one component compiled.
     * @return true when the attempt has code that ran
     */
    boolean hasCompiled() {
        return anyCompiled;
    }

    /**
     * Whether the code of at least one component did not compile. A component without hidden tests does not
     * count: nothing of it was compiled.
     * @return true when a compilation failed
     */
    boolean hasCompilationFailure() {
        return anyCompilationFailed;
    }

    /**
     * Whether at least one component was cut short by its time or memory budget.
     * @return true when a run was cut short
     */
    boolean hasCutShort() {
        return anyCutShort;
    }

    /**
     * Whether at least one completed component did not say whether it compiled.
     * @return true when only the rest of the answer can tell
     */
    boolean hasUnknownCompilation() {
        return anyUnknownCompilation;
    }
}
