package ar.edu.utn.frc.tup.p4.engine.runner;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.math.BigDecimal;

/**
 * Result of one selected component of a multi-component run. It holds closed codes and amounts only:
 * the free text the sandbox reports as a compilation reason may quote compiler output, so it is never
 * kept, and this record is safe to show to a student.
 *
 * @param componentId id of the component in the grading manifest
 * @param status how the run of the component ended: {@code COMPLETED}, {@code TIMEOUT} or {@code OOM}
 * @param compilationStatus {@link #COMPILATION_OK}, {@link #COMPILATION_FAILED} or
 *        {@link #COMPILATION_NO_HIDDEN_TESTS}; absent when the run ended before compilation told anything
 * @param compilationReason closed code of why nothing was graded, absent when it compiled
 * @param earned points earned, zero when the sandbox reported no score for the component
 * @param max points available, zero when the sandbox reported no score for the component
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
@SuppressWarnings("PMD.CommentSize")
public record ComponentOutcome(
        @JsonProperty("component_id") String componentId,
        @JsonProperty("status") String status,
        @JsonProperty("compilation_status") String compilationStatus,
        @JsonProperty("compilation_reason") String compilationReason,
        @JsonProperty("earned") BigDecimal earned,
        @JsonProperty("max") BigDecimal max) {

    /** The component compiled. */
    public static final String COMPILATION_OK = "OK";

    /** The code of the component did not compile. */
    public static final String COMPILATION_FAILED = "FAILED";

    /** The component has no hidden tests: nothing was compiled and it is not a compilation failure. */
    public static final String COMPILATION_NO_HIDDEN_TESTS = "NO_HIDDEN_TESTS";

    /** Reason of {@link #COMPILATION_FAILED}. */
    public static final String REASON_COMPILATION_FAILED = "compilation_failed";

    /** Reason of {@link #COMPILATION_NO_HIDDEN_TESTS}, the code the sandbox answers. */
    public static final String REASON_NO_HIDDEN_TESTS = "no_hidden_tests";
}
