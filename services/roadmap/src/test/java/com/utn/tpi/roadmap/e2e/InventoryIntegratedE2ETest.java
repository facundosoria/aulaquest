package com.utn.tpi.roadmap.e2e;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * E2E de inventario contra el entorno integrado (T-09.6, HU-40/HU-16): caja
 * negra por Gateway real, perfil {@code integrated}, sin ningún doble. Corre
 * con el perfil {@code -Pe2e} (tag {@code e2e}); en el {@code verify} normal
 * queda excluido por {@code surefire.excludedGroups}.
 *
 * <p>La autenticación de persona viaja en la cookie {@code fu_at} mediante el
 * harness ({@link E2EAuth} + {@link E2ERest}); nunca como {@code Authorization:
 * Bearer}. El Bearer por header se usa solo para el token de servicio del Gate
 * (servicio a servicio), que es su mecanismo correcto y el harness no cubre.
 *
 * <p>Contrato de entorno (variables {@code E2E_*}, con su system property
 * equivalente): {@code E2E_GATEWAY} (o {@code GATEWAY_URL}),
 * {@code E2E_STUDENT_COOKIE} o login de alumno ({@code E2E_STUDENT_EMAIL} más
 * {@code E2E_STUDENT_PASSWORD}, con {@code E2E_STUDENT_2FA_CODE} o
 * {@code E2E_MAILBOX_URL}), {@code E2E_COURSE_ID}, {@code E2E_STUDENT_ID}
 * (opcional si el whoami lo resuelve) y, para el Gate, {@code E2E_NODE_ID} más
 * {@code E2E_SERVICE_TOKEN} (Bearer técnico {@code client_credentials}). Si
 * falta alguno, el escenario se salta, no falla.
 */
@Tag("e2e")
class InventoryIntegratedE2ETest {

    /** Vocabulario cerrado de `reason` del Gate (v3, HU-15). */
    private static final Set<String> GATE_REASONS = Set.of("not_enrolled", "course_archived",
            "content_not_read", "prerequisite_pending", "no_lives");

    /** Cliente HTTP contra el Gateway real, autenticado como alumno. */
    private E2ERest gateway;

    /**
     * Cliente mínimo solo para la llamada servicio a servicio del Gate: el
     * harness no tiene concepto de token de servicio y el Bearer por header es
     * su mecanismo correcto. Nunca lleva token de persona.
     */
    private RestClient serviceGateway;

    /** Curso-cohorte del escenario. */
    private String courseId;

    /** Alumno del escenario. */
    private String studentId;

    /** Prepara el cliente y exige el contrato mínimo de entorno. */
    @BeforeEach
    void setUp() {
        String baseUrl = E2EEnvironment.firstRequired("E2E_GATEWAY", "GATEWAY_URL");
        courseId = E2EEnvironment.required("E2E_COURSE_ID");
        gateway = new E2ERest(baseUrl);
        gateway.cookie(E2EAuth.cookieFor(gateway, "STUDENT"));
        serviceGateway = RestClient.builder().baseUrl(baseUrl).build();
        studentId = E2EEnvironment.get("E2E_STUDENT_ID");
        if (studentId == null) {
            E2ERest.Response me = gateway.get("/api/users/me");
            assumeTrue(me.status() == 200, "whoami no disponible (HTTP " + me.status() + ")");
            JsonNode body = E2EJson.data(E2EJson.parse(me.body()));
            assertThat(E2EJson.text(body, "role")).isEqualTo("STUDENT");
            studentId = E2EJson.text(body, "id");
            assumeTrue(studentId != null && !studentId.isBlank(), "whoami sin id de alumno");
        }
    }

    @Test
    @DisplayName("T-09.6: el Gateway rutea el ping público de Roadmap")
    void gatewayRoutesPublicPing() {
        gateway.cookie(null);
        E2ERest.Response response = gateway.get("/api/roadmap/public/ping");

        assertThat(response.status()).as("ping: %s", response.body()).isEqualTo(200);
    }

    @Test
    @DisplayName("T-09.6: el alumno ve su inventario vigente con ítems reales")
    void studentSeesCurrentInventory() {
        JsonNode data = data(inventory());

        assertThat(data.path("student_id").asText()).isEqualTo(studentId);
        assertThat(data.path("course_id").asText()).isEqualTo(courseId);
        assertThat(data.path("stale").asBoolean()).isFalse();
        assertThat(data.path("items").size()).isGreaterThan(0);
        assertThat(data.path("items").path(0).path("item_effect").asText()).isNotBlank();
        assertThat(data.path("items").path(0).path("status").asText()).isNotBlank();
    }

    @Test
    @DisplayName("T-09.6: dos lecturas seguidas traen el mismo estado de ítems")
    void repeatedReadsAreConsistent() {
        JsonNode first = data(inventory());
        JsonNode second = data(inventory());

        assertThat(first.path("items").size()).isGreaterThan(0);
        assertThat(second.path("items").size()).isGreaterThan(0);
        assertThat(second.path("items").path(0).path("item_instance_id").asText())
                .isEqualTo(first.path("items").path(0).path("item_instance_id").asText());
        assertThat(second.path("items").path(0).path("status").asText())
                .isEqualTo(first.path("items").path(0).path("status").asText());
    }

    @Test
    @DisplayName("T-09.6: el alumno no puede consultar el Gate (solo servicio a servicio)")
    void studentIsForbiddenOnEligibility() {
        String nodeId = E2EEnvironment.required("E2E_NODE_ID");

        E2ERest.Response response = gateway.get("/api/roadmap/courses/" + courseId + "/students/" + studentId
                + "/nodes/" + nodeId + "/eligibility");

        assertThat(response.status()).as("gate alumno: %s", response.body()).isIn(401, 403);
    }

    @Test
    @DisplayName("T-09.6: el servicio consulta el Gate con vocabulario cerrado")
    void serviceGetsEligibilityWithClosedVocabulary() {
        String nodeId = E2EEnvironment.required("E2E_NODE_ID");
        String serviceToken = E2EEnvironment.required("E2E_SERVICE_TOKEN");
        ResponseEntity<String> response = serviceGateway.get()
                .uri("/api/roadmap/courses/{courseId}/students/{studentId}/nodes/{nodeId}/eligibility",
                        courseId, studentId, nodeId)
                .headers(headers -> headers.setBearerAuth(serviceToken))
                .retrieve()
                .toEntity(String.class);

        assertThat(response.getStatusCode().value()).isEqualTo(200);
        JsonNode data = data(response.getBody());
        assertThat(data.path("eligible").isBoolean()).isTrue();
        if (data.path("eligible").asBoolean()) {
            assertThat(data.path("reason").isNull()).isTrue();
        } else {
            assertThat(data.path("reason").asText()).isIn(GATE_REASONS);
        }
    }

    /**
     * @return cuerpo del inventario del alumno del escenario
     */
    private E2ERest.Response inventory() {
        return gateway.get("/api/roadmap/courses/" + courseId + "/inventory");
    }

    /**
     * @param body respuesta JSON del wire
     * @return nodo {@code data} de la envolvente
     */
    private static JsonNode data(String body) {
        return E2EJson.data(E2EJson.parse(body));
    }

    /**
     * @param response respuesta HTTP del wire
     * @return nodo {@code data} de la envolvente
     */
    private static JsonNode data(E2ERest.Response response) {
        assertThat(response.status()).as("inventario: %s", response.body()).isEqualTo(200);
        return data(response.body());
    }
}
