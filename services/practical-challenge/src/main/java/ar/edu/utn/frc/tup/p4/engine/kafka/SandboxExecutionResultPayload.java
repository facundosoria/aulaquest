package ar.edu.utn.frc.tup.p4.engine.kafka;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/**
 * Body of {@code GET /api/sandbox/executions/{executionId}}, the full result
 * of a run, as the sandbox team confirmed it. It is only read by
 * {@link SandboxResultAdapter}, so a change of contract changes that class and
 * this one and nothing else. The sandbox runs the tests and reports what
 * happened; the engine only aggregates. Unknown fields are ignored.
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@Builder
@SuppressWarnings("PMD.CommentSize")
public class SandboxExecutionResultPayload {

    /**
     * Id of the run within the sandbox.
     */
    @JsonProperty("execution_id")
    private String executionId;

    /**
     * Status of the run: {@code QUEUED}, {@code RUNNING} or one of the terminal
     * ones of {@link SandboxExecutionStatus}. Kept as text so an unknown value
     * does not fail the deserialization.
     */
    private String status;

    /**
     * What the run produced. Absent while the run has not finished.
     */
    private ResultPayload result;

    /**
     * Output of a finished run.
     */
    @Data
    @AllArgsConstructor
    @NoArgsConstructor
    @Builder
    public static class ResultPayload {

        /**
         * Standard output of the run.
         */
        private String stdout;

        /**
         * Standard error of the run; for exit code 40 it is the compiler output.
         */
        private String stderr;

        /**
         * Files the run left, among them the JUnit reports.
         */
        private List<ReportPayload> reports;

        /**
         * Exit code of the run, which tells how far it got.
         */
        @JsonProperty("exit_code")
        private Integer exitCode;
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
         * File name; the JUnit reports are {@code TEST-*.xml}.
         */
        private String name;

        /**
         * Content of the file, in base64.
         */
        private String content;
    }
}
