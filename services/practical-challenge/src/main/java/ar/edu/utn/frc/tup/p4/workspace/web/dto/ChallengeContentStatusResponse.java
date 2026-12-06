package ar.edu.utn.frc.tup.p4.workspace.web.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/**
 * Readiness of the authoring content of a challenge, as the API reports it.
 * @param complete whether the content has every required piece
 * @param missing the pieces that are missing, empty when it is complete
 * @param validationStatus outcome of the latest static validation, absent while the validation is off or never ran
 * @param validationErrors number of ERROR findings of that validation, absent with {@code validation_status}
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
@SuppressWarnings("PMD.CommentSize")
public record ChallengeContentStatusResponse(boolean complete, List<String> missing,
        @JsonProperty("validation_status") String validationStatus,
        @JsonProperty("validation_errors") Integer validationErrors) {

    /**
     * Builds the response of a challenge with no validation to report.
     * @param ready whether the content has every required piece
     * @param pieces the pieces that are missing
     */
    public ChallengeContentStatusResponse(boolean ready, List<String> pieces) {
        this(ready, pieces, null, null);
    }
}
