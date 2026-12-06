package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.StudentSectionCompletion;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

/** Persistence for manual section and subsection completion marks. */
@Repository
public interface StudentSectionCompletionRepository
        extends JpaRepository<StudentSectionCompletion, UUID> {

    /**
     * Finds the historical or active mark for one section and enrollment.
     * @param courseSectionId section or subsection identifier
     * @param enrollmentId student enrollment identifier
     * @return matching completion mark when it exists
     */
    Optional<StudentSectionCompletion> findByCourseSectionIdAndEnrollmentId(
            UUID courseSectionId, UUID enrollmentId);

    /**
     * Checks whether the student currently marked a section completed.
     * @param courseSectionId section or subsection identifier
     * @param enrollmentId student enrollment identifier
     * @return true when an active mark exists
     */
    boolean existsByCourseSectionIdAndEnrollmentIdAndActiveTrue(
            UUID courseSectionId, UUID enrollmentId);

    /**
     * Finds all active completion marks of an enrollment for listed sections.
     * @param courseSectionIds requested section identifiers
     * @param enrollmentId student enrollment identifier
     * @return active completion marks
     */
    List<StudentSectionCompletion> findByCourseSectionIdInAndEnrollmentIdAndActiveTrue(
            Collection<UUID> courseSectionIds, UUID enrollmentId);
}
