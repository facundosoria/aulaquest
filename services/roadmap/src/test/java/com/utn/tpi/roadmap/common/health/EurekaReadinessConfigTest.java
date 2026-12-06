package com.utn.tpi.roadmap.common.health;

import com.netflix.appinfo.HealthCheckHandler;
import org.junit.jupiter.api.Test;
import org.springframework.boot.health.actuate.endpoint.HealthEndpoint;
import org.springframework.boot.health.actuate.endpoint.StatusAggregator;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class EurekaReadinessConfigTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(EurekaReadinessConfig.class)
            .withBean(HealthEndpoint.class, () -> mock(HealthEndpoint.class))
            .withBean(StatusAggregator.class, StatusAggregator::getDefault);

    @Test
    void replacesTheDefaultHandlerWhenTheHealthCheckIsEnabled() {
        contextRunner
                .withPropertyValues("eureka.client.enabled=true", "eureka.client.healthcheck.enabled=true")
                .run(context -> assertThat(context.getBean(HealthCheckHandler.class))
                        .isInstanceOf(ReadinessEurekaHealthCheckHandler.class));
    }

    @Test
    void createsNoHandlerWhenTheHealthCheckIsDisabled() {
        contextRunner
                .withPropertyValues("eureka.client.enabled=true", "eureka.client.healthcheck.enabled=false")
                .run(context -> assertThat(context).doesNotHaveBean(HealthCheckHandler.class));
    }
}
