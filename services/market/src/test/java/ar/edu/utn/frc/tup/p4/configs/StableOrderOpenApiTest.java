package ar.edu.utn.frc.tup.p4.configs;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The stable-order customizer is registered in the application: the document SpringDoc serves, the one
 * {@code swagger.json} is exported from, lists the component schemas by name and the responses of every
 * operation by status code.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@DisplayName("OpenAPI: schemas and responses are served in a stable order")
class StableOrderOpenApiTest {

    /**
     * Same order the customizer applies: numeric status codes first, then the textual ones such as default.
     */
    private static final Comparator<String> STATUS_ORDER = Comparator
            .comparing((String status) -> !isNumeric(status))
            .thenComparing(status -> isNumeric(status) ? Integer.parseInt(status) : 0)
            .thenComparing(Comparator.naturalOrder());

    @LocalServerPort
    private int port;

    private static boolean isNumeric(String status) {
        return !status.isEmpty() && status.chars().allMatch(Character::isDigit);
    }

    @Test
    @DisplayName("the JsonNode schema properties are listed sorted by name")
    void jsonNodePropertiesAreSortedByName() throws IOException, InterruptedException {
        List<String> names = new ArrayList<>();
        document().path("components").path("schemas").path("JsonNode").path("properties").fieldNames()
                .forEachRemaining(names::add);

        assertThat(names).hasSizeGreaterThan(1).isSortedAccordingTo(Comparator.naturalOrder());
    }

    @Test
    @DisplayName("the component schemas are listed sorted by name")
    void schemasAreSortedByName() throws IOException, InterruptedException {
        List<String> names = new ArrayList<>();
        document().path("components").path("schemas").fieldNames().forEachRemaining(names::add);

        assertThat(names).hasSizeGreaterThan(1).isSortedAccordingTo(Comparator.naturalOrder());
    }

    @Test
    @DisplayName("the responses of every operation are listed by status code")
    void responsesAreSortedByStatusCode() throws IOException, InterruptedException {
        List<String> unsorted = new ArrayList<>();
        document().path("paths").fields().forEachRemaining(path -> path.getValue().fields().forEachRemaining(
                operation -> {
                    List<String> statuses = new ArrayList<>();
                    operation.getValue().path("responses").fieldNames().forEachRemaining(statuses::add);
                    if (!statuses.stream().sorted(STATUS_ORDER).toList().equals(statuses)) {
                        unsorted.add(operation.getKey() + " " + path.getKey() + " " + statuses);
                    }
                }));

        assertThat(unsorted).isEmpty();
    }

    private JsonNode document() throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(URI.create(
                "http://localhost:" + port + "/api/market/v3/api-docs")).GET().build();
        try (HttpClient client = HttpClient.newHttpClient()) {
            return new ObjectMapper().readTree(client.send(request, HttpResponse.BodyHandlers.ofString()).body());
        }
    }
}
