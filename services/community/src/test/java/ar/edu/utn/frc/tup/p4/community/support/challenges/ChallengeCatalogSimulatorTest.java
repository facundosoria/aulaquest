package ar.edu.utn.frc.tup.p4.community.support.challenges;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ChallengeCatalogSimulatorTest {

    private ChallengeCatalogSimulator simulator;
    private HttpClient httpClient;

    @BeforeEach
    void setUp() {
        simulator = new ChallengeCatalogSimulator();
        simulator.start();
        httpClient = HttpClient.newHttpClient();
    }

    @AfterEach
    void tearDown() {
        simulator.stop();
    }

    @Test
    @DisplayName("Promedio: responde 200 OK con payload JSON para desafío publicado")
    void returns200ForPublishedChallenge() throws IOException, InterruptedException {
        final UUID challengeId = UUID.randomUUID();
        simulator.stubPublished(challengeId);

        final HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(simulator.baseUrl() + "/api/engine-challenge/challenges/" + challengeId))
                .header("Authorization", "Bearer test-service-token")
                .header("traceparent", "00-test-trace-01")
                .header("X-Request-Id", "req-123")
                .GET()
                .build();

        final HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).contains("PUBLISHED").doesNotContain("due_date");
        assertThat(simulator.getRequestCount(challengeId)).isEqualTo(1);
        assertThat(simulator.getTotalRequestCount()).isEqualTo(1);

        final ChallengeCatalogSimulator.RecordedRequest recorded = simulator.getRecordedRequests().get(0);
        assertThat(recorded.authorization()).isEqualTo("Bearer test-service-token");
        assertThat(recorded.traceparent()).isEqualTo("00-test-trace-01");
        assertThat(recorded.requestId()).isEqualTo("req-123");
    }

    @Test
    @DisplayName("Borde: responde 200 OK con status DRAFT o ARCHIVED")
    void returns200ForDraftOrArchivedChallenge() throws IOException, InterruptedException {
        final UUID draftId = UUID.randomUUID();
        simulator.stubStatus(draftId, "DRAFT");

        final HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(simulator.baseUrl() + "/api/engine-challenge/challenges/" + draftId))
                .GET()
                .build();

        final HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).contains("DRAFT");
    }

    @Test
    @DisplayName("Error: responde 404 Not Found para desafío inexistente")
    void returns404ForNonexistentChallenge() throws IOException, InterruptedException {
        final UUID nonexistentId = UUID.randomUUID();
        simulator.stubNotFound(nonexistentId);

        final HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(simulator.baseUrl() + "/api/engine-challenge/challenges/" + nonexistentId))
                .GET()
                .build();

        final HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).isEqualTo(404);
        assertThat(response.body()).contains("Challenge not found");
    }

    @Test
    @DisplayName("Error: responde 500 cuando se configura fallo de servidor")
    void returns500WhenServerErrorConfigured() throws IOException, InterruptedException {
        final UUID challengeId = UUID.randomUUID();
        simulator.stubServerError(challengeId);

        final HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(simulator.baseUrl() + "/api/engine-challenge/challenges/" + challengeId))
                .GET()
                .build();

        final HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).isEqualTo(500);

        simulator.setGlobalServerError(true);
        final HttpResponse<String> globalResponse = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        assertThat(globalResponse.statusCode()).isEqualTo(500);
    }
}
