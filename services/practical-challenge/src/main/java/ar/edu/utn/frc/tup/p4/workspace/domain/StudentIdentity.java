package ar.edu.utn.frc.tup.p4.workspace.domain;

import ar.edu.utn.frc.tup.p4.workspace.domain.exception.StudentGitNotConfiguredException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.StudentIdentityUnavailableException;

/**
 * Author identity snapshot resolved when an attempt opens.
 * @param recordNumber the platform student record number
 * @param githubLogin the linked GitHub login
 * @param githubEmail the linked or attributed GitHub email
 * @param githubId the stable GitHub account identifier
 */
public record StudentIdentity(String recordNumber, String githubLogin, String githubEmail, String githubId) {

    /**
     * Resolves the authoritative record number. A missing Git account is not a
     * dependency failure: it is classified by
     * {@link #requireConfiguredFor(GitProviderType)} against the provider of the
     * course.
     */
    public static StudentIdentity of(String recordNumber, String githubLogin, String githubEmail, String githubId) {
        if (recordNumber == null || recordNumber.isBlank()) {
            throw new StudentIdentityUnavailableException("The student record number is unavailable");
        }
        return new StudentIdentity(recordNumber, githubLogin, githubEmail, githubId);
    }

    /**
     * Verifies the Git account of this student for the course provider.
     * @param provider the provider of the course
     * @return this identity when it is configured for the provider
     */
    public StudentIdentity requireConfiguredFor(GitProviderType provider) {
        if (provider == GitProviderType.GITHUB
                && (githubLogin == null || githubLogin.isBlank()
                || githubEmail == null || githubEmail.isBlank())) {
            throw new StudentGitNotConfiguredException(provider);
        }
        return this;
    }
}
