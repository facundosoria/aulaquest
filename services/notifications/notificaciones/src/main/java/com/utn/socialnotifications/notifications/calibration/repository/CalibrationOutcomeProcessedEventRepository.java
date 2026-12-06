package com.utn.socialnotifications.notifications.calibration.repository;

import com.utn.socialnotifications.notifications.calibration.model.CalibrationOutcomeProcessedEvent;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

/**
 * Filas de idempotencia del listener de avisos de calibración al docente.
 */
@Repository
public interface CalibrationOutcomeProcessedEventRepository
        extends JpaRepository<CalibrationOutcomeProcessedEvent, UUID> {
}
