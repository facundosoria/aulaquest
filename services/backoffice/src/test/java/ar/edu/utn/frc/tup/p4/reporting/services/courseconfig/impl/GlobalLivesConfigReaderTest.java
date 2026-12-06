package ar.edu.utn.frc.tup.p4.reporting.services.courseconfig.impl;

import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ParameterResponseDto;
import ar.edu.utn.frc.tup.p4.administration.exceptions.ParameterNotFoundException;
import ar.edu.utn.frc.tup.p4.administration.services.GlobalParameterService;
import ar.edu.utn.frc.tup.p4.reporting.dtos.panel.CohortLivesConfigDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.panel.LivesConfigSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.transaction.CannotCreateTransactionException;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.when;

/**
 * Tests of the global PAR-12 fallback and of its factory value.
 */
@Tag("unit")
@ExtendWith(MockitoExtension.class)
@DisplayName("GlobalLivesConfigReader")
class GlobalLivesConfigReaderTest {

    private static final String PAR_12 = "PAR-12";

    @Mock
    private GlobalParameterService globalParameterService;

    private GlobalLivesConfigReader reader;

    @BeforeEach
    void setUp() {
        reader = new GlobalLivesConfigReader(globalParameterService);
    }

    private void stubGlobal(Object value) {
        when(globalParameterService.findByKey(PAR_12))
                .thenReturn(ParameterResponseDto.builder().key(PAR_12).value(value).build());
    }

    private static void assertFactoryDefault(CohortLivesConfigDto lives) {
        assertEquals(GlobalLivesConfigReader.FACTORY_INITIAL_LIVES, lives.getInitialLives());
        assertEquals(GlobalLivesConfigReader.FACTORY_MAX_LIVES, lives.getMaxLives());
        assertEquals(LivesConfigSource.FACTORY_DEFAULT, lives.getSource());
    }

    @Test
    @DisplayName("A valid global PAR-12 is answered with source GLOBAL")
    void read_validGlobal_returnsGlobal() {
        // GIVEN
        stubGlobal(Map.of("initial_lives", 2, "max_lives", 4));

        // WHEN
        CohortLivesConfigDto lives = reader.read();

        // THEN
        assertEquals(2, lives.getInitialLives());
        assertEquals(4, lives.getMaxLives());
        assertEquals(LivesConfigSource.GLOBAL, lives.getSource());
    }

    @Test
    @DisplayName("A PAR-12 missing from the registry gives the factory value, never an error")
    void read_globalMissing_returnsFactoryDefault() {
        // GIVEN
        when(globalParameterService.findByKey(PAR_12)).thenThrow(new ParameterNotFoundException(PAR_12));

        // WHEN
        CohortLivesConfigDto lives = reader.read();

        // THEN
        assertFactoryDefault(lives);
    }

    @Test
    @DisplayName("An invalid global PAR-12 gives the factory value")
    void read_globalInvalid_returnsFactoryDefault() {
        // GIVEN
        stubGlobal(Map.of("initial_lives", 5, "max_lives", 1));

        // WHEN
        CohortLivesConfigDto lives = reader.read();

        // THEN
        assertFactoryDefault(lives);
    }

    @Test
    @DisplayName("A global PAR-12 without value gives the factory value")
    void read_globalWithoutValue_returnsFactoryDefault() {
        // GIVEN
        stubGlobal(null);

        // WHEN
        CohortLivesConfigDto lives = reader.read();

        // THEN
        assertFactoryDefault(lives);
    }

    @Test
    @DisplayName("A database failure reading PAR-12 gives the factory value, never a 500")
    void read_databaseFailure_returnsFactoryDefault() {
        // GIVEN
        when(globalParameterService.findByKey(PAR_12))
                .thenThrow(new DataAccessResourceFailureException("connection refused"));

        // WHEN
        CohortLivesConfigDto lives = reader.read();

        // THEN
        assertFactoryDefault(lives);
    }

    @Test
    @DisplayName("A transaction that cannot start (no pooled connection) gives the factory value, never a 500")
    void read_transactionCannotStart_returnsFactoryDefault() {
        // GIVEN
        when(globalParameterService.findByKey(PAR_12))
                .thenThrow(new CannotCreateTransactionException("connection pool exhausted"));

        // WHEN
        CohortLivesConfigDto lives = reader.read();

        // THEN
        assertFactoryDefault(lives);
    }
}
