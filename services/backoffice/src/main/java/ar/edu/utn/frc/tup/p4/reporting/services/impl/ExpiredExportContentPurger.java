package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.reporting.repositories.ExportJobRepository;
import ar.edu.utn.frc.tup.p4.reporting.services.access.ReportScope;
import ar.edu.utn.frc.tup.p4.reporting.services.access.TenantContext;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/**
 * Purges expired export files before the API returns 410.
 */
@Service
@RequiredArgsConstructor
public class ExpiredExportContentPurger {

    /** Export jobs. */
    private final ExportJobRepository exportJobRepository;

    /** Applies organization row-level security. */
    private final TenantContext tenantContext;

    /**
     * Purges one expired job under its owning organization.
     *
     * @param jobId job identifier
     * @param organizationId owner organization
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void purge(UUID jobId, UUID organizationId) {
        tenantContext.apply(ReportScope.forOrganization(organizationId));
        exportJobRepository.purgeExpiredJobContent(jobId);
    }
}
