package com.utn.tpi.roadmap.repositories;

import com.utn.tpi.roadmap.entities.ChestConfigEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

/**
 * Repositorio de configuración del cofre de recompensas por cohorte.
 */
public interface ChestConfigRepository extends JpaRepository<ChestConfigEntity, UUID> {

    /**
     * Busca la configuración de una cohorte.
     * @param courseCohortId ID de la cohorte
     * @return la configuración si fue creada
     */
    Optional<ChestConfigEntity> findByCourseCohortId(UUID courseCohortId);
}
