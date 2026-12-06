package com.utn.tpi.roadmap.common.health;

import com.netflix.appinfo.InstanceInfo.InstanceStatus;
import org.junit.jupiter.api.Test;
import org.springframework.boot.health.actuate.endpoint.HealthEndpoint;
import org.springframework.boot.health.actuate.endpoint.HealthEndpointGroup;
import org.springframework.boot.health.actuate.endpoint.HealthEndpointGroups;
import org.springframework.boot.health.actuate.endpoint.HttpCodeStatusMapper;
import org.springframework.boot.health.actuate.endpoint.StatusAggregator;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.boot.health.contributor.Status;
import org.springframework.boot.health.registry.DefaultHealthContributorRegistry;
import org.springframework.boot.health.registry.DefaultReactiveHealthContributorRegistry;

import java.time.Duration;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ReadinessEurekaHealthCheckHandlerTest {

    @Test
    void reportsUpWhenReadinessIsUp() {
        ReadinessEurekaHealthCheckHandler handler = handlerFor(Status.UP);

        assertThat(handler.getHealthStatus()).isEqualTo(InstanceStatus.UP);
    }

    @Test
    void reportsDownWhenReadinessIsOutOfService() {
        ReadinessEurekaHealthCheckHandler handler = handlerFor(Status.OUT_OF_SERVICE);

        assertThat(handler.getHealthStatus()).isEqualTo(InstanceStatus.DOWN);
    }

    private static ReadinessEurekaHealthCheckHandler handlerFor(Status status) {
        DefaultHealthContributorRegistry registry = new DefaultHealthContributorRegistry();
        registry.registerContributor("readinessState",
                (HealthIndicator) () -> Health.status(status).build());
        HealthEndpointGroup group = mock(HealthEndpointGroup.class);
        when(group.isMember("readinessState")).thenReturn(true);
        when(group.showComponents(any())).thenReturn(true);
        when(group.showDetails(any())).thenReturn(true);
        when(group.getStatusAggregator()).thenReturn(StatusAggregator.getDefault());
        when(group.getHttpCodeStatusMapper()).thenReturn(HttpCodeStatusMapper.DEFAULT);
        HealthEndpoint endpoint = new HealthEndpoint(registry, new DefaultReactiveHealthContributorRegistry(),
                HealthEndpointGroups.of(group, Map.of("readiness", group)), Duration.ofSeconds(1));
        return new ReadinessEurekaHealthCheckHandler(endpoint, StatusAggregator.getDefault());
    }
}
