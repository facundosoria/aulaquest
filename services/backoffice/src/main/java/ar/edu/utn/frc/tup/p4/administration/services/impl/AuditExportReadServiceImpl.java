package ar.edu.utn.frc.tup.p4.administration.services.impl;

import ar.edu.utn.frc.tup.p4.administration.entities.AuditEntry;
import ar.edu.utn.frc.tup.p4.administration.repositories.AuditEntryRepository;
import ar.edu.utn.frc.tup.p4.administration.repositories.OffsetLimitRequest;
import ar.edu.utn.frc.tup.p4.administration.services.AuditExportReadService;
import ar.edu.utn.frc.tup.p4.administration.services.AuditHistoryFilter;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditEntrySpecifications;
import ar.edu.utn.frc.tup.p4.common.exceptions.BackofficeErrorCode;
import ar.edu.utn.frc.tup.p4.common.exceptions.BusinessRuleViolationException;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Shares the endpoint's predicates and stable database order with exports. */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AuditExportReadServiceImpl implements AuditExportReadService {

    /** Append-only audit store, kept inside administration. */
    private final AuditEntryRepository repository;

    /** {@inheritDoc} */
    @Override
    public List<AuditEntry> findEntries(AuditHistoryFilter filter, String sort, UUID organizationId, int maxRows) {
        validateMaxRows(maxRows);
        List<AuditEntry> entries = repository.findAll(AuditEntrySpecifications.of(filter, organizationId)
                .and(AuditEntrySpecifications.orderedBy(sort)),
                new OffsetLimitRequest(0, maxRows + 1, Sort.unsorted())).getContent();
        if (entries.size() > maxRows) {
            throw new BusinessRuleViolationException(
                    BackofficeErrorCode.BACKOFFICE_REPORT_TOO_LARGE,
                    Map.of("limit", maxRows),
                    "The audit export covers more than %d entries; narrow its filters or period".formatted(maxRows));
        }
        return entries;
    }

    /** {@inheritDoc} */
    @Override
    public boolean hasEntries(AuditHistoryFilter filter, UUID organizationId) {
        return repository.exists(AuditEntrySpecifications.of(filter, organizationId));
    }

    /** {@inheritDoc} */
    @Override
    public boolean exceedsLimit(AuditHistoryFilter filter, UUID organizationId, int maxRows) {
        validateMaxRows(maxRows);
        return repository.existsAtOrBeyondOffset(AuditEntrySpecifications.of(filter, organizationId), maxRows);
    }

    /** Ensures row caps are strictly positive and bounded.
     * @param maxRows maximum accepted result size
     */
    private void validateMaxRows(int maxRows) {
        if (maxRows < 1 || maxRows == Integer.MAX_VALUE) {
            throw new IllegalArgumentException("Audit export row limit must be positive and bounded");
        }
    }
}
