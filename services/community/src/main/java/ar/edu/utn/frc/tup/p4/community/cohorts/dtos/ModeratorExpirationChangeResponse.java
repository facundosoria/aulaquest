package ar.edu.utn.frc.tup.p4.community.cohorts.dtos;

import ar.edu.utn.frc.tup.p4.community.cohorts.entities.ModeratorExpirationChangeEntity;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;
import java.util.UUID;

/**
 * A move of the expiration of a moderator assignment, as shown in the moderator history.
 *
 * @param changedByUserId teacher or admin who moved it
 * @param changedAt instant of the change
 * @param previousExpiresAt expiration before the change, or null when the assignment was indefinite
 * @param newExpiresAt expiration after the change
 */
@SuppressWarnings("PMD.CommentSize")
public record ModeratorExpirationChangeResponse(
        @JsonProperty("changed_by_user_id") UUID changedByUserId,
        @JsonProperty("changed_at") Instant changedAt,
        @JsonProperty("previous_expires_at") Instant previousExpiresAt,
        @JsonProperty("new_expires_at") Instant newExpiresAt
) {

    /**
     * Maps a stored change.
     *
     * @param entity persisted change
     * @return the response item
     */
    public static ModeratorExpirationChangeResponse from(final ModeratorExpirationChangeEntity entity) {
        return new ModeratorExpirationChangeResponse(entity.getChangedByUserId(), entity.getChangedAt(),
                entity.getPreviousExpiresAt(), entity.getNewExpiresAt());
    }
}
