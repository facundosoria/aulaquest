package ar.edu.utn.frc.tup.p4.configs;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;


@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
public class SpringDocConfigTest {

    @LocalServerPort
    private int port;

    @Test
    void getDocumentation() throws IOException, InterruptedException {
        HttpClient client = HttpClient.newHttpClient();
        URI uri = URI.create("http://localhost:" + this.port + "/v3/api-docs");
        HttpRequest request = HttpRequest.newBuilder(uri).GET().build();
        HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());

        assertTrue(response.statusCode() >= 200 && response.statusCode() < 300,
                () -> "status " + response.statusCode() + ": " + response.body());
        assertNotNull(response.body());
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource({
            "/api/backoffice/parameters, ParameterResponseDto",
            "/api/administration/parameters, ParameterResponseDto",
            "/api/backoffice/parameters/{key}/history, ParameterHistoryResponseDto",
            "/api/administration/parameters/{key}/history, ParameterHistoryResponseDto"
    })
    @DisplayName("api-docs - the parameter lists document the bare array and the page in their 200")
    void getDocumentation_parameterLists_documentArrayOrPage(String path, String item)
            throws IOException, InterruptedException {
        // GIVEN
        HttpClient client = HttpClient.newHttpClient();
        URI uri = URI.create("http://localhost:" + this.port + "/v3/api-docs");

        // WHEN
        HttpResponse<String> response = client.send(HttpRequest.newBuilder(uri).GET().build(),
                HttpResponse.BodyHandlers.ofString());

        // THEN: one GET whose 200 is oneOf [array of the item, page of the item]
        JsonNode content = new ObjectMapper().readTree(response.body())
                .path("paths").path(path).path("get").path("responses").path("200").path("content");
        JsonNode oneOf = content.elements().next().path("schema").path("oneOf");
        assertEquals(2, oneOf.size());
        assertEquals("array", oneOf.get(0).path("type").asText());
        assertEquals("#/components/schemas/" + item, oneOf.get(0).path("items").path("$ref").asText());
        assertEquals("#/components/schemas/PageDto" + item, oneOf.get(1).path("$ref").asText());
    }
}
