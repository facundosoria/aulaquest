package ar.edu.utn.frc.tup.p4.shared.api.challenges;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotNull;
import java.util.UUID;

/**
 * Copy-to-cohort request body. The request key travels in the Idempotency-Key
 * header, not in the body.
 *
 * @param destinationCourseCohortId course cohort the published challenge is copied into
 */
@SuppressWarnings("PMD.CommentSize")
public record CopyToCohortRequest(
        @NotNull
        @JsonProperty("destination_course_cohort_id")
        UUID destinationCourseCohortId) {
}
