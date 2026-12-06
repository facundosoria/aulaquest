package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic.ReportMetricInfoDto;
import ar.edu.utn.frc.tup.p4.reporting.entities.contracts.ContractStatus;
import ar.edu.utn.frc.tup.p4.reporting.entities.contracts.SourceContract;
import ar.edu.utn.frc.tup.p4.reporting.repositories.contracts.SourceContractRepository;
import ar.edu.utn.frc.tup.p4.reporting.services.ReportMetricCatalogService;
import ar.edu.utn.frc.tup.p4.reporting.services.dynamic.ReportMetricCatalog;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

// The catalog is not report data: it carries no course, so it needs no scope
// and no row level security. The state of the contracts is read on every
// request, so a contract that gets agreed turns its metrics available without
// a deploy.
/**
 * Implementation of {@link ReportMetricCatalogService} over the registry of
 * read contracts with the source themes.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ReportMetricCatalogServiceImpl implements ReportMetricCatalogService {

    /** Registry of the contracts with the source themes. */
    private final SourceContractRepository sourceContractRepository;

    /**
     * {@inheritDoc}
     */
    @Override
    public List<ReportMetricInfoDto> listMetrics() {
        Map<String, ContractStatus> statusByTeam = new HashMap<>();
        for (SourceContract contract : sourceContractRepository.findAllByOrderBySourceTeamAsc()) {
            statusByTeam.put(contract.getSourceTeam(), contract.getContractStatus());
        }
        return ReportMetricCatalog.describeAll(statusByTeam);
    }
}
