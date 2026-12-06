package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.AttendanceStudentNote;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Persistence of the general notes about the attendance of a student. */
@Repository
public interface AttendanceStudentNoteRepository extends JpaRepository<AttendanceStudentNote, UUID> {

    /**
     * Lists the notes of a cohort.
     *
     * @param courseCohortId Course Cohort identifier
     * @return the notes of its students
     */
    List<AttendanceStudentNote> findByCourseCohortId(UUID courseCohortId);

    /**
     * Finds the note of one student in a cohort.
     *
     * @param courseCohortId Course Cohort identifier
     * @param studentId student user identifier
     * @return the note, when there is one
     */
    Optional<AttendanceStudentNote> findByCourseCohortIdAndStudentId(UUID courseCohortId, UUID studentId);
}
