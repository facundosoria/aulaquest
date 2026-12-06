package com.utn.tpi.roadmap.services;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.TaskScheduler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * El planificador propio del recálculo (#252) convive con el componente que lo
 * usa: el bean del planificador no puede llamarse como la clase
 * {@link MandatoryAvailabilityScheduler}, o la aplicación no arranca con el
 * recálculo activo (los tests de integración lo apagan, por eso no se veía).
 */
@DisplayName("MandatoryAvailabilitySchedulingConfig")
class MandatoryAvailabilitySchedulingConfigTest {

    private final ApplicationContextRunner context = new ApplicationContextRunner()
            .withUserConfiguration(MandatoryAvailabilitySchedulingConfig.class,
                    MandatoryAvailabilityScheduler.class)
            .withBean(MandatoryAvailabilityRecalculator.class,
                    () -> mock(MandatoryAvailabilityRecalculator.class))
            .withBean(JdbcTemplate.class, () -> mock(JdbcTemplate.class));

    @Test
    void startsWithTheSchedulerAndItsOwnTaskScheduler() {
        context.run(app -> {
            assertThat(app).hasNotFailed()
                    .hasSingleBean(MandatoryAvailabilityScheduler.class)
                    .hasBean(MandatoryAvailabilitySchedulingConfig.SCHEDULER);
            assertThat(app.getBean(MandatoryAvailabilitySchedulingConfig.SCHEDULER))
                    .isInstanceOf(TaskScheduler.class);
        });
    }
}
