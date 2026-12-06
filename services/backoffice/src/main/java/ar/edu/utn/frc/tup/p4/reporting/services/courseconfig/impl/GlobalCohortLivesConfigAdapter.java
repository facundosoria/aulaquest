package ar.edu.utn.frc.tup.p4.reporting.services.courseconfig.impl;

import ar.edu.utn.frc.tup.p4.reporting.dtos.panel.CohortLivesConfigDto;
import ar.edu.utn.frc.tup.p4.reporting.services.courseconfig.CohortLivesConfigPort;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Effective PAR-12 while the T02 cohort configuration is off: every cohort
 * uses the global PAR-12 and T02 is never called.
 */
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "reporting.access.t02-course-config-enabled", havingValue = "false",
        matchIfMissing = true)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
public class GlobalCohortLivesConfigAdapter implements CohortLivesConfigPort {

    /** Source of the global PAR-12. */
    private final GlobalLivesConfigReader globalLivesConfigReader;

    /**
     * {@inheritDoc}
     */
    @Override
    public CohortLivesConfigDto resolve(String cohortId) {
        return globalLivesConfigReader.read();
    }
}
