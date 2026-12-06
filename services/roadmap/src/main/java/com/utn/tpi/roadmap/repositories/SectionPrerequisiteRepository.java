package com.utn.tpi.roadmap.repositories;

import com.utn.tpi.roadmap.entities.SectionPrerequisiteEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

/**
 * Aristas de prerrequisito entre unidades (secciones) del mismo roadmap.
 * Espejo de {@link NodePrerequisiteRepository} para nodos.
 */
public interface SectionPrerequisiteRepository extends JpaRepository<SectionPrerequisiteEntity, UUID> {

    /**
     * Prerrequisitos de una unidad.
     * @param sectionId unidad que los exige
     * @return las aristas encontradas
     */
    List<SectionPrerequisiteEntity> findBySectionId(UUID sectionId);

    /**
     * Prerrequisitos de varias unidades en una sola consulta (roadmap completo).
     * @param sectionIds unidades que los exigen
     * @return las aristas encontradas
     */
    List<SectionPrerequisiteEntity> findBySectionIdIn(Collection<UUID> sectionIds);

    /**
     * Todas las aristas de una unidad, también las dadas de baja.
     * Sirve para restaurar una: la restricción única de la tabla
     * incluye las dadas de baja, así que no se puede insertar de nuevo.
     * @param sectionId unidad que exige los prerrequisitos
     * @return las aristas vigentes y las dadas de baja
     */
    @Query(value = "SELECT * FROM section_prerequisite WHERE section_id = :sectionId", nativeQuery = true)
    List<SectionPrerequisiteEntity> findAllIncludingDeletedBySectionId(@Param("sectionId") UUID sectionId);

    /**
     * Aristas vigentes que tocan alguna de las unidades dadas, en cualquiera
     * de sus dos extremos: se dan de baja con la unidad que se va (HU-17).
     * @param sectionIds unidades dadas de baja
     * @return las aristas vigentes que las tocan
     */
    @Query(value = "SELECT * FROM section_prerequisite WHERE deleted_at IS NULL "
            + "AND (section_id IN (:sectionIds) OR prerequisite_section_id IN (:sectionIds))",
            nativeQuery = true)
    List<SectionPrerequisiteEntity> findActiveTouching(@Param("sectionIds") Collection<UUID> sectionIds);

    /**
     * Historial de aristas dadas de baja que tocan las unidades indicadas.
     * No determina cuáles son elegibles para restauración automática.
     * @param sectionIds unidades reactivadas
     * @return las aristas dadas de baja que las tocan
     */
    @Query(value = "SELECT * FROM section_prerequisite WHERE deleted_at IS NOT NULL "
            + "AND (section_id IN (:sectionIds) OR prerequisite_section_id IN (:sectionIds))",
            nativeQuery = true)
    List<SectionPrerequisiteEntity> findDeletedTouching(@Param("sectionIds") Collection<UUID> sectionIds);

    /**
     * Bajas coordinadas pendientes cuyas dos unidades ya están activas.
     * @param sectionIds unidades recién restauradas
     * @return aristas que pueden volver sin anticiparse al otro extremo
     */
    @Query(value = "SELECT p.* FROM section_prerequisite p WHERE p.deleted_at IS NOT NULL "
            + "AND p.deleted_with_section_id IS NOT NULL "
            + "AND (p.section_id IN (:sectionIds) OR p.prerequisite_section_id IN (:sectionIds)) "
            + "AND EXISTS (SELECT 1 FROM section s WHERE s.id = p.section_id AND s.deleted_at IS NULL) "
            + "AND EXISTS (SELECT 1 FROM section s WHERE s.id = p.prerequisite_section_id AND s.deleted_at IS NULL)",
            nativeQuery = true)
    List<SectionPrerequisiteEntity> findRestorableTouching(@Param("sectionIds") Collection<UUID> sectionIds);
}
