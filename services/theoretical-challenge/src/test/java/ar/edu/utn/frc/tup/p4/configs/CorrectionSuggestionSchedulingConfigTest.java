package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.services.CorrectionSuggestionScheduler;
import ar.edu.utn.frc.tup.p4.services.CorrectionSuggestionService;
import ar.edu.utn.frc.tup.p4.services.SuggestionReanalysisSweep;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.scheduling.config.ScheduledTaskHolder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

/** TST-04: comprobar el registro de la tarea, sin esperar un intervalo real. */
class CorrectionSuggestionSchedulingConfigTest {
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void taskRegistrationFollowsItsOwnProperty(final boolean enabled) {
        new ApplicationContextRunner()
                .withUserConfiguration(CorrectionSuggestionConfig.class, CorrectionSuggestionScheduler.class)
                .withBean(CorrectionSuggestionService.class, () -> mock(CorrectionSuggestionService.class))
                .withBean(SuggestionReanalysisSweep.class, () -> mock(SuggestionReanalysisSweep.class))
                .withPropertyValues("app.correction.suggestion.sweep-enabled=" + enabled, "app.correction.suggestion.sweep-delay=PT24H")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context.containsBean("correctionSuggestionScheduler"))
                            .isEqualTo(enabled);
                    assertThat(context.getBeansOfType(ScheduledTaskHolder.class).values())
                            .flatMap(ScheduledTaskHolder::getScheduledTasks).hasSize(enabled ? 1 : 0);
                });
    }

    @Test
    @DisplayName("Re-analisis: cada vuelta del barrido pide las sugerencias y despues los re-analisis")
    void eachSweepAlsoRequestsTheReanalyses() {
        final CorrectionSuggestionService suggestions = mock(CorrectionSuggestionService.class);
        final SuggestionReanalysisSweep reanalyses = mock(SuggestionReanalysisSweep.class);

        new CorrectionSuggestionScheduler(suggestions, reanalyses).run();

        verify(suggestions).requestAwaiting();
        verify(reanalyses).requestAwaiting();
    }
}
