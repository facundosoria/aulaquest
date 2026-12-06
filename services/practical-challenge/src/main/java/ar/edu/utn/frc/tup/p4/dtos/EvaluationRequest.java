package ar.edu.utn.frc.tup.p4.dtos;

import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import com.fasterxml.jackson.annotation.JsonProperty;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * Request to evaluate one solution. The solution is the snapshot the front
 * holds: either a single {@code code} string or a list of {@code files}.
 * The tests and the rubric are resolved server side from the challenge and
 * the attempt's pinned rubric, so they never travel in the request.
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class EvaluationRequest {

    /**
     * Id of the submission being evaluated.
     */
    @NotBlank(message = "The submissionId is required")
    @JsonProperty("submission_id")
    private String submissionId;

    /**
     * Id of the challenge whose secret tests the solution runs against.
     */
    @NotBlank(message = "The challengeId is required")
    @JsonProperty("challenge_id")
    private String challengeId;

    /**
     * Language the solution is written in.
     */
    @NotNull(message = "The language is required")
    private ProgrammingLanguage language;

    /**
     * Solution as a single file, evaluated as {@code Main.java}. Ignored
     * when {@code files} is present.
     */
    private String code;

    /**
     * Legacy selector retained for wire compatibility, ignored for grading.
     * The server fixes the exact rubric on the attempt.
     */
    @JsonProperty("profile_id")
    @io.swagger.v3.oas.annotations.media.Schema(deprecated = true,
            description = "Ignored: evaluation always uses the attempt's server-pinned rubric")
    private String profileId;

    /**
     * Solution as a list of files, for multi-file solutions.
     */
    private List<@NotNull @Valid SourceFileRequest> files;

    /**
     * One file of the solution.
     */
    @Data
    @AllArgsConstructor
    @NoArgsConstructor
    @Builder
    public static class SourceFileRequest {

        /**
         * Path of the file relative to the solution root.
         */
        @NotBlank(message = "The file path is required")
        private String path;

        /**
         * Full text content of the file.
         */
        @NotNull(message = "The file content is required")
        private String content;
    }
}
