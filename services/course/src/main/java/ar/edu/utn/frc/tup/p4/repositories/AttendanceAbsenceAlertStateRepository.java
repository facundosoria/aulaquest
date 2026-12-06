package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.AttendanceAbsenceAlertState;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

/** Persistence of the absence alert state of the students of a cohort. */
@Repository
public interface AttendanceAbsenceAlertStateRepository extends JpaRepository<AttendanceAbsenceAlertState, UUID> {

    /**
     * Lists the stored states of a cohort.
     *
     * @param courseCohortId Course Cohort identifier
     * @return the states of its students
     */
    List<AttendanceAbsenceAlertState> findByCourseCohortId(UUID courseCohortId);
}
