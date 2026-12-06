package ar.edu.utn.frc.tup.p4.shared.api.challenges;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotNull;
import java.util.UUID;

/**
 * Body of {@code POST /challenges/{id}/publication/freeze}.
 *
 * @param operationId idempotency key; the same value is sent again to retry an unfinished freeze
 */
@SuppressWarnings("PMD.CommentSize")
public record PublicationFreezeRequest(
        @JsonProperty("operation_id")
        @NotNull
        UUID operationId) {
}
