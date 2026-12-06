package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.web.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * One entry of the credential history.
 *
 * @param eventId event id
 * @param occurredAt occurrence instant
 * @param authorizationId credential id, or {@code null} for group events
 * @param deviceLabel device label snapshot, or {@code null}
 * @param challengeId challenge snapshot, or {@code null}
 * @param groupId group id, or {@code null}
 * @param groupName group name snapshot, or {@code null}
 * @param action action
 * @param outcome observed result
 * @param reasonCode closed refusal reason, or {@code null}
 * @param changes field changes, empty for Git and non-edit actions
 */
@SuppressWarnings({"PMD.CommentSize"})
public record TeacherGitActivityResponse(
        @JsonProperty("event_id") UUID eventId,
        @JsonProperty("occurred_at") Instant occurredAt,
        @JsonProperty("authorization_id") UUID authorizationId,
        @JsonProperty("device_label") String deviceLabel,
        @JsonProperty("challenge_id") String challengeId,
        @JsonProperty("group_id") UUID groupId,
        @JsonProperty("group_name") String groupName,
        @JsonProperty("action") String action,
        @JsonProperty("outcome") String outcome,
        @JsonProperty("reason_code") String reasonCode,
        @JsonProperty("changes") List<TeacherGitActivityChangeResponse> changes) {
}
