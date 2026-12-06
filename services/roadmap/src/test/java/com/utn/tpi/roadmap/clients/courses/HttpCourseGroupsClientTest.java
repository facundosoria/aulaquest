package com.utn.tpi.roadmap.clients.courses;

import com.utn.tpi.roadmap.support.BoundTestOrganization;
import org.junit.jupiter.api.extension.ExtendWith;
import com.utn.tpi.roadmap.support.TestOrganization;
import com.utn.tpi.roadmap.clients.ClientMode;
import com.utn.tpi.roadmap.clients.auth.TechnicalTokenTarget;
import com.utn.tpi.roadmap.common.organization.OrganizationContext;
import com.utn.tpi.roadmap.common.web.ApiException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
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
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.queryParam;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/** Cliente HTTP de comisiones de Courses (HT-10, T-10.2; acta T-10.1 §3.1 y §3.2). */
@ExtendWith(BoundTestOrganization.class)
class HttpCourseGroupsClientTest {

    private static final UUID COHORT = UUID.fromString("3fa85f64-5717-4562-b3fc-2c963f66afa6");

    private static final UUID GROUP_2W1 = UUID.fromString("8b1f0c5e-2a4d-4e3b-9f1a-0c7d5e2a1b34");

    private static final UUID GROUP_2W2 = UUID.fromString("c2d9e7a1-5b6f-4c8d-a3e2-1f0b9d8c7a65");

    private static final UUID STUDENT_A = UUID.fromString("a9b8c7d6-0000-4000-8000-000000000002");

    private static final UUID STUDENT_B = UUID.fromString("a9b8c7d6-0000-4000-8000-000000000004");

    private static final String GROUPS_URL = "http://gateway/api/course/course-cohorts/" + COHORT + "/groups"
            + "?organization_id=" + TestOrganization.ID;

    private static final String GROUPS_SCOPE = "groups-test-scope";

    private static final String PARTICIPANTS_SCOPE = "participants-test-scope";

    /** Scopes con los que el cliente pidió token, en orden. */
    private final List<TechnicalTokenTarget> requestedTokens = new ArrayList<>();

    private MockRestServiceServer server;

