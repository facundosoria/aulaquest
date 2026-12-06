package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.CourseContentImportRef;
import ar.edu.utn.frc.tup.p4.entities.CourseContentImportRefId;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Idempotency records of materials created for a course import.
 */
public interface CourseContentImportRefRepository
        extends JpaRepository<CourseContentImportRef, CourseContentImportRefId> {
}
