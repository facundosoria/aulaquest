package ar.edu.utn.frc.tup.p4.administration.services.impl;

import ar.edu.utn.frc.tup.p4.administration.dtos.identity.AuditEntryDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.identity.AuditPageDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.identity.AuditQueryDto;
import ar.edu.utn.frc.tup.p4.administration.entities.AuditEntry;
import ar.edu.utn.frc.tup.p4.administration.mappers.AuditEntryMapper;
import ar.edu.utn.frc.tup.p4.administration.repositories.AuditEntryRepository;
import ar.edu.utn.frc.tup.p4.administration.repositories.OffsetLimitRequest;
import ar.edu.utn.frc.tup.p4.administration.services.AdministrativeAuditQueryService;
import ar.edu.utn.frc.tup.p4.administration.services.AuditHistoryFilter;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditEntrySpecifications;
import ar.edu.utn.frc.tup.p4.configs.OrganizationContext;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

/** Reads the complete audit result through one database-paged repository call. */
@Service
@RequiredArgsConstructor
public class AdministrativeAuditQueryServiceImpl implements AdministrativeAuditQueryService {

    /** Page size when the query does not set one. */
    static final int DEFAULT_LIMIT = 50;
    /** Append-only audit store. */
    private final AuditEntryRepository repository;
    /** Stored row response mapper. */
    private final AuditEntryMapper auditEntryMapper;

    /** {@inheritDoc} */
    @Override
    @Transactional(readOnly = true)
    public AuditPageDto findAuditEvents(AuditQueryDto query) {
        UUID organizationId = OrganizationContext.requireOrganizationId();
        AuditQueryDto effective = query == null ? AuditQueryDto.builder().build() : query;
        AuditHistoryFilter filter = AuditHistoryFilter.of(effective);
        int offset = effective.getOffset() == null ? 0 : Math.max(0, effective.getOffset());
        int limit = normalizeLimit(effective.getLimit());
        Page<AuditEntry> page = repository.findAll(AuditEntrySpecifications.of(filter, organizationId)
                .and(AuditEntrySpecifications.orderedBy(effective.getSort())),
                new OffsetLimitRequest(offset, limit, Sort.unsorted()));
        List<AuditEntryDto> items = page.getContent().stream().map(auditEntryMapper::toDto).toList();
        long nextOffset = (long) offset + items.size();
        return AuditPageDto.builder().items(items).total(page.getTotalElements())
                .nextOffset(nextOffset < page.getTotalElements() ? (int) nextOffset : null).build();
    }

    /** Keeps direct service calls within the page-size contract.
     * @param limit requested size
     * @return effective bounded size
     */
    private static int normalizeLimit(Integer limit) {
        return limit == null || limit < AuditQueryDto.MIN_LIMIT
                ? DEFAULT_LIMIT : Math.min(limit, AuditQueryDto.MAX_LIMIT);
    }
}
