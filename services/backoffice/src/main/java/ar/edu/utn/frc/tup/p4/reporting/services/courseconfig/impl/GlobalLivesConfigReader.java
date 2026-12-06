package ar.edu.utn.frc.tup.p4.reporting.services.courseconfig.impl;

import ar.edu.utn.frc.tup.p4.administration.exceptions.ParameterNotFoundException;
import ar.edu.utn.frc.tup.p4.administration.services.GlobalParameterService;
import ar.edu.utn.frc.tup.p4.reporting.dtos.panel.CohortLivesConfigDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.panel.LivesConfigSource;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.TransactionException;

import java.util.Optional;

// Called outside the report transaction (the adapters suspend it): the RLS
// role of the reports cannot read the administration schema, and a missing
// PAR-12 inside that transaction would mark it rollback-only (a 500).
/**
 * Reads the global PAR-12 of the Backoffice, the fallback of every cohort.
 * When it is missing or invalid it answers the factory value 3 / 3, the
 * Skill Hub reference, so the panel always has a capacity to draw.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class GlobalLivesConfigReader {

    /** Factory lives a student starts with (Skill Hub reference). */
    static final int FACTORY_INITIAL_LIVES = 3;

    /** Factory upper bound of the lives (Skill Hub reference). */
    static final int FACTORY_MAX_LIVES = 3;

    /** Registry of the global parameters, where PAR-12 lives. */
    private final GlobalParameterService globalParameterService;

    /**
     * Global PAR-12, or the factory value when it cannot be used.
     *
     * @return the lives capacity with source GLOBAL or FACTORY_DEFAULT
     */
    public CohortLivesConfigDto read() {
        Object value;
        try {
            value = globalParameterService.findByKey(LivesConfigValues.LIVES_PARAMETER_KEY).getValue();
        } catch (ParameterNotFoundException missing) {
            log.warn("{} is not in the registry, using the factory lives {}/{}",
                    LivesConfigValues.LIVES_PARAMETER_KEY, FACTORY_INITIAL_LIVES, FACTORY_MAX_LIVES);
            return factoryDefault();
        } catch (DataAccessException | TransactionException unreadable) {
            log.warn("{} could not be read ({}), using the factory lives {}/{}",
                    LivesConfigValues.LIVES_PARAMETER_KEY, unreadable.getClass().getSimpleName(),
                    FACTORY_INITIAL_LIVES, FACTORY_MAX_LIVES);
            return factoryDefault();
        }
        Optional<CohortLivesConfigDto> global = LivesConfigValues.parse(value, LivesConfigSource.GLOBAL);
        if (global.isEmpty()) {
            log.warn("{} holds an invalid lives capacity, using the factory lives {}/{}",
                    LivesConfigValues.LIVES_PARAMETER_KEY, FACTORY_INITIAL_LIVES, FACTORY_MAX_LIVES);
            return factoryDefault();
        }
        return global.get();
    }

    /**
     * Factory lives capacity.
     *
     * @return 3 initial lives out of 3, with source FACTORY_DEFAULT
     */
    private static CohortLivesConfigDto factoryDefault() {
        return CohortLivesConfigDto.builder()
                .initialLives(FACTORY_INITIAL_LIVES)
                .maxLives(FACTORY_MAX_LIVES)
                .source(LivesConfigSource.FACTORY_DEFAULT)
                .build();
    }
}
