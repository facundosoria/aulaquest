package ar.edu.utn.frc.tup.p4.reporting.services.courseconfig.impl;

import ar.edu.utn.frc.tup.p4.reporting.dtos.panel.CohortLivesConfigDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.panel.LivesConfigSource;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.Mockito.when;

/**
 * Tests of the adapter used while the T02 cohort configuration is off.
 */
@Tag("unit")
@ExtendWith(MockitoExtension.class)
@DisplayName("GlobalCohortLivesConfigAdapter")
class GlobalCohortLivesConfigAdapterTest {

    @Mock
    private GlobalLivesConfigReader globalLivesConfigReader;

    @InjectMocks
    private GlobalCohortLivesConfigAdapter adapter;

    @Test
    @DisplayName("With the flag off every cohort gets the global PAR-12")
    void resolve_flagOff_returnsGlobal() {
        // GIVEN
        CohortLivesConfigDto global = CohortLivesConfigDto.builder()
                .initialLives(3).maxLives(3).source(LivesConfigSource.GLOBAL).build();
        when(globalLivesConfigReader.read()).thenReturn(global);

        // WHEN
        CohortLivesConfigDto lives = adapter.resolve("11111111-1111-4111-8111-111111111111");

        // THEN
        assertSame(global, lives);
    }
}
