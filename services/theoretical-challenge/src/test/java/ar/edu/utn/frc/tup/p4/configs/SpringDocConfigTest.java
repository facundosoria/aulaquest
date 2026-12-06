package ar.edu.utn.frc.tup.p4.configs;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;


@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
public class SpringDocConfigTest {

    @LocalServerPort
    private int port;

    @Test
    void getDocumentation() throws IOException, InterruptedException {
        HttpClient client = HttpClient.newHttpClient();
        URI uri = URI.create("http://localhost:" + this.port + "/api/theoretical-challenge/public/v3/api-docs");
        HttpRequest request = HttpRequest.newBuilder(uri).GET().build();
        HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());

        assertTrue(response.statusCode() >= 200 && response.statusCode() < 300);
        assertNotNull(response.body());

        // HU15: los esquemas deben separar ambas vistas y describir JSON, no los internals de Jackson.
        JsonNode schemas = JsonMapper.builder().build().readTree(response.body()).at("/components/schemas");
        assertTrue(schemas.at("/StudentContentQuestion/properties").has("item_version_id"));
        assertFalse(schemas.at("/StudentContentQuestion/properties").has("criterion"));
        assertTrue(schemas.at("/TeacherContentQuestion/properties").has("criterion"));
        assertFalse(schemas.has("JsonNode"));
        // CI-40: el estado interno PENDING no amplia los valores del acuse al motor.
        JsonNode acknowledgementStates = schemas.at("/ClosureAcknowledgementResponse/properties/status/enum");
        assertTrue(acknowledgementStates.size() == 2);
        assertTrue(acknowledgementStates.get(0).asText().equals("FINAL"));
        assertTrue(acknowledgementStates.get(1).asText().equals("NO_ANSWERS"));
        JsonNode api = JsonMapper.builder().build().readTree(response.body());
        assertTrue(api.path("paths").path("/api/theoretical-challenge/attempts/{attemptId}/draft").has("put"));
        assertTrue(schemas.at("/StudentDraftAnswer/properties").has("item_version_id"));
        assertTrue(schemas.at("/DraftSavedResponse/properties/saved_at/format").asText().equals("date-time"));

        // HU30: este test ya no escribe docs/api_doc/swagger.json. Lo sobreescribia en cada corrida y
        // nunca fallaba, asi que un contrato viejo se commiteaba sin que nadie lo notara. Ahora
        // PublishedContractTest lo compara con el generado, y solo lo reescribe con -Dswagger.update=true.
    }
}
