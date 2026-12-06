package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ParameterResponseDto;
import ar.edu.utn.frc.tup.p4.administration.exceptions.ParameterNotFoundException;
import ar.edu.utn.frc.tup.p4.administration.services.GlobalParameterService;
import ar.edu.utn.frc.tup.p4.reporting.dtos.SourceIngestionStatsDto;
import ar.edu.utn.frc.tup.p4.reporting.entities.IngestionCounter;
import ar.edu.utn.frc.tup.p4.reporting.repositories.IngestionCounterRepository;
import ar.edu.utn.frc.tup.p4.reporting.services.ingestion.EventCourseResolver;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.modelmapper.ModelMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * Checks, over real transactions, that a missing PAR-23 falls back to 15
 * minutes instead of failing the freshness report (found in the S7 E2E run:
 * the transactional parameter lookup marked the report rollback-only).
 */
@DataJpaTest
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Import({IngestionReportServiceImpl.class, EventCourseResolver.class,
        IngestionReportServiceTransactionTest.Config.class})
class IngestionReportServiceTransactionTest {

    /** Parameter service that, like the real one, throws inside its own transaction. */
    static class MissingParameterService {

        @Transactional(readOnly = true)
        public ParameterResponseDto findByKey(String key) {
            throw new ParameterNotFoundException(key);
        }
    }

    @TestConfiguration
    static class Config {

        @Bean
        MissingParameterService missingParameterService() {
            return new MissingParameterService();
        }

        @Bean
        GlobalParameterService globalParameterService(MissingParameterService missing) {
            GlobalParameterService service = mock(GlobalParameterService.class,
                    invocation -> "findByKey".equals(invocation.getMethod().getName())
                            ? missing.findByKey(invocation.getArgument(0))
                            : null);
            return service;
        }

        @Bean
        ModelMapper modelMapper() {
            return new ModelMapper();
        }

        @Bean
        ObjectMapper objectMapper() {
            return new ObjectMapper();
        }
    }

    @Autowired
    private IngestionReportServiceImpl service;

    @Autowired
    private IngestionCounterRepository ingestionCounterRepository;

    @AfterEach
    void cleanUp() {
        ingestionCounterRepository.deleteAll();
    }

    @Test
    @DisplayName("Sin PAR-23 en el registro el reporte de frescura usa 15 minutos y no falla")
    void findAllSourceStats_par23Missing_fallsBackWithoutRollbackError() {
        // GIVEN
        ingestionCounterRepository.saveAndFlush(IngestionCounter.emptyFor("T03"));

        // WHEN
        List<SourceIngestionStatsDto> stats = service.findAllSourceStats();

        // THEN
        assertThat(stats).hasSize(1);
        assertThat(stats.get(0).getThresholdMinutes())
                .isEqualTo(IngestionReportServiceImpl.DEFAULT_THRESHOLD_MINUTES);
    }
}
