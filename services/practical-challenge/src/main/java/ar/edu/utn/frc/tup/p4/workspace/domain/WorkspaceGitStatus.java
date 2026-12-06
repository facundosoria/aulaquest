package ar.edu.utn.frc.tup.p4.workspace.domain;

import java.time.Instant;

/**
 * Outcome of the Git workspace pre-flight check of a course.
 * @param authorized whether the provider accepted the installation credentials
 * @param organization the organization the check resolved
 * @param installationId the installation id, or null when it could not be resolved
 * @param checkedAt the instant the check ran
 * @param detail a human readable description of the outcome
 */
public record WorkspaceGitStatus(boolean authorized, String organization, Long installationId,
        Instant checkedAt, String detail) {
}
