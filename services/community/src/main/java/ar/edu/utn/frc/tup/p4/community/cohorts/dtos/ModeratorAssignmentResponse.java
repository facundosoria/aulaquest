package ar.edu.utn.frc.tup.p4.community.cohorts.dtos;

import ar.edu.utn.frc.tup.p4.community.cohorts.entities.CohortModeratorAssignmentEntity;
import ar.edu.utn.frc.tup.p4.community.cohorts.entities.ModeratorExpirationChangeEntity;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * One student moderator assignment, current or historical.
 *
 * @param id assignment identifier
 * @param studentUserId designated student
 * @param assignedByUserId teacher or admin who designated the student
 * @param assignedAt designation time
 * @param expiresAt expiration, null when indefinite
 * @param revokedAt revocation time, null while not revoked
 * @param revokedByUserId who revoked the assignment, null while not revoked
 * @param reason reason for the designation
 * @param revocationReason reason for the revocation
 * @param active true when the assignment is valid at the time of the request
 * @param expirationChanges every move of the expiration, oldest first; empty when it never moved
 * @param studentName display name of the student, a fallback label when users-service cannot say
 * @param assignedByName display name of who designated the student, a fallback label likewise
 * @param revokedByName display name of who revoked the assignment, null while not revoked
 */
@SuppressWarnings("PMD.CommentSize")
public record ModeratorAssignmentResponse(
        @JsonProperty("id") UUID id,
        @JsonProperty("student_user_id") UUID studentUserId,
        @JsonProperty("assigned_by_user_id") UUID assignedByUserId,
        @JsonProperty("assigned_at") Instant assignedAt,
        @JsonProperty("expires_at") Instant expiresAt,
        @JsonProperty("revoked_at") Instant revokedAt,
        @JsonProperty("revoked_by_user_id") UUID revokedByUserId,
        @JsonProperty("reason") String reason,
        @JsonProperty("revocation_reason") String revocationReason,
        @JsonProperty("active") boolean active,
        @JsonProperty("expiration_changes") List<ModeratorExpirationChangeResponse> expirationChanges,
        @JsonProperty("student_name") String studentName,
        @JsonProperty("assigned_by_name") String assignedByName,
        @JsonProperty("revoked_by_name") String revokedByName
) {

    /**
     * Maps an assignment with the history of its expiration and the names of its people.
     *
     * @param entity stored assignment
     * @param now instant used to derive {@code active}
     * @param changes moves of the expiration of this assignment, oldest first
     * @param names display names of the student, of who assigned and of who revoked
     * @return the response view
     */
    public static ModeratorAssignmentResponse from(final CohortModeratorAssignmentEntity entity, final Instant now,
                                                   final List<ModeratorExpirationChangeEntity> changes,
                                                   final ModeratorNames names) {
        return new ModeratorAssignmentResponse(entity.getId(), entity.getStudentUserId(),
                entity.getAssignedByUserId(), entity.getAssignedAt(), entity.getExpiresAt(),
                entity.getRevokedAt(), entity.getRevokedByUserId(), entity.getReason(),
                entity.getRevocationReason(), entity.isActiveAt(now),
                changes.stream().map(ModeratorExpirationChangeResponse::from).toList(),
                names.student(), names.assignedBy(), names.revokedBy());
    }

    /**
     * Display names of the people of one assignment, already resolved by the caller.
     *
     * @param student name of the designated student
     * @param assignedBy name of who designated the student
     * @param revokedBy name of who revoked the assignment, null while not revoked
     */
    public record ModeratorNames(String student, String assignedBy, String revokedBy) {
    }
}
