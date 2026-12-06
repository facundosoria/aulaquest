package com.utn.tpi.roadmap.repositories;

import com.utn.tpi.roadmap.common.organization.OrganizationContext;
import com.utn.tpi.roadmap.entities.ProfessorCharacterEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Repositorio de personaje y diálogos del profesor.
 */
@SuppressWarnings("PMD.CommentSize")
public interface ProfessorCharacterRepository extends JpaRepository<ProfessorCharacterEntity, UUID> {

    /**
     * Personaje del profesor por su ID.
     * @param professorId ID del profesor
     * @return el personaje, si existe
     */
    Optional<ProfessorCharacterEntity> findByProfessorId(UUID professorId);

    /**
     * Personajes de un conjunto de profesores.
     * @param professorIds IDs de profesores
     * @return lista de personajes encontrados
     */
    List<ProfessorCharacterEntity> findByProfessorIdIn(Collection<UUID> professorIds);

    /**
     * Inserta o actualiza atómicamente el personaje
     * del profesor en la organización indicada.
     * Soporta concurrencia en PostgreSQL sin abortar la transacción.
     *
     * @param id identificador de la entidad si es inserción
     * @param organizationId organización dueña
     * @param professorId profesor
     * @param avatar JSON serializado del avatar
     * @param dialogues JSON serializado de los diálogos
     * @return filas afectadas
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = "INSERT INTO professor_character "
            + "(id, organization_id, professor_id, avatar, dialogues, created_at, updated_at, deleted_at) "
            + "VALUES (:id, :organizationId, :professorId, :avatar, :dialogues, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, NULL) "
            + "ON CONFLICT (organization_id, professor_id) DO UPDATE SET "
            + "avatar = EXCLUDED.avatar, "
            + "dialogues = EXCLUDED.dialogues, "
            + "updated_at = CURRENT_TIMESTAMP, "
            + "deleted_at = NULL",
            nativeQuery = true)
    int upsertForOrganization(@Param("id") UUID id,
                              @Param("organizationId") UUID organizationId,
                              @Param("professorId") UUID professorId,
                              @Param("avatar") String avatar,
                              @Param("dialogues") String dialogues);

    /**
     * Inserta o actualiza atómicamente el personaje
     * del profesor en la organización actual.
     *
     * @param professorId profesor
     * @param avatar JSON serializado del avatar
     * @param dialogues JSON serializado de los diálogos
     * @return filas afectadas
     */
    default int upsert(UUID professorId, String avatar, String dialogues) {
        return upsertForOrganization(UUID.randomUUID(), OrganizationContext.requireCurrent(),
                professorId, avatar, dialogues);
    }
}
