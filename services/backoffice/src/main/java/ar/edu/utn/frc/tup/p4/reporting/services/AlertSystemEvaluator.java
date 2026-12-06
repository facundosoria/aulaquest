package ar.edu.utn.frc.tup.p4.reporting.services;

import ar.edu.utn.frc.tup.p4.reporting.dtos.alerts.AlertResponseDto;

import java.util.List;
import java.util.UUID;

/**
 * System-level evaluator processing enabled alert thresholds across courses.
 * Executes outside authenticated user scopes using isolated course transactions.
 */
public interface AlertSystemEvaluator {

    /**
     * Evaluates all enabled, non-deleted alert thresholds against
     * analytical read models.
     *
     * @return list of generated or updated alert responses
     */
    List<AlertResponseDto> evaluateAll();

    /**
     * Evaluates enabled, non-deleted thresholds for one organization.
     *
     * @param organizationId organization whose thresholds and reports are evaluated
     * @return list of generated or updated alert responses for that organization
     */
    List<AlertResponseDto> evaluateOrganization(UUID organizationId);
}
