package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.CohortGroup;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Persistence access for cohort groups referenced by restrictions. */
@Repository
public interface CohortGroupRepository extends JpaRepository<CohortGroup, UUID> {

    /**
     * Lists the active groups of a cohort in display order.
     *
     * @param courseCohortId cohort identifier
     * @return active groups ordered by name
     */
    List<CohortGroup> findAllByCourseCohortIdAndActiveTrueOrderByNameAsc(UUID courseCohortId);

    /**
     * Checks whether the cohort already has an active group with the same name.
     *
     * @param courseCohortId cohort identifier
     * @param name normalized group name
     * @return true when the active name is already in use
     */
    boolean existsByCourseCohortIdAndNameIgnoreCaseAndActiveTrue(UUID courseCohortId, String name);

    /**
     * Checks whether another active group in the cohort already has the same name.
     *
     * @param courseCohortId cohort identifier
     * @param name normalized group name
     * @param id group identifier to exclude
     * @return true when another active group uses the name
     */
    boolean existsByCourseCohortIdAndNameIgnoreCaseAndIdNotAndActiveTrue(UUID courseCohortId, String name, UUID id);

    /**
     * Finds an active group by its identifier and cohort identifier.
     *
     * @param id group identifier
     * @param courseCohortId cohort identifier
     * @return optional containing the group if found and active
     */
    Optional<CohortGroup> findByIdAndCourseCohortIdAndActiveTrue(UUID id, UUID courseCohortId);

    /**
     * Loads active groups in one query for atomic restriction validation.
     *
     * @param ids requested group identifiers
     * @return active groups matching the identifiers
     */
    List<CohortGroup> findAllByIdInAndActiveTrue(Collection<UUID> ids);

    /**
     * Counts the active groups of a cohort.
     *
     * @param courseCohortId cohort identifier
     * @return number of active groups
     */
    long countByCourseCohortIdAndActiveTrue(UUID courseCohortId);
}
