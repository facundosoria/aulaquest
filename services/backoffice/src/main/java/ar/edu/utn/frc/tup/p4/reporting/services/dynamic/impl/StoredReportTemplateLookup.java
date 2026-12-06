package ar.edu.utn.frc.tup.p4.reporting.services.dynamic.impl;

import ar.edu.utn.frc.tup.p4.common.exceptions.BackofficeErrorCode;
import ar.edu.utn.frc.tup.p4.common.exceptions.BackofficeException;
import ar.edu.utn.frc.tup.p4.configs.OrganizationContext;
import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportConfigDto;
import ar.edu.utn.frc.tup.p4.reporting.entities.ReportTemplate;
import ar.edu.utn.frc.tup.p4.reporting.mappers.ReportTemplateMapper;
import ar.edu.utn.frc.tup.p4.reporting.repositories.ReportTemplateRepository;
import ar.edu.utn.frc.tup.p4.reporting.services.access.ReportScope;
import ar.edu.utn.frc.tup.p4.reporting.services.access.TenantContext;
import ar.edu.utn.frc.tup.p4.reporting.services.dynamic.ReportTemplateLookup;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;

// Privacy rests on both organization and owner filters: a template outside
// either boundary reads exactly like a missing one and the engine answers 404.
/**
 * Adapter of {@link ReportTemplateLookup} over the saved templates of
 * US-15 (15-T3): gives the engine the definition of a template to run.
 */
@Component
@RequiredArgsConstructor
public class StoredReportTemplateLookup implements ReportTemplateLookup {

    /** Saved templates; every query is bound to one owner. */
    private final ReportTemplateRepository reportTemplateRepository;

    /** Rebuilds the definition from its stored JSON document. */
    private final ReportTemplateMapper reportTemplateMapper;

    /** Sets the organization the row level security of report_template filters by. */
    private final TenantContext tenantContext;

    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional(readOnly = true)
    public Optional<ReportConfigDto> findOwnedConfig(long templateId, String ownerId) {
        UUID organizationId = OrganizationContext.requireOrganizationId();
        // The policy of V150 reads app.current_organization: without it a role
        // without BYPASSRLS sees no template at all, not even the caller's own.
        tenantContext.apply(ReportScope.forOrganization(organizationId));
        return reportTemplateRepository.findByIdAndOrganizationIdAndOwnerId(
                templateId, organizationId, ownerId).map(this::configOf);
    }

    // The mapper is strict: a stored value that left the allow-list fails.
    // The request was valid, so it is the saved state that cannot run (422).
    private ReportConfigDto configOf(ReportTemplate template) {
        try {
            return reportTemplateMapper.toDto(template).getConfig();
        } catch (IllegalStateException unreadable) {
            throw new BackofficeException(HttpStatus.UNPROCESSABLE_CONTENT,
                    BackofficeErrorCode.BACKOFFICE_REPORT_TEMPLATE_STALE,
                    Map.of("templateId", template.getId()),
                    "The saved template is no longer a valid report: its stored definition cannot be read",
                    unreadable);
        }
    }
}
