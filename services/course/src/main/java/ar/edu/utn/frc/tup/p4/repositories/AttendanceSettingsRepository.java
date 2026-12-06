package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.AttendanceSettings;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

/** Persistence of the attendance settings, one row per Course Cohort. */
@Repository
public interface AttendanceSettingsRepository extends JpaRepository<AttendanceSettings, UUID> {

    /**
     * Finds the settings of a cohort.
     *
     * @param courseCohortId Course Cohort identifier
     * @return the settings when they were already created
     */
    Optional<AttendanceSettings> findByCourseCohortId(UUID courseCohortId);
}
