package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.infrastructure;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

/**
 * Persistence of the private teacher Git credential groups.
 */
@SuppressWarnings({"PMD.CommentSize"})
public interface TeacherGitCredentialGroupJpaRepository
        extends JpaRepository<TeacherGitCredentialGroupEntity, UUID> {

    /**
     * Finds a live group of the caller inside the organization.
     * @param id the group id
     * @param organizationId the trusted organization
     * @param ownerUserId the professor id
     * @return the group, or empty when it is foreign, absent or deleted
     */
    Optional<TeacherGitCredentialGroupEntity> findByIdAndOrganizationIdAndOwnerUserIdAndDeletedAtIsNull(
            UUID id, UUID organizationId, String ownerUserId);

    /**
     * Finds a group of the caller whether it is live or archived.
     * @param id the group id
     * @param organizationId the trusted organization
     * @param ownerUserId the professor id
     * @return the group, or empty when it is foreign or absent
     */
    Optional<TeacherGitCredentialGroupEntity> findByIdAndOrganizationIdAndOwnerUserId(
            UUID id, UUID organizationId, String ownerUserId);

    /**
     * Tells whether the caller already owns a live group with that name, ignoring case.
     * @param organizationId the trusted organization
     * @param ownerUserId the professor id
     * @param name the trimmed name
     * @return {@code true} when the live name is taken
     */
    boolean existsByOrganizationIdAndOwnerUserIdAndNameIgnoreCaseAndDeletedAtIsNull(
            UUID organizationId, String ownerUserId, String name);

    /**
     * Finds a live group by case-insensitive name.
     * @param organizationId the trusted organization
     * @param ownerUserId the professor id
     * @param name the trimmed name
     * @return the group, or empty when no live group has that name
     */
    Optional<TeacherGitCredentialGroupEntity> findFirstByOrganizationIdAndOwnerUserIdAndNameIgnoreCaseAndDeletedAtIsNull(
            UUID organizationId, String ownerUserId, String name);

    /**
     * Pages the live groups of the caller with an optional name search.
     * @param organizationId the trusted organization
     * @param ownerUserId the professor id
     * @param q optional case-insensitive search pattern, already escaped and lowered
     * @param pageable page and stable sort
     * @return the page of groups
     */
    @Query("select g from TeacherGitCredentialGroupEntity g "
            + "where g.organizationId = :organizationId and g.ownerUserId = :ownerUserId "
            + "and g.deletedAt is null and (:q is null or lower(g.name) like :q escape '\\')")
    Page<TeacherGitCredentialGroupEntity> search(@Param("organizationId") UUID organizationId,
            @Param("ownerUserId") String ownerUserId, @Param("q") String q, Pageable pageable);

    /**
     * Counts the live groups of the caller in the organization.
     * @param organizationId the trusted organization
     * @param ownerUserId the professor id
     * @return the number of live groups
     */
    long countByOrganizationIdAndOwnerUserIdAndDeletedAtIsNull(UUID organizationId, String ownerUserId);
}
