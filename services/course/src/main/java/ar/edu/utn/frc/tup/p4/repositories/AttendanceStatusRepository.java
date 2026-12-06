package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.AttendanceStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Persistence of the attendance statuses of a Course Cohort. */
@Repository
public interface AttendanceStatusRepository extends JpaRepository<AttendanceStatus, UUID> {

    /**
     * Lists every status of a cohort, active or not, in legend order.
     *
     * @param courseCohortId Course Cohort identifier
     * @return the statuses of the cohort
     */
    List<AttendanceStatus> findByCourseCohortIdOrderBySortOrderAscCreatedDatetimeAsc(UUID courseCohortId);

    /**
     * Finds a status of a cohort by identifier.
     *
     * @param id status identifier
     * @param courseCohortId Course Cohort identifier
     * @return the status when it belongs to the cohort
     */
    Optional<AttendanceStatus> findByIdAndCourseCohortId(UUID id, UUID courseCohortId);

    /**
     * Counts every status of a cohort, active or not.
     *
     * @param courseCohortId Course Cohort identifier
     * @return number of statuses
     */
    long countByCourseCohortId(UUID courseCohortId);

    /**
     * Tells whether a cohort already uses a status code.
     *
     * @param courseCohortId Course Cohort identifier
     * @param code status code
     * @return true when the code is taken
     */
    boolean existsByCourseCohortIdAndCode(UUID courseCohortId, String code);
}
