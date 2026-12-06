package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.SavedCriterionEntity;
import ar.edu.utn.frc.tup.p4.models.LibraryKind;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

/**
 * D24 T-R4 - Los criterios sueltos de la biblioteca de cada curso.
 */
@Repository
public interface SavedCriterionRepository extends NoDeleteRepository<SavedCriterionEntity, UUID> {

    /**
     * Un criterio vivo del curso. Uno de otro curso u organizacion no aparece, igual que uno inexistente.
     *
     * @param id             el criterio
     * @param organizationId la organizacion del contexto validado
     * @param courseCohortId el curso
     * @param kind           criterio o penalizacion: uno del otro tipo no aparece
     * @return el criterio, o vacio
     */
    Optional<SavedCriterionEntity> findByIdAndOrganizationIdAndCourseCohortIdAndKindAndDeletedAtIsNull(
            UUID id, UUID organizationId, UUID courseCohortId, LibraryKind kind);

    /**
     * Bloquea el criterio para numerar su version siguiente: dos ediciones a la vez esperan en fila en lugar de
     * chocar con el indice unico de la version.
     *
     * @param id el criterio
     * @return el criterio bloqueado, o vacio
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from SavedCriterionEntity c where c.id = :id")
    Optional<SavedCriterionEntity> lockForEdit(@Param("id") UUID id);
}
