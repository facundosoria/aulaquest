package ar.edu.utn.frc.tup.p4.challenges.service;

import ar.edu.utn.frc.tup.p4.challenges.persistence.ChallengeWriteLock;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeStatus;
import ar.edu.utn.frc.tup.p4.shared.error.ArchivedChallengeConflictException;
import ar.edu.utn.frc.tup.p4.shared.error.ChallengeNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.error.ChallengeOwnershipException;
import ar.edu.utn.frc.tup.p4.shared.error.CourseAccessDeniedException;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.client.CourseAccessClient;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import ar.edu.utn.frc.tup.p4.platform.security.CurrentUser;
import ar.edu.utn.frc.tup.p4.shared.error.ChallengeWriteContentionException;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;

/**
 * Resolves challenge identity and the read and write rules of a challenge.
 *
 * <p>A challenge bound to a course cohort is readable by the cohort's active
 * teachers (PROFESSOR, PROFESSOR_READ_ONLY, GESTOR) and writable by its editors
 * (PROFESSOR, GESTOR). The author has no special standing there. A challenge
 * without a cohort belongs to its author. Admins pass every rule.
 */
// shortcut: GodClass suppressed; the class sat at the threshold before 01-H7/05-H5.
// Split the locked write path into its own component when it grows again.
@SuppressWarnings({"PMD.CommentSize", "PMD.GodClass"})
@Component
@RequiredArgsConstructor
public class ChallengeAccess {
    /** Cohort roles that may read a challenge. */
    private static final Set<String> READER_ROLES = Set.of("PROFESSOR", "PROFESSOR_READ_ONLY", "GESTOR");
    /** Cohort roles that may edit, publish, share and archive a challenge. */
    private static final Set<String> WRITER_ROLES = Set.of("PROFESSOR", "GESTOR");

    /** Stable challenge identities. */
    private final ChallengeRepository challenges;
    /** Bounded writer locks and transaction telemetry. */
    private final ChallengeWriteLock writes;
    /** Courses lookup of teaching roles inside a cohort. */
    private final CourseAccessClient courses;
    /** Request-scoped memo of Courses answers; absent outside an HTTP request. */
    private final ObjectProvider<CohortRoleMemo> memo;

    /** What the caller may do with a challenge. */
    private enum Grant {
        /** No access. */
        NONE,
        /** May read only. */
        READ,
        /** May read and write. */
        WRITE
    }

    /** Resolves an identity without imposing ownership on catalog callers.
     * @param id identity
     * @return stored challenge
     */
    public ChallengeEntity find(UUID id) {
        return challenges.findById(id).orElseThrow(() -> new ChallengeNotFoundException(id));
    }

    /** Locks an identity before inspecting mutable lifecycle or academic state.
     * @param id identity
     * @return locked challenge
     */
    public ChallengeEntity findForUpdate(UUID id) {
        return findForUpdateIfPresent(id).orElseThrow(() -> new ChallengeNotFoundException(id));
    }

    /** Locks a challenge through the common bounded-wait policy.
     * @param id challenge identity
     * @return locked identity if still present
     */
    public Optional<ChallengeEntity> findForUpdateIfPresent(UUID id) {
        return writes.acquire(id);
    }

    /** Resolves an identity the caller may read.
     * @param id identity
     * @param user authenticated user
     * @return readable challenge
     */
    public ChallengeEntity readable(UUID id, CurrentUser user) {
        return requireReadable(find(id), user);
    }

    /** Resolves an identity the caller may write, without locking it.
     * @param id identity
     * @param user authenticated user
     * @return writable challenge
     */
    public ChallengeEntity writable(UUID id, CurrentUser user) {
        return requireWritable(find(id), user);
    }

    /** Locks an identity the caller may write, for a lifecycle or sharing change.
     * @param id identity
     * @param user authenticated user
     * @return locked writable challenge
     */
    public ChallengeEntity writableForUpdate(UUID id, CurrentUser user) {
        ChallengeEntity observed = writable(id, user);
        UUID organization = observed.getOrganizationId();
        UUID author = observed.getAuthorId();
        String cohort = observed.getCourseCohortId();
        // Lock only a row of the caller's organization (05-H5).
        ChallengeEntity locked = writes.acquire(id, user.organizationId())
                .orElseThrow(() -> new ChallengeNotFoundException(id));
        // Courses grants are a preflight snapshot; never refresh them while holding the row lock.
        if (!locked.hasOwnership(organization, author, cohort)) {
            throw new ChallengeWriteContentionException(null);
        }
        return locked;
    }

    /** Rejects archive edits after checking write access.
     * @param id identity
     * @param user editor
     * @return editable challenge
     */
    public ChallengeEntity editable(UUID id, CurrentUser user) {
        ChallengeEntity challenge = writableForUpdate(id, user);
        if (challenge.getStatus() == ChallengeStatus.ARCHIVED) {
            throw new ArchivedChallengeConflictException(id);
        }
        return challenge;
    }

    /** Resolves an identity visible to this user: one of their organization.
     * @param id identity
     * @param user authenticated user
     * @return challenge of the user's organization
     */
    public ChallengeEntity visible(UUID id, CurrentUser user) {
        return requireOrganization(find(id), user);
    }

    /** Checks read access to a loaded challenge.
     * @param challenge loaded challenge
     * @param user authenticated user
     * @return the same challenge
     */
    public ChallengeEntity requireReadable(ChallengeEntity challenge, CurrentUser user) {
        requireOrganization(challenge, user);
        if (grantOf(challenge, user) == Grant.NONE) {
            // The same answer a foreign author's challenge always got.
            throw new ChallengeOwnershipException(challenge.getId());
        }
        return challenge;
    }

