package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.EvaluationProfileEntity;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

/**
 * JPA repository for {@link EvaluationProfileEntity}.
 */
public interface EvaluationProfileJpaRepository extends JpaRepository<EvaluationProfileEntity, UUID> {

    /**
     * Finds the newest active version of a profile.
     * @param name the profile's name
     * @return the profile, or empty if there is no active one with that name
     */
    Optional<EvaluationProfileEntity> findFirstByNameAndActiveTrueOrderByVersionDesc(String name);

    /**
     * Finds one exact version of a profile, whether or not it is active.
     * @param name the profile's name
     * @param version the profile's version
     * @return the profile, or empty if that version does not exist
     */
    Optional<EvaluationProfileEntity> findByNameAndVersion(String name, int version);

    /**
     * Published active presets, ordered for latest-version selection.
     * Challenge-owned and library profiles are not presets.
     * @return the active preset versions, ordered by name and descending version
     */
    @Query("select p from EvaluationProfileEntity p where p.ownerChallengeId is null "
            + "and p.ownerProfessorId is null and p.active = true order by p.name asc, p.version desc")
    java.util.List<EvaluationProfileEntity> findAllByOwnerChallengeIdIsNullAndActiveTrueOrderByNameAscVersionDesc();

    /**
     * Exact public preset reference, never a challenge or library profile.
     * @param name the preset name
     * @param version the preset version
     * @return the published preset, or empty if it does not exist
     */
    @Query("select p from EvaluationProfileEntity p where p.name = :name and p.version = :version "
            + "and p.ownerChallengeId is null and p.ownerProfessorId is null")
    Optional<EvaluationProfileEntity> findByNameAndVersionAndOwnerChallengeIdIsNull(@Param("name") String name,
            @Param("version") int version);

    /**
     * Latest historical custom version, including versions no longer selected.
     * @param challengeId the challenge that owns the custom profile
     * @return the latest custom version, or empty if the challenge has none
     */
    Optional<EvaluationProfileEntity> findFirstByOwnerChallengeIdOrderByVersionDesc(String challengeId);

    /**
     * Active library profiles of one professor.
     * @param professorId the owner
     * @return the profiles, ordered by display name
     */
    java.util.List<EvaluationProfileEntity> findAllByOwnerProfessorIdAndActiveTrueOrderByLibraryNameAsc(
            String professorId);

    /**
     * Takes the row lock of a library profile of one professor. Selecting
     * and retiring both take it, so they serialize on the profile. Native
     * because Hibernate cannot lock a loaded immutable entity.
     * @param id the exact profile identifier
     * @param professorId the owner
     * @return the owner of the locked profile, or empty if missing or someone else's
     */
    @Query(value = "select owner_professor_id from evaluation_profiles "
            + "where evaluation_profile_id = :id and owner_professor_id = :owner for update", nativeQuery = true)
    Optional<String> lockByIdAndOwnerProfessorId(@Param("id") UUID id, @Param("owner") String professorId);

    /**
     * Tells whether a professor has an active library profile with a name.
     * @param professorId the owner
     * @param libraryName the display name, compared ignoring case
     * @return true when the name is taken
     */
    boolean existsByOwnerProfessorIdAndLibraryNameIgnoreCaseAndActiveTrue(String professorId, String libraryName);

    /**
     * Retires a library profile. The entity is immutable, so the flag flips
     * with a direct update; attempts that pinned it keep resolving it.
     * @param id the exact profile identifier
     * @return the number of rows retired
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = "update evaluation_profiles set is_active = false where evaluation_profile_id = :id "
            + "and owner_professor_id is not null", nativeQuery = true)
    int deactivateLibraryProfile(@Param("id") UUID id);
}
