package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application;

import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.activity.TeacherGitActivityAction;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.activity.TeacherGitActivityOutcome;

import java.time.Instant;
import java.util.UUID;

/**
 * Validated filters of the credential history.
 *
 * @param authorizationId optional credential filter
 * @param groupId optional group filter, archived groups included
 * @param action optional action filter
 * @param outcome optional outcome filter
 * @param fromTime inclusive lower bound, or {@code null}
 * @param toTime exclusive upper bound, or {@code null}
 * @param page zero-based page
 * @param pageSize page size
 */
@SuppressWarnings({"PMD.CommentSize"})
public record TeacherGitActivityFilter(UUID authorizationId, UUID groupId, TeacherGitActivityAction action,
        TeacherGitActivityOutcome outcome, Instant fromTime, Instant toTime, int page, int pageSize) {
}
