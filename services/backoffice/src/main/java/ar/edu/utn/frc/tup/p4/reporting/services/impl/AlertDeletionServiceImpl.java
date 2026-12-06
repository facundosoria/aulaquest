package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.configs.OrganizationContext;
import ar.edu.utn.frc.tup.p4.common.exceptions.ResourceNotFoundException;
import ar.edu.utn.frc.tup.p4.common.exceptions.BackofficeErrorCode;
import ar.edu.utn.frc.tup.p4.reporting.repositories.AlertRepository;
import ar.edu.utn.frc.tup.p4.reporting.entities.Alert;
import ar.edu.utn.frc.tup.p4.reporting.services.AlertDeletionService;
import ar.edu.utn.frc.tup.p4.reporting.services.access.ReportScopeResolver;
import ar.edu.utn.frc.tup.p4.reporting.services.audit.AlertAuditor;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.Map;

/** Handles logical removal separately from periodic metric evaluation. */
@Service
@RequiredArgsConstructor
public class AlertDeletionServiceImpl implements AlertDeletionService {

    /** Alert persistence and atomic removal command. */
    private final AlertRepository alertRepository;

    /** Applies the authenticated administrator's database scope. */
    private final ReportScopeResolver reportScopeResolver;

    /** Records successful logical deletion in the business transaction. */
    private final AlertAuditor alertAuditor;

    /** {@inheritDoc} */
    @Override
    @Transactional
    public void deleteAlert(final UUID alertId) {
        reportScopeResolver.resolve(null);
        if (alertId == null) {
            throw new IllegalArgumentException("Alert ID must not be null");
        }
        final UUID organizationId = OrganizationContext.requireOrganizationId();
        final Alert alert = alertRepository.findById(alertId)
                .filter(candidate -> organizationId.equals(candidate.getOrganizationId()))
                .orElseThrow(() -> alertNotFound(alertId));
        if (alertRepository.markDeleted(alertId, organizationId,
                OffsetDateTime.now(ZoneOffset.UTC)) == 0) {
            throw alertNotFound(alertId);
        }
        alertAuditor.deleted(alert);
    }

    /** Preserves the existing error contract for missing or removed alerts.
     * @param alertId requested identifier
     * @return not-found exception with the stable alert error code
     */
    private ResourceNotFoundException alertNotFound(final UUID alertId) {
        return new ResourceNotFoundException(BackofficeErrorCode.BACKOFFICE_ALERT_NOT_FOUND,
                Map.of("alert_id", String.valueOf(alertId)),
                "Alert not found with ID: " + alertId);
    }
}
