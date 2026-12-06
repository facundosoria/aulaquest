package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.CourseBase;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Persistence access for Course Base.
 */
public interface CourseBaseRepository extends JpaRepository<CourseBase, UUID> {

    /**
     * Finds an active Course Base by identifier.
     * @param id Course Base identifier
     * @return matching active Course Base, if present
     */
    Optional<CourseBase> findByIdAndActiveTrue(UUID id);

    /**
     * Lists active Course Bases owned by an institution.
     * @param institutionId institution identifier
     * @return matching active Course Bases
     */
    List<CourseBase> findAllByInstitutionIdAndActiveTrue(UUID institutionId);

    /**
     * Lists every Course Base owned by an institution, active or not.
     * @param institutionId institution identifier
     * @return matching Course Bases
     */
    List<CourseBase> findAllByInstitutionId(UUID institutionId);
}
