package ar.edu.utn.frc.tup.p4.shared.persistence.repository;

import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Provides the future persistence operations for challenges.
 */
// PMD CommentSize choca con Checkstyle, que exige un @param por
// parametro. Se documenta igual y se silencia solo esta regla.
@SuppressWarnings("PMD.CommentSize")
public interface ChallengeRepository
        extends JpaRepository<ChallengeEntity, UUID>, ChallengeListQueries {

    /** Serializes lifecycle, academic edits, and content confirmation in their caller transaction.
     * @param id challenge identity
     * @return locked challenge, when present
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT c FROM ChallengeEntity c WHERE c.id = :id")
    Optional<ChallengeEntity> findByIdForUpdate(@Param("id") UUID id);

    /** Locks a row only inside the authenticated organization.
     * @param id resource identity
     * @param organizationId authenticated organization
     * @return locked row, or empty for a missing or foreign resource
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT row FROM ChallengeEntity row WHERE row.id = :id AND row.organizationId = :organizationId")
    Optional<ChallengeEntity> findByIdAndOrganizationIdForUpdate(@Param("id") UUID id,
            @Param("organizationId") UUID organizationId);

    /** Drafts awaiting publication that are not waiting for a retry, oldest first.
     * The opening date does not filter them: content is authored by another service and may be
     * confirmed after the opening date, or with no date at all.
     * @param status status to match, always DRAFT
     * @param now current time in the application zone
     * @param page batch bound
     * @return identities ready to be checked
     */
    @Query("SELECT c.id FROM ChallengeEntity c WHERE c.status = :status AND c.autoPublish = true "
            + "AND (c.openingRetryAt IS NULL OR c.openingRetryAt <= :now) "
            + "ORDER BY COALESCE(c.openingRetryAt, c.createdAt)")
    List<UUID> findDueForPublication(@Param("status") ChallengeStatus status, @Param("now") LocalDateTime now,
            Pageable page);

    /**
     * Published, non-archived challenges of one organization's catalog (G09-HU10), newest first.
     * The id breaks ties so pages never overlap or skip a challenge (issue #516).
     *
     * @param organizationId owning organization
     * @param status challenge status to filter by
     * @param pageable pagination parameters
     * @return page of catalog challenges
     */
    Page<ChallengeEntity> findByOrganizationIdAndStatusAndArchivedAtIsNullOrderByCreatedAtDescIdDesc(
            UUID organizationId, ChallengeStatus status, Pageable pageable);

    /** Reads published challenges by identity with their current version, in one query.
     * @param ids identities to look up
     * @param status status to match, always PUBLISHED
     * @return matching challenges with their current versions
     */
    @Query("SELECT new ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeListing(c, v) "
            + "FROM ChallengeEntity c, ChallengeVersionEntity v "
            + "WHERE c.id IN :ids AND c.status = :status AND v.challengeId = c.id "
            + "AND v.versionNumber = c.currentVersion")
    List<ChallengeListing> findPublishedByIds(@Param("ids") Collection<UUID> ids,
            @Param("status") ChallengeStatus status);

    /** Returns whether a challenge has the requested type.
     * @param id challenge identifier
     * @param type expected challenge type
     * @return true if the challenge exists with that type
     */
    boolean existsByIdAndType(UUID id, ChallengeType type);
}
