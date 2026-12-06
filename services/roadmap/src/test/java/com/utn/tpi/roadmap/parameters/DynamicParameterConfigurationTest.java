package com.utn.tpi.roadmap.parameters;

import com.fasterxml.jackson.databind.ObjectMapper;
import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import com.utn.tpi.roadmap.clients.backoffice.ParCatalogProperties;
import com.utn.tpi.roadmap.support.OutboundResilienceSupport;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.web.client.RestClient;

import java.time.Duration;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.timeout;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.any;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/** Ensures ordinary tests/disabled deployments do not publish or call Backoffice at startup. */
class DynamicParameterConfigurationTest {

    /** Espera máxima del reintento programado, en milisegundos. */
    private static final long WAIT_MILLIS = 5_000;

    @Test
    void disabledKafkaDisablesAllIntegrationBeans() {
        context().withPropertyValues("app.kafka.enabled=false").run(result -> {
            assertThat(result).doesNotHaveBean(ParameterCatalogPublisher.class);
            assertThat(result).doesNotHaveBean(DynamicParameterBootstrap.class);
            assertThat(result).doesNotHaveBean(DynamicParameterListener.class);
        });
    }

    @Test
    void enabledIntegrationCreatesAllThreeCoordinators() {
        context().withPropertyValues("app.kafka.enabled=true").run(result -> {
            assertThat(result).hasSingleBean(ParameterCatalogPublisher.class);
            assertThat(result).hasSingleBean(DynamicParameterBootstrap.class);
            assertThat(result).hasSingleBean(DynamicParameterListener.class);
        });
    }

    @Test
    void catalogUsesItsOwnTopicAndProducerProperties() {
        context().withPropertyValues("app.parameters.catalog.topic=configured.catalog.events",
                "app.parameters.catalog.producer=configured-catalog-producer").run(result -> {
            var body = org.mockito.ArgumentCaptor.forClass(Object.class);
            result.getBean(ParameterCatalogPublisher.class).publishNow();
            org.mockito.Mockito.verify(result.getBean(KafkaTemplate.class)).send(
                    org.mockito.ArgumentMatchers.eq("configured.catalog.events"),
                    org.mockito.ArgumentMatchers.eq("T10_ROADMAP"), body.capture());
            assertThat(body.getValue().toString()).contains("configured-catalog-producer");
        });
    }

    /** Supplies only local doubles; no ready event is emitted by this lightweight context. */
    /** Sin {@code @EnableScheduling} activo, un reintento mal cableado fallaría en silencio. */
    @Test
    void retriesTheCatalogThroughItsOwnScheduler() {
        context().withUserConfiguration(SchedulingEnabled.class)
                .withPropertyValues("app.parameters.catalog.retry-delay-ms=5")
                .run(ctx -> verify(ctx.getBean(KafkaTemplate.class), timeout(WAIT_MILLIS).atLeast(2))
                        .send(anyString(), any(), any()));
    }

    /** Enciende {@code @Scheduled}, como hace el outbox en producción. */
    @Configuration(proxyBeanMethods = false)
    @EnableScheduling
    static class SchedulingEnabled {
    }

    private ApplicationContextRunner context() {
        return new ApplicationContextRunner().withUserConfiguration(OutboundResilienceSupport.class, DynamicParameterConfiguration.class)
                .withBean(ParameterCatalog.class)
                .withBean(ParameterDiagnostics.class, () -> mock(ParameterDiagnostics.class))
                .withBean(DynamicParameterCache.class)
                .withBean(ObjectMapper.class, () -> new ObjectMapper().findAndRegisterModules())
                .withBean(KafkaTemplate.class, () -> mock(KafkaTemplate.class))
                .withBean(RestClient.Builder.class, RestClient::builder)
                .withBean(ServiceTokenProvider.class, () -> mock(ServiceTokenProvider.class))
                .withBean(DynamicParameterProperties.class, () -> new DynamicParameterProperties(Duration.ofSeconds(2)))
                .withBean(ParCatalogProperties.class, () -> new ParCatalogProperties("http://gateway",
                        "/api/backoffice/parameters", Duration.ofMinutes(5), Duration.ofSeconds(30), 50,
                        "backoffice-service", "backoffice.parameters.read", Duration.ofSeconds(2)));
    }
}
