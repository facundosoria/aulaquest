package ar.edu.utn.frc.tup.p4.administration.services;

import ar.edu.utn.frc.tup.p4.administration.dtos.identity.AuditPageDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.identity.AuditQueryDto;

/**
 * Reads the administrative audit the Backoffice keeps itself (FX-03). T01 does
 * not expose the Backoffice actions, so GET /audit is served from the global
 * parameter history, the only audited action today.
 */
public interface AdministrativeAuditQueryService {

    /**
     * Reads one page of the administrative audit, newest first.
     *
     * @param query optional filters and offset/limit pagination
     * @return page with items, total and next offset
     */
    AuditPageDto findAuditEvents(AuditQueryDto query);
}
