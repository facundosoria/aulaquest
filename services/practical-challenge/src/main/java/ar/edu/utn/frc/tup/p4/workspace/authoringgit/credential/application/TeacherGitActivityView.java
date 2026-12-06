package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application;

import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.activity.TeacherGitActivityAction;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.activity.TeacherGitActivityChange;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.activity.TeacherGitActivityOutcome;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.activity.TeacherGitActivityReason;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Read model of one history entry.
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
public record TeacherGitActivityView(UUID eventId, Instant occurredAt, UUID authorizationId, String deviceLabel,
        String challengeId, UUID groupId, String groupName, TeacherGitActivityAction action,
        TeacherGitActivityOutcome outcome, TeacherGitActivityReason reasonCode,
        List<TeacherGitActivityChange> changes) {
}
