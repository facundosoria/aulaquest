package com.utn.tpi.roadmap.repositories;

import com.utn.tpi.roadmap.entities.CourseSettingsEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

/**
 * Ajustes vigentes por curso (HU-57), con el curso como clave.
 */
public interface CourseSettingsRepository extends JpaRepository<CourseSettingsEntity, UUID> {
}