    private HttpCourseGroupsClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = builderWithProductionNaming();
        server = MockRestServiceServer.bindTo(builder).build();
        client = new HttpCourseGroupsClient(builder, properties(2, 100, ClientMode.HTTP), target -> {
            requestedTokens.add(target);
            return "technical-token";
        });
    }

    private static CourseGroupsProperties properties(int pageSize, int maxPages, ClientMode mode) {
        return properties(pageSize, maxPages, mode, Duration.ofSeconds(8));
    }

    private static CourseGroupsProperties properties(int pageSize, int maxPages, ClientMode mode,
                                                     Duration totalTimeout) {
        return new CourseGroupsProperties("http://gateway",
                "/api/course/course-cohorts/{courseCohortId}/groups",
                "/api/course/course-cohorts/{courseCohortId}/participants",
                pageSize, maxPages, Duration.ofSeconds(2), totalTimeout,
                mode == ClientMode.HTTP ? "course-test-audience" : "",
                mode == ClientMode.HTTP ? GROUPS_SCOPE : "",
                mode == ClientMode.HTTP ? PARTICIPANTS_SCOPE : "", mode);
    }

    private static String participantsUrl(int page) {
        return "http://gateway/api/course/course-cohorts/" + COHORT
                + "/participants?role=STUDENT&page=" + page + "&size=2&organization_id="
                + TestOrganization.ID;
    }

    /**
     * Builder con un mapper en snake_case: fija los nombres del wire de Courses con
     * {@code @JsonProperty} explícito, sin depender de ninguna estrategia global.
     */
    private static RestClient.Builder builderWithProductionNaming() {
        JsonMapper mapper = JsonMapper.builder()
                .propertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE)
                .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                .build();
        return RestClient.builder()
                .messageConverters(List.of(new JacksonJsonHttpMessageConverter(mapper)));
    }

    private static String group(UUID id, String name) {
        return """
                {"id":"%s","course_cohort_id":"%s","name":"%s"}""".formatted(id, COHORT, name);
    }

    private static String participant(UUID userId, String role, String status, String groups) {
        return """
                {"id":"%s","user_id":%s,"role":"%s","status":"%s","first_name":"x","groups":%s}"""
                .formatted(UUID.randomUUID(), userId == null ? "null" : "\"" + userId + "\"", role, status, groups);
    }

    private static String page(int page, int totalPages, String... participants) {
        return """
                {"content":[%s],"page":%d,"size":2,"page_size":2,"total":3,"total_elements":3,"total_pages":%d}"""
                .formatted(String.join(",", participants), page, totalPages);
    }

    @Test
    @DisplayName("devuelve las comisiones de la cohorte ordenadas por nombre, con el token de su scope")
    void returnsCohortGroupsSortedByName() {
        server.expect(requestTo(GROUPS_URL))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer technical-token"))
                .andRespond(withSuccess("[" + group(GROUP_2W2, "2W2") + "," + group(GROUP_2W1, " 2W1 ") + "]",
                        MediaType.APPLICATION_JSON));

        List<CourseGroup> groups = client.groupsOf(COHORT);

        assertThat(groups).containsExactly(new CourseGroup(GROUP_2W1, "2W1"), new CourseGroup(GROUP_2W2, "2W2"));
        assertThat(requestedTokens).containsExactly(new TechnicalTokenTarget("course-test-audience", GROUPS_SCOPE));
        server.verify();
    }

    @Test
    @DisplayName("una cohorte sin comisiones devuelve lista vacía, no un error")
    void cohortWithoutGroupsIsEmpty() {
        server.expect(requestTo(GROUPS_URL)).andRespond(withSuccess("[]", MediaType.APPLICATION_JSON));

        assertThat(client.groupsOf(COHORT)).isEmpty();
    }

    @Test
    @DisplayName("un alumno en 2W1 y 2W2 recibe las dos comisiones; otro sin comisión figura con lista vacía")
    void returnsEveryGroupOfEachStudent() {
        server.expect(requestTo(participantsUrl(0)))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer technical-token"))
                .andRespond(withSuccess(page(0, 1,
                        participant(STUDENT_A, "STUDENT", "VALIDATED",
                                "[" + group(GROUP_2W2, "2W2") + "," + group(GROUP_2W1, "2W1") + "]"),
                        participant(STUDENT_B, "STUDENT", "VALIDATED", "[]")), MediaType.APPLICATION_JSON));

        Map<UUID, List<CourseGroup>> byStudent = client.groupsByStudent(COHORT);

        assertThat(byStudent).containsOnlyKeys(STUDENT_A, STUDENT_B);
        assertThat(byStudent.get(STUDENT_A))
                .containsExactly(new CourseGroup(GROUP_2W1, "2W1"), new CourseGroup(GROUP_2W2, "2W2"));
        assertThat(byStudent.get(STUDENT_B)).isEmpty();
        assertThat(requestedTokens)
                .containsExactly(new TechnicalTokenTarget("course-test-audience", PARTICIPANTS_SCOPE));
        server.verify();
    }

    @Test
    @DisplayName("recorre todas las páginas de participantes en un lote, sin una llamada por alumno")
    void readsEveryPage() {
        server.expect(requestTo(participantsUrl(0))).andRespond(withSuccess(page(0, 2,
                participant(STUDENT_A, "STUDENT", "VALIDATED", "[" + group(GROUP_2W1, "2W1") + "]"),
                participant(UUID.randomUUID(), "STUDENT", "VALIDATED", "[]")), MediaType.APPLICATION_JSON));
        server.expect(requestTo(participantsUrl(1))).andRespond(withSuccess(page(1, 2,
                participant(STUDENT_B, "STUDENT", "VALIDATED", "[" + group(GROUP_2W2, "2W2") + "]")),
                MediaType.APPLICATION_JSON));

        Map<UUID, List<CourseGroup>> byStudent = client.groupsByStudent(COHORT);

        assertThat(byStudent).hasSize(3);
        assertThat(byStudent.get(STUDENT_A)).containsExactly(new CourseGroup(GROUP_2W1, "2W1"));
        assertThat(byStudent.get(STUDENT_B)).containsExactly(new CourseGroup(GROUP_2W2, "2W2"));
        server.verify();
    }

    @Test
    @DisplayName("descarta docentes, matrículas no validadas y filas sin usuario")
    void keepsOnlyValidatedStudentsWithUser() {
        UUID professor = UUID.randomUUID();
        UUID pending = UUID.randomUUID();
        UUID withdrawn = UUID.randomUUID();
        String inGroup = "[" + group(GROUP_2W1, "2W1") + "]";
        server.expect(requestTo(participantsUrl(0))).andRespond(withSuccess(page(0, 1,
                participant(STUDENT_A, "STUDENT", "VALIDATED", inGroup),
                participant(professor, "PROFESSOR", "ACTIVE", "[]"),
                participant(pending, "STUDENT", "PENDING", inGroup),
                participant(withdrawn, "STUDENT", "WITHDRAWN", inGroup),
                participant(null, "STUDENT", "PENDING", "[]")), MediaType.APPLICATION_JSON));

        assertThat(client.groupsByStudent(COHORT)).containsOnlyKeys(STUDENT_A);
    }

    @Test
    @DisplayName("un alumno repetido entre páginas une sus comisiones sin duplicarlas")
    void mergesARepeatedStudent() {
        server.expect(requestTo(participantsUrl(0))).andRespond(withSuccess(page(0, 2,
                participant(STUDENT_A, "STUDENT", "VALIDATED", "[" + group(GROUP_2W1, "2W1") + "]")),
                MediaType.APPLICATION_JSON));
        server.expect(requestTo(participantsUrl(1))).andRespond(withSuccess(page(1, 2,
                participant(STUDENT_A, "STUDENT", "VALIDATED",
                        "[" + group(GROUP_2W1, "2W1") + "," + group(GROUP_2W2, "2W2") + "]")),
                MediaType.APPLICATION_JSON));

        assertThat(client.groupsByStudent(COHORT).get(STUDENT_A))
                .containsExactly(new CourseGroup(GROUP_2W1, "2W1"), new CourseGroup(GROUP_2W2, "2W2"));
    }

    @Test
    @DisplayName("una cohorte sin participantes devuelve mapa vacío con una sola llamada")
    void cohortWithoutParticipantsIsEmpty() {
        server.expect(requestTo(participantsUrl(0)))
                .andRespond(withSuccess(page(0, 0), MediaType.APPLICATION_JSON));

        assertThat(client.groupsByStudent(COHORT)).isEmpty();
        server.verify();
    }

    @Test
    @DisplayName("un 404 de Courses es cohorte inexistente, no una caída")
    void notFoundIsNotAnOutage() {
        server.expect(requestTo(GROUPS_URL)).andRespond(withStatus(HttpStatus.NOT_FOUND));
        server.expect(requestTo(participantsUrl(0))).andRespond(withStatus(HttpStatus.NOT_FOUND));

        assertThatExceptionOfType(ApiException.class)
                .isThrownBy(() -> client.groupsOf(COHORT))
                .isNotInstanceOf(GroupsUnavailableException.class)
                .satisfies(e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
        assertThatExceptionOfType(ApiException.class)
                .isThrownBy(() -> client.groupsByStudent(COHORT))
                .isNotInstanceOf(GroupsUnavailableException.class)
                .satisfies(e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
    }

    @Test
    @DisplayName("un 403 por falta de scope es indisponibilidad explícita, no lista vacía")
    void forbiddenIsUnavailable() {
        server.expect(requestTo(GROUPS_URL)).andRespond(withStatus(HttpStatus.FORBIDDEN));
        server.expect(requestTo(participantsUrl(0))).andRespond(withStatus(HttpStatus.FORBIDDEN));

        assertThatExceptionOfType(GroupsUnavailableException.class).isThrownBy(() -> client.groupsOf(COHORT));
        assertThatExceptionOfType(GroupsUnavailableException.class)
                .isThrownBy(() -> client.groupsByStudent(COHORT))
                .satisfies(e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE));
    }

    @Test
    @DisplayName("un 5xx en una página intermedia es indisponibilidad: nunca un resultado parcial")
    void serverErrorOnALaterPageIsUnavailable() {
        server.expect(requestTo(participantsUrl(0))).andRespond(withSuccess(page(0, 2,
                participant(STUDENT_A, "STUDENT", "VALIDATED", "[]")), MediaType.APPLICATION_JSON));
        server.expect(requestTo(participantsUrl(1))).andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR));

        assertThatExceptionOfType(GroupsUnavailableException.class)
                .isThrownBy(() -> client.groupsByStudent(COHORT));
    }

    @Test
    @DisplayName("una página sin metadatos o un cuerpo vacío no se toman como 'sin comisiones'")
    void malformedResponsesAreUnavailable() {
        server.expect(requestTo(participantsUrl(0)))
                .andRespond(withSuccess("{\"content\":[]}", MediaType.APPLICATION_JSON));
        server.expect(requestTo(GROUPS_URL)).andRespond(withSuccess("null", MediaType.APPLICATION_JSON));

        assertThatExceptionOfType(GroupsUnavailableException.class)
                .isThrownBy(() -> client.groupsByStudent(COHORT));
        assertThatExceptionOfType(GroupsUnavailableException.class).isThrownBy(() -> client.groupsOf(COHORT));
    }

    @Test
    @DisplayName("corta la lectura si Courses informa más páginas que el máximo configurado")
    void stopsAtTheConfiguredMaxPages() {
        RestClient.Builder builder = builderWithProductionNaming();
        MockRestServiceServer limitedServer = MockRestServiceServer.bindTo(builder).build();
        HttpCourseGroupsClient limited = new HttpCourseGroupsClient(builder, properties(2, 1, ClientMode.HTTP),
                target -> "technical-token");
        limitedServer.expect(requestTo(participantsUrl(0))).andRespond(withSuccess(page(0, 5,
                participant(STUDENT_A, "STUDENT", "VALIDATED", "[]")), MediaType.APPLICATION_JSON));

        assertThatExceptionOfType(GroupsUnavailableException.class)
                .isThrownBy(() -> limited.groupsByStudent(COHORT));
        limitedServer.verify();
    }

    @Test
    @DisplayName("vencido el tiempo total no pide otra página y queda indisponible")
    void stopsWhenTheTotalTimeoutExpires() {
        RestClient.Builder builder = builderWithProductionNaming();
        MockRestServiceServer limitedServer = MockRestServiceServer.bindTo(builder).build();
        HttpCourseGroupsClient limited = new HttpCourseGroupsClient(builder,
                properties(2, 100, ClientMode.HTTP, Duration.ZERO), target -> "technical-token");
        limitedServer.expect(requestTo(participantsUrl(0))).andRespond(withSuccess(page(0, 2,
                participant(STUDENT_A, "STUDENT", "VALIDATED", "[]")), MediaType.APPLICATION_JSON));

        assertThatExceptionOfType(GroupsUnavailableException.class)
                .isThrownBy(() -> limited.groupsByStudent(COHORT));
        limitedServer.verify();
    }

    @Test
    @DisplayName("sin audience/scope el token no se emite: indisponibilidad, no lista vacía")
    void missingTokenIsUnavailable() {
        HttpCourseGroupsClient noTokenClient = new HttpCourseGroupsClient(builderWithProductionNaming(),
                properties(2, 100, ClientMode.STUB), target -> "technical-token");

        assertThatExceptionOfType(GroupsUnavailableException.class)
                .isThrownBy(() -> noTokenClient.groupsOf(COHORT));
        assertThatExceptionOfType(GroupsUnavailableException.class)
                .isThrownBy(() -> noTokenClient.groupsByStudent(COHORT));
    }

    @Test
    @DisplayName("asserts the request organization with organization_id, as Courses requires for a service token")
    void sendsTheRequestOrganization() {
        UUID organizationId = UUID.randomUUID();
        server.expect(requestTo(startsWith("http://gateway/api/course/course-cohorts/" + COHORT + "/groups")))
                .andExpect(queryParam("organization_id", organizationId.toString()))
                .andRespond(withSuccess("[]", MediaType.APPLICATION_JSON));

        OrganizationContext.withOrganization(organizationId, () -> client.groupsOf(COHORT));

        server.verify();
    }
}
