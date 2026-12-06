package ar.edu.utn.frc.tup.p4.configs;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.client.RestClient;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

/**
 * Verifies that the actuator/prometheus endpoint exposes the custom outbox metric (US-5219 T07).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "market.messaging.transport=mock",
        "management.server.port=0",
        "management.endpoints.web.exposure.include=health,info,prometheus"
})
class PrometheusScrapeTest {

    /**
     * Actuator exposure of the production configuration. The test resources ship their own
     * {@code application.properties}, which shadows the production one, so this test declares the same
     * exposure explicitly and {@link #productionConfiguration_shouldExposePrometheus()} guards the original.
     */
    private static final Path MAIN_PROPERTIES = Path.of("src", "main", "resources", "application.properties");

    @Value("${local.management.port}")
    private int managementPort;

    @Test
    @DisplayName("production application.properties exposes the prometheus endpoint")
    void productionConfiguration_shouldExposePrometheus() throws IOException {
        String properties = Files.readString(MAIN_PROPERTIES);

        assertThat(properties).contains("management.endpoints.web.exposure.include=");
        assertThat(properties).containsPattern("management\\.endpoints\\.web\\.exposure\\.include=.*prometheus");
    }

    @MockitoBean
    private OutboxEventRepository outboxEventRepository;

    @Test
    @DisplayName("prometheus scrape returns 200 and contains market_outbox_pending")
    void scrape_shouldReturn200AndContainOutboxPendingMetric() {
        when(outboxEventRepository.countByProcessedFalseAndFailedFalse()).thenReturn(42L);

        RestClient restClient = RestClient.builder().baseUrl("http://localhost:" + managementPort).build();
        ResponseEntity<String> response = restClient.get()
                .uri("/actuator/prometheus")
                .retrieve()
                .toEntity(String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).contains("market_outbox_pending 42.0");
    }

    @Test
    @DisplayName("prometheus scrape returns 200 and NaN when repository fails, keeping other metrics")
    void scrape_shouldReturn200AndNaN_whenRepositoryFails() {
        when(outboxEventRepository.countByProcessedFalseAndFailedFalse())
                .thenThrow(new RuntimeException("Database unreachable"));

        RestClient restClient = RestClient.builder().baseUrl("http://localhost:" + managementPort).build();
        ResponseEntity<String> response = restClient.get()
                .uri("/actuator/prometheus")
                .retrieve()
                .toEntity(String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).contains("market_outbox_pending NaN");
        assertThat(response.getBody()).contains("jvm_memory_used_bytes");
    }
}
