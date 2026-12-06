package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.CourseCohortParameterOverride;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Repository for cohort-specific COURSE parameter overrides. */
@Repository
@SuppressWarnings("PMD.CommentRequired")
public interface CourseCohortParameterOverrideRepository
        extends JpaRepository<CourseCohortParameterOverride, UUID> {

    List<CourseCohortParameterOverride> findAllByCourseCohortId(UUID courseCohortId);

    /** Reads overrides after the parent cohort has been locked. */
    @Query("SELECT override FROM CourseCohortParameterOverride override "
            + "WHERE override.courseCohortId = :cohortId")
    List<CourseCohortParameterOverride> findAllForCohort(@Param("cohortId") UUID cohortId);

    Optional<CourseCohortParameterOverride> findByCourseCohortIdAndParamKey(
            UUID courseCohortId, String paramKey);
}
