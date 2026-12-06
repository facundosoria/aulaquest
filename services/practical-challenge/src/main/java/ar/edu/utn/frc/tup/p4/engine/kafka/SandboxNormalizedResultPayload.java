package ar.edu.utn.frc.tup.p4.engine.kafka;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

/**
 * Normalized result format v2 from the sandbox: per-test result, versioned
 * and fail-closed. The contract is still in flux with G08, so this payload
 * accepts unknown fields and maps conservatively: no message or trace is
 * exposed to the student, and states outside PASSED/FAILED/ERROR are treated
 * as not passed. Only {@code tests[]} feeds the score; {@code reports[]} is
 * evidence for the teacher, never parsed for grading.
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@Builder
@JsonIgnoreProperties(ignoreUnknown = true)
public class SandboxNormalizedResultPayload {

    /**
     * Schema version of this payload, to evolve it safely.
     */
    private int schemaVersion;

    /**
     * Status of the run: COMPLETED, TIMEOUT, OOM, INFRA_ERROR. Also accepts
     * MEMORY_LIMIT and INTERNAL_ERROR as aliases.
     */
    private String status;

    /**
     * Whether the solution compiled. If absent, inferred from empty tests
     * and error status in a suite.
     */
    private Boolean compiled;

    /**
     * Suites executed, each with its own status.
     */
    private List<SuitePayload> suites;

    /**
     * Test cases, one per method: the normalized per-test result.
     */
    private List<TestPayload> tests;

    /**
     * Files attached to the result (JUnit XML etc.), base64 encoded. Evidence
     * only, not parsed for grading in v2.
     */
    private List<ReportPayload> reports;

    /**
     * One suite of the execution.
     */
    @Data
    @AllArgsConstructor
    @NoArgsConstructor
    @Builder
    public static class SuitePayload {

        /**
         * Suite identifier.
         */
        private String id;

        /**
         * Human-readable suite name.
         */
        private String name;

        /**
         * Execution status of the suite: SUCCESS, FAILURE, ERROR, SKIPPED, etc.
         */
        private String status;
    }

    /**
     * One test case of the execution.
     */
    @Data
    @AllArgsConstructor
    @NoArgsConstructor
    @Builder
    public static class TestPayload {

        /**
         * Fully qualified class name (e.g., "app.MainTest"), or null.
         */
        private String className;

        /**
         * Test method name.
         */
        private String methodName;

        /**
         * State of the test: PASSED, FAILED, ERROR, SKIPPED, NOT_RUN.
         */
        private String state;

        /**
         * Tags or annotations on the test, if any.
         */
        private List<String> tags;
    }

    /**
     * One file attached to the result.
     */
    @Data
    @AllArgsConstructor
    @NoArgsConstructor
    @Builder
    public static class ReportPayload {

        /**
         * File name.
         */
        private String name;

        /**
         * File content, in base64.
         */
        private String content;
    }
}
