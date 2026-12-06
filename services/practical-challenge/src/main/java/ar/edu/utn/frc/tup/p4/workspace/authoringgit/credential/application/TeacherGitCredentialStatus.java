package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application;

import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.infrastructure.TeacherGitAuthorizationEntity;

import java.time.Instant;

/**
 * Derived status of a credential, with the precedence of the frozen contract:
 * revoked wins over expired, and a null deadline is never expired.
 */
public enum TeacherGitCredentialStatus {

    /** Usable: not revoked and either without deadline or before it. */
    ACTIVE,

    /** Not revoked and past its non-null deadline. */
    EXPIRED,

    /** Revoked, whatever its deadline says. */
    REVOKED;

    /**
     * Derives the status of a credential.
     * @param revokedAt revocation instant, null while not revoked
     * @param expiresAt deadline, null when it never expires
     * @param now server instant
     * @return the status
     */
    public static TeacherGitCredentialStatus of(Instant revokedAt, Instant expiresAt, Instant now) {
        if (revokedAt != null) {
            return REVOKED;
        }
        if (expiresAt != null && !expiresAt.isAfter(now)) {
            return EXPIRED;
        }
        return ACTIVE;
    }

    /**
     * Derives the status of an entity.
     * @param authorization the credential
     * @param now server instant
     * @return the status
     */
    public static TeacherGitCredentialStatus of(TeacherGitAuthorizationEntity authorization, Instant now) {
        return of(authorization.getRevokedAt(), authorization.getExpiresAt(), now);
    }
}
