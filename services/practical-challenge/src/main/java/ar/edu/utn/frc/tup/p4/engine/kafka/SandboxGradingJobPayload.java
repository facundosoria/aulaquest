package ar.edu.utn.frc.tup.p4.engine.kafka;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.math.BigDecimal;
import java.util.List;

/**
 * Body of {@code GET /api/sandbox/executions/{executionId}} for a run graded
 * from repository references (Sandbox contract 06-api.md 2.2): snake_case
 * keys, a status, the score and the state of every suite and test, no
 * legacy {@code result}.
 *
 * <p>Every class here declares {@code ignoreUnknown} instead of relying on the
 * default of the JSON library: the sandbox keeps adding fields to this answer,
 * and a payload that cannot be read is not retried, it is parked in the dead
 * letter topic and the correction never completes.
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@Builder
@JsonIgnoreProperties(ignoreUnknown = true)
@SuppressWarnings("PMD.CommentSize")
public class SandboxGradingJobPayload {

    /**
     * Id of the run within the sandbox.
     */
    @JsonProperty("execution_id")
    private String executionId;

    /**
     * Public status: {@code QUEUED}, {@code RUNNING}, {@code COMPLETED},
     * {@code TIMEOUT}, {@code MEMORY_LIMIT} or {@code INTERNAL_ERROR}. Kept
     * as text so an unknown value does not fail the deserialization.
     */
    private String status;

    /**
     * Weighted test score, including configured tests that were not run.
     * Required to score a completed run with test evidence.
     */
    private ScorePayload score;

    /**
     * Optional compilation evidence; absent in the legacy grading-job response.
     */
    @JsonProperty("compilation")
    private CompilationPayload compilation;

    /**
     * Execution state of every suite; empty when the code did not compile.
     */
    private List<SuitePayload> suites;

    /**
     * One entry per test method; empty when the code did not compile.
     */
    private List<TestPayload> tests;

    /**
     * Why the run failed, present only when it did (HU-12.2-T3). Optional: older answers do not carry it.
     */
    private FailurePayload failure;

    /**
     * Outcome of every selected component of a multi-component run (schema version 3). Absent for any
     * other run, which is read exactly as before.
     */
    private List<ComponentPayload> components;

    /**
     * Outcome of one selected component. Everything is kept as text and nothing is required, so a contract
     * this build lags behind does not fail the read: the adapter withholds the grade instead.
     */
    @Data
    @AllArgsConstructor
    @NoArgsConstructor
    @Builder
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class ComponentPayload {

        /**
         * Id of the component in the grading manifest.
         */
        @JsonProperty("component_id")
        private String componentId;

        /**
         * How the run of the component ended.
         */
        private String status;

        /**
         * Whether the code of the component compiled.
         */
        private CompilationPayload compilation;

        /**
         * Sum of the scores of the suites of the component; absent when none has a score.
         */
        private ScorePayload score;
    }

    /**
     * Failure of a run. Only {@code code} (a closed list) may be mapped to something the student sees;
     * {@code cause} is technical detail for the teacher and is never exposed to the student.
     */
    @Data
    @AllArgsConstructor
    @NoArgsConstructor
    @Builder
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class FailurePayload {

        /**
         * Stable failure code, kept as text so a code this build does not know does not fail the read.
         */
        private String code;

        /**
         * Technical text of the failure. Teacher-only; never shown to the student.
         */
        private String cause;

        /**
         * Whether the sandbox considers a new run could succeed; null if it did not say.
         */
        private Boolean retryable;
    }

    /**
     * Producer compilation state, kept as text for forward compatibility.
     */
    @Data
    @AllArgsConstructor
    @NoArgsConstructor
    @Builder
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class CompilationPayload {

        /**
         * Compilation state: OK or FAILED; missing or blank means unavailable.
         */
        @JsonProperty("status")
        private String status;

        /**
         * Why it failed, free text that may quote the compiler, or the code {@code no_hidden_tests}.
         * It is read as a code only and never reaches a response.
         */
        @JsonProperty("reason")
        private String reason;

        /**
         * Compilation evidence that gives no reason.
         * @param state the compilation state
         */
        public CompilationPayload(String state) {
            this(state, null);
        }
    }

    /**
     * Points earned over the points available.
     */
    @Data
    @AllArgsConstructor
    @NoArgsConstructor
    @Builder
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class ScorePayload {

        /**
         * Points earned.
         */
        private BigDecimal earned;

        /**
         * Points available.
         */
        private BigDecimal max;
    }

    /**
     * One suite of the execution.
     */
    @Data
    @AllArgsConstructor
    @NoArgsConstructor
    @Builder
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class SuitePayload {

        /**
         * Id of the suite in the grading manifest.
         */
        private String id;

        /**
         * Execution state: {@code COMPLETED}, {@code TIMEOUT}, {@code OOM}
         * or {@code ERROR}.
         */
        private String status;

        /**
         * What the student may see of this suite (HU-8.4). Optional in the
         * contract: a missing value means {@code tests}. Kept as text so a
         * value this build does not know does not fail the read. The adapter
         * resolves it with {@code SuiteVisibility.fromAnswered}.
         */
        private String visibility;

        /**
         * Points of the suite, present only when the job is completed and
         * gradable; absent otherwise, which is not a zero.
         */
        private ScorePayload score;

        /**
         * Tests of the suite that passed, present only when the job is
         * completed and gradable.
         */
        @JsonProperty("passed_tests")
        private Integer passedTests;

        /**
         * Tests the suite evaluated, present only when the job is completed
         * and gradable.
         */
        @JsonProperty("total_tests")
        private Integer totalTests;

        /**
         * Component the suite belongs to; absent unless the run is multi-component.
         */
        @JsonProperty("component_id")
        private String componentId;

        /**
         * Whether the suite is approved, with the rule both sides agreed on: it
         * evaluated at least one test, every one of them passed, and it
         * completed. A suite that evaluated nothing reports 0 of 0 and is not
         * approved. The sandbox reports the counts and this service applies the
         * rule, so the numbers are read and never derived here.
         * @return true when the suite evaluated something and passed it all
         */
        public boolean isApproved() {
            return totalTests != null && totalTests > 0 && totalTests.equals(passedTests)
                    && status != null && "COMPLETED".equalsIgnoreCase(status.trim());
        }
    }

    /**
     * One test method and its result.
     */
    @Data
    @AllArgsConstructor
    @NoArgsConstructor
    @Builder
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class TestPayload {

        /**
         * Suite the test belongs to.
         */
        private String suite;

        /**
         * Fully qualified test class.
         */
        @JsonProperty("class_name")
        private String className;

        /**
         * Test method.
         */
        @JsonProperty("method_name")
        private String methodName;

        /**
         * Tags of the test.
         */
        private List<String> tags;

        /**
         * Result: {@code PASSED}, {@code FAILED}, {@code ERROR} or {@code SKIPPED}.
         */
        private String status;
    }
}
