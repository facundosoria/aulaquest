package com.utn.tpi.roadmap.repositories;

import com.utn.tpi.roadmap.entities.HiddenRelationTypeEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

/**
 * Tipos de relación ocultos por roadmap (HU-65 CA3, T-65.5).
 */
public interface HiddenRelationTypeRepository extends JpaRepository<HiddenRelationTypeEntity, UUID> {

    /**
     * Tipos ocultos vigentes del roadmap.
     *
     * @param roadmapId roadmap
     * @return las filas vigentes
     */
    List<HiddenRelationTypeEntity> findByRoadmapId(UUID roadmapId);

    /**
     * Todas las filas del roadmap, también las dadas de baja, para restaurar
     * en vez de insertar (la restricción única de V38 las incluye).
     *
     * @param roadmapId roadmap
     * @return las filas vigentes y las dadas de baja
     */
    @Query(value = "SELECT * FROM roadmap_hidden_relation_type WHERE roadmap_id = :roadmapId", nativeQuery = true)
    List<HiddenRelationTypeEntity> findAllIncludingDeleted(@Param("roadmapId") UUID roadmapId);
}
