package com.utn.socialnotifications.bienestar.repository;

import com.utn.socialnotifications.bienestar.model.WellbeingConfig;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Repository for the wellbeing configuration row.
 */
public interface WellbeingConfigRepository extends JpaRepository<WellbeingConfig, Short> {
}
