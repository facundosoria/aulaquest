package com.utn.tpi.roadmap.repositories;

import com.utn.tpi.roadmap.common.organization.OrganizationContext;
import com.utn.tpi.roadmap.entities.StudentGlobalAvatarEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Avatar global del alumno: uno solo por alumno.
 */
public interface StudentGlobalAvatarRepository extends JpaRepository<StudentGlobalAvatarEntity, UUID> {

    /**
     * Avatar global del alumno, si ya se guardo.
     * @param studentId alumno
     * @return el avatar, si existe
     */
    Optional<StudentGlobalAvatarEntity> findByStudentId(UUID studentId);

    /**
     * Avatares de los integrantes del podio en una sola consulta.
     * @param studentIds alumnos de los primeros puestos
     * @return configuraciones guardadas y vigentes
     */
    List<StudentGlobalAvatarEntity> findAllByStudentIdIn(Collection<UUID> studentIds);

    /**
     * Deja vigente el avatar global dado de baja: la restriccion unica incluye
     * las filas dadas de baja, asi que guardar de nuevo restaura la fila en
     * vez de insertar otra.
     * @param organizationId organización dueña del avatar
     * @param studentId alumno
     * @return filas restauradas (0 o 1)
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = "UPDATE student_global_avatar SET deleted_at = NULL "
            + "WHERE organization_id = :organizationId AND student_id = :studentId AND deleted_at IS NOT NULL",
            nativeQuery = true)
    int restoreForOrganization(@Param("organizationId") UUID organizationId, @Param("studentId") UUID studentId);

    /**
     * Restaura el avatar dado de baja en la organización actual.
     * @param studentId alumno
     * @return filas restauradas (0 o 1)
     */
    default int restore(UUID studentId) {
        return restoreForOrganization(OrganizationContext.requireCurrent(), studentId);
    }
}
