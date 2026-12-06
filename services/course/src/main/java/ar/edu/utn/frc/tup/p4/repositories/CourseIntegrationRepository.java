package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.CourseIntegration;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Spring Data repository for Course Integration entities.
 */
@Repository
public interface CourseIntegrationRepository extends JpaRepository<CourseIntegration, UUID> {

    /**
     * Finds an active integration for a cohort and specific provider type.
     *
     * @param courseCohortId Course Cohort identifier
     * @param providerType external provider type (e.g. GITHUB)
     * @return active integration if present
     */
    Optional<CourseIntegration> findByCourseCohortIdAndProviderTypeAndActiveTrue(
            UUID courseCohortId, String providerType);

    /**
     * Finds all active integrations for a Course Cohort.
     *
     * @param courseCohortId Course Cohort identifier
     * @return list of active integrations
     */
    List<CourseIntegration> findAllByCourseCohortIdAndActiveTrue(UUID courseCohortId);

    /**
     * Checks whether an active integration exists for a cohort and provider type.
     *
     * @param courseCohortId Course Cohort identifier
     * @param providerType external provider type
     * @return true if an active integration exists
     */
    boolean existsByCourseCohortIdAndProviderTypeAndActiveTrue(
            UUID courseCohortId, String providerType);
}
