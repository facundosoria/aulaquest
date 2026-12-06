package ar.edu.utn.frc.tup.p4.reporting.services;

import ar.edu.utn.frc.tup.p4.reporting.dtos.alerts.AlertThresholdRequestDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.alerts.AlertThresholdResponseDto;

import java.util.List;
import java.util.UUID;

/**
 * Service interface managing configurable alert thresholds (HU14, Task #326).
 */
public interface AlertThresholdService {

    /**
     * Creates a new configurable alert threshold.
     *
     * @param request threshold configuration payload
     * @return created threshold response
     */
    AlertThresholdResponseDto createThreshold(AlertThresholdRequestDto request);

    /**
     * Updates an existing alert threshold.
     *
     * @param id threshold identifier
     * @param request updated threshold payload
     * @return updated threshold response
     */
    AlertThresholdResponseDto updateThreshold(UUID id, AlertThresholdRequestDto request);

    /**
     * Deletes an alert threshold by ID.
     *
     * @param id threshold identifier
     */
    void deleteThreshold(UUID id);

    /**
     * Retrieves an alert threshold by ID.
     *
     * @param id threshold identifier
     * @return threshold response
     */
    AlertThresholdResponseDto getThresholdById(UUID id);

    /**
     * Retrieves all thresholds, optionally filtered by course identifier.
     *
     * @param courseId optional course filter
     * @return list of threshold responses
     */
    List<AlertThresholdResponseDto> getThresholds(String courseId);
}
