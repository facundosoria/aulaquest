package ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

/**
 * One finished run the desktop app observed and registers server side (CON-104),
 * so the server holds its own run fact for corroboration (TML-003). The fields
 * mirror the client {@code RUN_FINISHED} payload; the wire names are snake_case.
 *
 * @param runId the run identifier the runner assigned, the identity both sides share
 * @param kind BUILD, RUN or TEST
 * @param toolchainAlias the toolchain the run used
 * @param imageDigest the toolchain image digest the run used
 * @param command the command line the run executed
 * @param exitCode the process exit code
 * @param durationMs how long the run took
 * @param terminatedBy EXIT, TIMEOUT, OOM, CANCELLED or DAEMON_ERROR
 * @param testSummary the test counts, when the run ran tests
 */
@SuppressWarnings("PMD.CommentSize")
public record RunObservationRequest(
        @JsonProperty("run_id") @NotBlank @Size(max = MAX_RUN_ID_LENGTH) String runId,
        @JsonProperty("kind") @NotBlank @Pattern(regexp = "BUILD|RUN|TEST") String kind,
        @JsonProperty("toolchain_alias") @NotBlank @Size(max = MAX_TOOLCHAIN_ALIAS_LENGTH) String toolchainAlias,
        @JsonProperty("image_digest") @NotBlank @Size(max = MAX_IMAGE_DIGEST_LENGTH) String imageDigest,
        @JsonProperty("command") @NotBlank @Size(max = MAX_COMMAND_LENGTH) String command,
        @JsonProperty("exit_code") @NotNull Integer exitCode,
        @JsonProperty("duration_ms") @NotNull @PositiveOrZero Long durationMs,
        @JsonProperty("terminated_by") @NotBlank
        @Pattern(regexp = "EXIT|TIMEOUT|OOM|CANCELLED|DAEMON_ERROR") String terminatedBy,
        @JsonProperty("test_summary") @Valid TestSummary testSummary) {

    /** Longest accepted run identifier. */
    static final int MAX_RUN_ID_LENGTH = 128;

    /** Longest accepted toolchain alias. */
    static final int MAX_TOOLCHAIN_ALIAS_LENGTH = 128;

    /** Longest accepted image digest. */
    static final int MAX_IMAGE_DIGEST_LENGTH = 128;

    /** Longest accepted command line. */
    static final int MAX_COMMAND_LENGTH = 2000;

    /**
     * The test counts of a run, as the runner reported them.
     *
     * @param passed tests that passed
     * @param failed tests that failed
     * @param skipped tests that were skipped
     */
    public record TestSummary(
            @JsonProperty("passed") @PositiveOrZero Integer passed,
            @JsonProperty("failed") @PositiveOrZero Integer failed,
            @JsonProperty("skipped") @PositiveOrZero Integer skipped) {
    }
}
