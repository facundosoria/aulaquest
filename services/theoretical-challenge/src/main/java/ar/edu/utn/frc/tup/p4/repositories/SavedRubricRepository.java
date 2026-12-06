package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.SavedRubricEntity;
import ar.edu.utn.frc.tup.p4.models.LibraryKind;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

/**
 * D24 T-R4 - Las rubricas de la biblioteca de cada curso.
 */
@Repository
public interface SavedRubricRepository extends NoDeleteRepository<SavedRubricEntity, UUID> {

    /**
     * Una rubrica viva del curso. Una de otro curso u organizacion no aparece, igual que una inexistente.
     *
     * @param id             la rubrica
     * @param organizationId la organizacion del contexto validado
     * @param courseCohortId el curso
     * @param kind           criterio o penalizacion: uno del otro tipo no aparece
     * @return la rubrica, o vacio
     */
    Optional<SavedRubricEntity> findByIdAndOrganizationIdAndCourseCohortIdAndKindAndDeletedAtIsNull(
            UUID id, UUID organizationId, UUID courseCohortId, LibraryKind kind);

    /**
     * Bloquea la rubrica para numerar su version siguiente.
     *
     * @param id la rubrica
     * @return la rubrica bloqueada, o vacio
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from SavedRubricEntity r where r.id = :id")
    Optional<SavedRubricEntity> lockForEdit(@Param("id") UUID id);
}