    /** Checks write access to a loaded challenge.
     * A read-only teacher is refused with 403.
     * @param challenge loaded challenge
     * @param user authenticated user
     * @return the same challenge
     */
    public ChallengeEntity requireWritable(ChallengeEntity challenge, CurrentUser user) {
        requireOrganization(challenge, user);
        Grant grant = grantOf(challenge, user);
        if (grant == Grant.NONE) {
            throw new ChallengeOwnershipException(challenge.getId());
        }
        if (grant == Grant.READ) {
            throw new CourseAccessDeniedException("User may read the course cohort but not change its challenges");
        }
        return challenge;
    }

    /**
     * Whether the caller reads a course cohort. Admins always do.
     *
     * @param courseCohortId course cohort identifier, in canonical text
     * @param user authenticated user
     * @return {@code true} when the caller may read the cohort
     */
    public boolean readsCohort(String courseCohortId, CurrentUser user) {
        return user.admin()
                || cohortRole(UUID.fromString(courseCohortId), user).map(READER_ROLES::contains).orElse(false);
    }

    /**
     * Whether the caller may author content inside a course cohort: PROFESSOR or
     * GESTOR with an active assignment. A read-only teacher and a stranger may not.
     * Admins always may.
     *
     * @param courseCohortId course cohort identifier, in canonical text
     * @param user authenticated user
     * @return {@code true} when the caller may edit the cohort's challenges
     */
    public boolean writesCohort(String courseCohortId, CurrentUser user) {
        return user.admin()
                || cohortRole(UUID.fromString(courseCohortId), user).map(WRITER_ROLES::contains).orElse(false);
    }

    /**
     * Whether the caller teaches a course cohort as PROFESSOR or GESTOR. Unlike
     * {@link #writesCohort}, an admin has no shortcut.
     *
     * @param courseCohortId course cohort identifier
     * @param user authenticated user
     * @return {@code true} only for an active PROFESSOR or GESTOR assignment
     */
    public boolean teachesCohort(UUID courseCohortId, CurrentUser user) {
        return cohortRole(courseCohortId, user).map(WRITER_ROLES::contains).orElse(false);
    }

    /**
     * Whether a course cohort exists in the caller's organization.
     *
     * @param courseCohortId course cohort identifier
     * @param user authenticated user
     * @return {@code true} when Courses finds the cohort in the user's organization
     */
    public boolean cohortInOrganization(UUID courseCohortId, CurrentUser user) {
        return courses.belongsToOrganization(courseCohortId, user.organizationId());
    }

    /**
     * Whether the caller may read a loaded challenge and its content.
     * Unlike {@link #requireReadable}, a foreign or unknown challenge answers false.
     *
     * @param challenge loaded challenge
     * @param user authenticated caller
     * @return {@code true} when the caller may read it
     */
    public boolean canReadContent(ChallengeEntity challenge, CurrentUser user) {
        return challenge.belongsTo(user.organizationId()) && grantOf(challenge, user) != Grant.NONE;
    }

    /**
     * Whether the caller may edit a loaded challenge.
     * Unlike {@link #requireWritable}, a read-only or foreign challenge answers false.
     *
     * @param challenge loaded challenge
     * @param user authenticated caller
     * @return {@code true} when the caller may write it
     */
    public boolean canEditContent(ChallengeEntity challenge, CurrentUser user) {
        return challenge.belongsTo(user.organizationId()) && grantOf(challenge, user) == Grant.WRITE;
    }

    /**
     * Rejects a cohort listing by a caller who does not read the cohort (403).
     *
     * @param courseCohortId course cohort to list, in canonical text
     * @param user authenticated user
     */
    public void requireCohortReader(String courseCohortId, CurrentUser user) {
        if (!readsCohort(courseCohortId, user)) {
            throw new CourseAccessDeniedException("User does not teach the requested course cohort");
        }
    }

    private ChallengeEntity requireOrganization(ChallengeEntity challenge, CurrentUser user) {
        if (!challenge.belongsTo(user.organizationId())) {
            // Another organization's challenge answers exactly like a missing one.
            throw new ChallengeNotFoundException(challenge.getId());
        }
        return challenge;
    }

    /**
     * Computes the grant once, so Courses is asked at most once per check.
     *
     * @param challenge loaded challenge
     * @param user authenticated user
     * @return the strongest grant the caller holds
     */
    private Grant grantOf(ChallengeEntity challenge, CurrentUser user) {
        if (user.admin()) {
            return Grant.WRITE;
        }
        if (challenge.getCourseCohortId() == null) {
            return challenge.getAuthorId().equals(user.id()) ? Grant.WRITE : Grant.NONE;
        }
        Optional<String> role = cohortRole(UUID.fromString(challenge.getCourseCohortId()), user);
        if (role.map(WRITER_ROLES::contains).orElse(false)) {
            return Grant.WRITE;
        }
        return role.map(READER_ROLES::contains).orElse(false) ? Grant.READ : Grant.NONE;
    }

    /**
     * Reads the caller's role in a cohort, memoized during an HTTP request.
     *
     * @param courseCohortId course cohort identifier
     * @param user authenticated user
     * @return the role of the active assignment, or empty when there is none
     */
    private Optional<String> cohortRole(UUID courseCohortId, CurrentUser user) {
        if (RequestContextHolder.getRequestAttributes() != null) {
            return memo.getObject().roleOf(user.id(), courseCohortId, user.organizationId());
        }
        return courses.activeTeachingRole(user.id(), courseCohortId, user.organizationId());
    }
}
