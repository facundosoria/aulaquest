package com.utn.tpi.roadmap.e2e;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Smoke read-only del harness E2E contra el Gateway desplegado: ping público,
 * whoami del alumno, lectura del roadmap y del ranking. No escribe nada y no
 * publica eventos; sirve para confirmar que el entorno está vivo antes de
 * correr {@link FlujoCompletoE2ETest}.
 *
 * <p>Corre con el tag {@code smoke} (por defecto) y se salta si falta el
 * entorno {@code E2E_*}. Forma de correrlo: {@code docs/E2E-FLUJO-COMPLETO.md}.
 */
@Tag("smoke")
@DisplayName("Smoke E2E read-only: ping, whoami, roadmap y ranking")
class SmokeE2ETest {

    /** Cliente HTTP contra el Gateway. */
    private E2ERest rest;

    /** Cohorte del escenario. */
    private String courseId;

    /** Cookie del alumno. */
    private String studentCookie;

    /** Prepara cliente y sesión; sin entorno, salta el escenario. */
    @BeforeEach
    void setUp() {
        String gateway = E2EEnvironment.firstRequired("E2E_GATEWAY", "GATEWAY_URL");
        courseId = E2EEnvironment.required("E2E_COURSE_ID");
        rest = new E2ERest(gateway);
        studentCookie = E2EAuth.cookieFor(rest, "STUDENT");
    }

    @Test
    @DisplayName("El ping público de Roadmap responde UP por el Gateway")
    void pingPublico() {
        E2ERest.Response response = rest.get("/api/roadmap/public/ping");

        assertThat(response.status()).as("ping: %s", response.body()).isEqualTo(200);
        JsonNode data = E2EJson.data(E2EJson.parse(response.body()));
        assertThat(E2EJson.text(data, "status")).isEqualTo("UP");
    }

    @Test
    @DisplayName("whoami del alumno devuelve su identidad")
    void whoami() {
        rest.cookie(studentCookie);
        E2ERest.Response response = rest.get("/api/users/me");

        assertThat(response.status()).as("whoami: %s", response.body()).isEqualTo(200);
        JsonNode body = E2EJson.data(E2EJson.parse(response.body()));
        assertThat(E2EJson.text(body, "id")).isNotBlank();
        assertThat(E2EJson.text(body, "role")).isEqualTo("STUDENT");
    }

    @Test
    @DisplayName("El alumno lee el roadmap de la cohorte")
    void roadmap() {
        rest.cookie(studentCookie);
        E2ERest.Response response = rest.get("/api/roadmap/courses/" + courseId);

        assertThat(response.status()).as("roadmap: %s", response.body()).isEqualTo(200);
        JsonNode data = E2EJson.data(E2EJson.parse(response.body()));
        assertThat(E2EJson.text(data, "course_id")).isEqualTo(courseId);
        assertThat(data.path("sections").isArray()).isTrue();
    }

    @Test
    @DisplayName("El alumno ve el ranking de la cohorte")
    void ranking() {
        rest.cookie(studentCookie);
        E2ERest.Response response = rest.get("/api/roadmap/courses/" + courseId + "/ranking");

        assertThat(response.status()).as("ranking: %s", response.body()).isEqualTo(200);
        JsonNode data = E2EJson.data(E2EJson.parse(response.body()));
        assertThat(E2EJson.text(data, "role")).isEqualTo("STUDENT");
    }
}
