package com.utn.tpi.roadmap.clients.courses;

import com.utn.tpi.roadmap.clients.ClientMode;
import com.utn.tpi.roadmap.support.BoundTestOrganization;
import com.utn.tpi.roadmap.support.TestOrganization;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.PropertyNamingStrategies;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.queryParam;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/** Cliente HTTP de cohortes del docente en Courses (F-05). */
@ExtendWith(BoundTestOrganization.class)
class HttpCourseCohortsClientTest {

    private static final UUID PROFESSOR = UUID.fromString("0c5bffcc-5fab-4338-9ef5-e15631eb8bd6");

    private static final String URL = "http://gateway/api/course/course-cohorts?professor_id=" + PROFESSOR
            + "&status=ACTIVE&page=0&size=100&organization_id=" + TestOrganization.ID;

    private MockRestServiceServer server;

    private HttpCourseCohortsClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = builderWithProductionNaming();
        server = MockRestServiceServer.bindTo(builder).build();
        CourseCohortsProperties properties = new CourseCohortsProperties("http://gateway",
                "/api/course/course-cohorts", "ACTIVE", 100, Duration.ofSeconds(2), Duration.ofMinutes(1),
                "course-test-audience", "course-test-scope", ClientMode.HTTP);
        client = new HttpCourseCohortsClient(builder, properties, target -> "technical-token");
    }

    private static RestClient.Builder builderWithProductionNaming() {
        JsonMapper mapper = JsonMapper.builder()
                .propertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE)
                .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                .build();
        return RestClient.builder()
                .messageConverters(List.of(new JacksonJsonHttpMessageConverter(mapper)));
    }

    @Test
    @DisplayName("lee las cohortes activas del docente en una sola llamada")
    void readsActiveCohortsOnce() {
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        server.expect(requestTo(URL))
                .andExpect(queryParam("professor_id", PROFESSOR.toString()))
                .andExpect(queryParam("status", "ACTIVE"))
                .andExpect(queryParam("page", "0"))
                .andExpect(queryParam("size", "100"))
                .andExpect(queryParam("organization_id", TestOrganization.ID.toString()))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer technical-token"))
                .andRespond(withSuccess("""
                        {"content":[{"id":"%s"},{"id":"%s"},{"id":"%s"}],"total_pages":1}
                        """.formatted(first, second, first), MediaType.APPLICATION_JSON));

        Set<UUID> cohorts = client.activeCohortIds(PROFESSOR);

        assertThat(cohorts).containsExactlyInAnyOrder(first, second);
        server.verify();
    }

    @Test
    @DisplayName("recorre todas las páginas del listado")
    void readsEveryPage() {
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        server.expect(requestTo(URL)).andRespond(withSuccess("""
                {"content":[{"id":"%s"}],"total_pages":2}
                """.formatted(first), MediaType.APPLICATION_JSON));
        server.expect(requestTo(URL.replace("page=0", "page=1"))).andRespond(withSuccess("""
                {"content":[{"id":"%s"}],"total_pages":2}
                """.formatted(second), MediaType.APPLICATION_JSON));

        assertThat(client.activeCohortIds(PROFESSOR)).containsExactlyInAnyOrder(first, second);
        server.verify();
    }

    @Test
    @DisplayName("si falla una página posterior no devuelve una lista truncada")
    void failingLaterPageIsUnavailable() {
        server.expect(requestTo(URL)).andRespond(withSuccess("""
                {"content":[{"id":"%s"}],"total_pages":2}
                """.formatted(UUID.randomUUID()), MediaType.APPLICATION_JSON));
        server.expect(requestTo(URL.replace("page=0", "page=1")))
                .andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR));

        assertThatExceptionOfType(CohortsUnavailableException.class)
                .isThrownBy(() -> client.activeCohortIds(PROFESSOR));
    }

    @Test
    @DisplayName("sin total_pages y con la página llena falla cerrado")
    void missingTotalPagesWithFullPageIsUnavailable() {
        StringBuilder items = new StringBuilder();
        for (int i = 0; i < 100; i++) {
            items.append(i == 0 ? "" : ",").append("{\"id\":\"").append(UUID.randomUUID()).append("\"}");
        }
        // Cada página llena sin total_pages sigue pidiendo la siguiente hasta el tope duro.
        server.expect(org.springframework.test.web.client.ExpectedCount.manyTimes(),
                        org.springframework.test.web.client.match.MockRestRequestMatchers.anything())
                .andRespond(withSuccess("{\"content\":[" + items + "]}", MediaType.APPLICATION_JSON));

        assertThatExceptionOfType(CohortsUnavailableException.class)
                .isThrownBy(() -> client.activeCohortIds(PROFESSOR));
    }

    @Test
    @DisplayName("sin total_pages y con la página no llena es la última")
    void missingTotalPagesWithShortPageIsComplete() {
        UUID cohort = UUID.randomUUID();
        server.expect(requestTo(URL)).andRespond(withSuccess("""
                {"content":[{"id":"%s"}]}
                """.formatted(cohort), MediaType.APPLICATION_JSON));

        assertThat(client.activeCohortIds(PROFESSOR)).containsExactly(cohort);
    }

    @Test
    @DisplayName("un total_pages por encima del tope duro falla cerrado")
    void totalPagesAboveTheCapIsUnavailable() {
        server.expect(org.springframework.test.web.client.ExpectedCount.manyTimes(),
                        org.springframework.test.web.client.match.MockRestRequestMatchers.anything())
                .andRespond(withSuccess("{\"content\":[{\"id\":\"" + UUID.randomUUID()
                        + "\"}],\"total_pages\":1000}", MediaType.APPLICATION_JSON));

        assertThatExceptionOfType(CohortsUnavailableException.class)
                .isThrownBy(() -> client.activeCohortIds(PROFESSOR));
    }

    @Test
    @DisplayName("reutiliza la foto cacheada sin volver a llamar a Courses")
    void reusesTheCachedSnapshot() {
        UUID cohort = UUID.randomUUID();
        server.expect(requestTo(URL)).andRespond(withSuccess("""
                {"content":[{"id":"%s"}],"total_pages":1}
                """.formatted(cohort), MediaType.APPLICATION_JSON));

        client.activeCohortIds(PROFESSOR);
        client.activeCohortIds(PROFESSOR);

        assertThat(client.activeCohortIds(PROFESSOR)).containsExactly(cohort);
        server.verify();
    }

    @Test
    @DisplayName("una caída de Courses es indisponibilidad, nunca lista vacía")
    void outageIsUnavailable() {
        server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR));

        assertThatExceptionOfType(CohortsUnavailableException.class)
                .isThrownBy(() -> client.activeCohortIds(PROFESSOR));
    }

    @Test
    @DisplayName("una respuesta sin contenido no se interpreta como docente sin cohortes")
    void missingContentIsUnavailable() {
        server.expect(requestTo(URL)).andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));

        assertThatExceptionOfType(CohortsUnavailableException.class)
                .isThrownBy(() -> client.activeCohortIds(PROFESSOR));
    }

    @Test
    @DisplayName("sin audience/scope el token no se emite: indisponibilidad")
    void missingTokenIsUnavailable() {
        CourseCohortsProperties noToken = new CourseCohortsProperties("http://gateway",
                "/api/course/course-cohorts", "ACTIVE", 100, Duration.ofSeconds(2), Duration.ofMinutes(1),
                "", "", ClientMode.STUB);
        HttpCourseCohortsClient noTokenClient = new HttpCourseCohortsClient(builderWithProductionNaming(),
                noToken, target -> "technical-token");

        assertThatExceptionOfType(CohortsUnavailableException.class)
                .isThrownBy(() -> noTokenClient.activeCohortIds(PROFESSOR));
    }
}
