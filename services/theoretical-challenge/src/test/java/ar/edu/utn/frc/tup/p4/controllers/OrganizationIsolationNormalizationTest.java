package ar.edu.utn.frc.tup.p4.controllers;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

/** Issue #182: the 404 normalization of {@link OrganizationIsolationIntegrationTest} keeps the body valid. */
class OrganizationIsolationNormalizationTest {

    private final JsonMapper mapper = JsonMapper.builder().build();

    @Test
    @DisplayName("Issue #182 - a numeric id that also appears in 404 is replaced only as a whole value or token")
    void aDigitIdDoesNotTouchTheStatus() {
        final JsonNode body = mapper.readTree("""
                {"status": 404, "item_id": 4, "path": "/items/4", "message": "item 40 not 4",
                 "timestamp": "2026-11-04T00:00:00Z"}""");

        final JsonNode normalized = OrganizationIsolationIntegrationTest.normalized(body, "4");

        assertThat(normalized.get("status").asInt()).isEqualTo(404);
        assertThat(normalized.get("item_id").asString()).isEqualTo("{id}");
        assertThat(normalized.get("path").asString()).isEqualTo("/items/{id}");
        assertThat(normalized.get("message").asString()).isEqualTo("item 40 not {id}");
        assertThat(normalized.has("timestamp")).isFalse();
    }

    @Test
    @DisplayName("Issue #182 - a foreign and a missing 404 with different ids normalize to the same body")
    void differentIdsNormalizeAlike() {
        final JsonNode foreign = mapper.readTree("{\"status\": 404, \"path\": \"/items/4\", \"timestamp\": \"a\"}");
        final JsonNode missing = mapper.readTree("{\"status\": 404, \"path\": \"/items/99\", \"timestamp\": \"b\"}");

        assertThat(OrganizationIsolationIntegrationTest.normalized(foreign, "4"))
                .isEqualTo(OrganizationIsolationIntegrationTest.normalized(missing, "99"));
    }

    @Test
    @DisplayName("Issue #182 - an id equal to 404 does not replace the HTTP status")
    void anIdOf404KeepsTheStatus() {
        final JsonNode body = mapper.readTree("{\"status\": 404, \"instance\": \"/items/404\"}");

        final JsonNode normalized = OrganizationIsolationIntegrationTest.normalized(body, "404");

        assertThat(normalized.get("status").asInt()).isEqualTo(404);
        assertThat(normalized.get("instance").asString()).isEqualTo("/items/{id}");
    }
}
