package ar.edu.utn.frc.tup.p4.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;

import jakarta.validation.constraints.NotBlank;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Data to edit a practical challenge. Only the statement is editable here:
 * the title, the difficulty and the modality are decided by the Engine when
 * the challenge is created and this service only owns its content. The
 * statement is the source of truth of the {@code consigna.md} file the
 * template repository carries, so updating it re-derives that file.
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class PracticalChallengeUpdateRequest {

    /**
     * The statement written by the teacher.
     */
    @NotBlank(message = "The statement is required")
    @JsonProperty("statement")
    private String statement;

    /**
     * Main commit the editor loaded before this statement edit. It is required
     * when the statement lives in the repository, so a form loaded before a Git
     * push cannot overwrite that push.
     */
    @JsonProperty("expected_main_sha")
    private String expectedMainSha;

    /**
     * Creates a request without a client base, kept for the database-only
     * statement path and existing callers.
     * @param newStatement the new statement
     */
    public PracticalChallengeUpdateRequest(String newStatement) {
        this(newStatement, null);
    }
}
