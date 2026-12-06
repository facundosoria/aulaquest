package ar.edu.utn.frc.tup.p4.validation.impl;

import ar.edu.utn.frc.tup.p4.grading.impl.DragAndDropImageCorrector;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.net.InetSocketAddress;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("HU39: la URL de imagen es solo un dato, sin solicitudes HTTP salientes")
class DragAndDropImageSecurityTest {
    private static final JsonMapper MAPPER = JsonMapper.builder().build();
    private final AtomicInteger requests = new AtomicInteger();
    private HttpServer server;

    @BeforeEach
    void setUp() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            requests.incrementAndGet();
            exchange.sendResponseHeaders(200, -1);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    @DisplayName("Validar y corregir una imagen interna no visita su URL")
    void validateAndScore_shouldNotSendHttpRequests_whenImageUrlPointsToInternalServer() {
        String url = "http://127.0.0.1:" + server.getAddress().getPort() + "/private-image";
        var payload = MAPPER.createObjectNode().put("image_url", url);
        payload.putArray("markers").add("Capital");
        payload.putArray("zones").addObject().put("id", "capital")
                .put("shape", "point").put("x", 10).put("y", 20);
        var criterion = MAPPER.readTree("""
                {"matches":[{"marker_index":0,"zone_id":"capital","shape":"point",
                  "x":10,"y":20,"tolerance":0}]}
                """);
        var response = MAPPER.readTree("{\"drops\":[{\"marker_index\":0,\"x\":10,\"y\":20}]}");

        var violations = new DragAndDropImagePayloadValidator().validate(payload, criterion);
        var score = new DragAndDropImageCorrector().score(criterion, response);

        assertThat(violations).isEmpty();
        assertThat(score).isEqualByComparingTo("1");
        assertThat(requests.get()).as("El backend no debe visitar la URL de la imagen").isZero();
    }
}
