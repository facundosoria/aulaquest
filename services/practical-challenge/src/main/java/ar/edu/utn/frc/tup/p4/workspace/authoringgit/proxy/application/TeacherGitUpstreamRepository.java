package ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.application;

import java.util.Objects;

/**
 * Canonical upstream repository of a challenge with its server-side credential.
 * The URL and the token never reach the client and are omitted from text forms.
 *
 * @param gitUrl canonical repository URL
 * @param authorization server-side Basic authorization value
 */
public record TeacherGitUpstreamRepository(String gitUrl, String authorization) {

    /** Keeps the values non-null. */
    public TeacherGitUpstreamRepository {
        Objects.requireNonNull(gitUrl, "gitUrl");
        Objects.requireNonNull(authorization, "authorization");
    }

    @Override
    public String toString() {
        return "TeacherGitUpstreamRepository[redacted]";
    }
}
