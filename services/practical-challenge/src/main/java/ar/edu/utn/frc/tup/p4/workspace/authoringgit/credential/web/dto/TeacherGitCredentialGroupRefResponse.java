package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.web.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.UUID;

/**
 * Group reference embedded in a credential. A deleted group stays attached to
 * historical revoked records with {@code deleted:true}.
 *
 * @param groupId group id
 * @param name group display name
 * @param deleted whether the group is archived
 */
public record TeacherGitCredentialGroupRefResponse(
        @JsonProperty("group_id") UUID groupId,
        @JsonProperty("name") String name,
        @JsonProperty("deleted") boolean deleted) {
}
