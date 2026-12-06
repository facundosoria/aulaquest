package ar.edu.utn.frc.tup.p4.repositories;

import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.Lock;
import jakarta.persistence.LockModeType;
import ar.edu.utn.frc.tup.p4.entities.ChestEntity;
import ar.edu.utn.frc.tup.p4.models.enums.ChestStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;
import java.util.Optional;

/**
 * Repository of chests ({@link ChestEntity}, US-12002). Lookups ignore
 * logically deleted chests. The professor's paged list goes through
 * {@link ChestListSpecification} (name search, US-14145).
 */
@Repository
public interface ChestRepository extends JpaRepository<ChestEntity, Long>, JpaSpecificationExecutor<ChestEntity> {

    /**
     * Finds a non-deleted chest of a course.
     *
     * @param organizationId organization of the caller
     * @param id chest identifier
     * @param courseId course cohort identifier
     * @return the chest, or empty when it does not exist, is deleted or
     *         belongs to another course
     */
    Optional<ChestEntity> findByOrganizationIdAndIdAndCourseIdAndDeletedFalse(UUID organizationId,
            Long id, String courseId);

    /**
     * Finds and locks a non-deleted chest of a course for a purchase
     * (US-12004 T04): concurrent purchases of the chest wait, so the limit is
     * counted and the prizes are drawn one purchase at a time.
     *
     * @param organizationId organization of the caller
     * @param id chest identifier
     * @param courseId course cohort identifier
     * @return the locked chest, or empty when it does not exist, is deleted or
     *         belongs to another course or organization
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT c FROM ChestEntity c WHERE c.organizationId = :organizationId AND c.id = :id "
            + "AND c.courseId = :courseId AND c.deleted = false")
    Optional<ChestEntity> findForUpdate(@Param("organizationId") UUID organizationId, @Param("id") Long id,
            @Param("courseId") String courseId);

    /**
     * Lists the non-deleted chests of a course, in any status.
     *
     * @param organizationId organization of the caller
     * @param courseId course cohort identifier
     * @return chests of the course
     */
    List<ChestEntity> findByOrganizationIdAndCourseIdAndDeletedFalse(UUID organizationId, String courseId);

    /**
     * Lists the non-deleted chests of a course in one status, oldest id
     * first (the student's listing, US-12003 T02).
     *
     * @param organizationId organization of the caller
     * @param courseId course cohort identifier
     * @param status status to include
     * @return chests of the course
     */
    List<ChestEntity> findByOrganizationIdAndCourseIdAndStatusAndDeletedFalseOrderByIdAsc(UUID organizationId,
            String courseId, ChestStatus status);
}
