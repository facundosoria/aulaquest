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
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.queryParam;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/**
 * Cliente HTTP del lote de participantes de Courses (HU-48, T9; acta T-10.1 §3.2):
 * wire snake_case, paginado y con token de servicio.
 */
@ExtendWith(BoundTestOrganization.class)
class HttpCourseParticipantsClientTest {

    private static final UUID COHORT = UUID.fromString("3fa85f64-5717-4562-b3fc-2c963f66afa6");

    private static final UUID STUDENT_A = UUID.fromString("a9b8c7d6-0000-4000-8000-000000000002");

    private static final UUID STUDENT_B = UUID.fromString("a9b8c7d6-0000-4000-8000-000000000004");

    private static final String PARTICIPANTS_SCOPE = "participants-test-scope";

    /** Scopes con los que el cliente pidió token, en orden. */
    private final List<TechnicalTokenTarget> requestedTokens = new ArrayList<>();

    private MockRestServiceServer server;

    private HttpCourseParticipantsClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = builderWithProductionNaming();
        server = MockRestServiceServer.bindTo(builder).build();
        client = new HttpCourseParticipantsClient(builder, properties(2, 100, ClientMode.HTTP), target -> {
            requestedTokens.add(target);
            return "technical-token";
        });
    }

    private static CourseParticipantsProperties properties(int pageSize, int maxPages, ClientMode mode) {
        return properties(pageSize, maxPages, mode, Duration.ofSeconds(8));
    }

    private static CourseParticipantsProperties properties(int pageSize, int maxPages, ClientMode mode,
                                                           Duration totalTimeout) {
        return new CourseParticipantsProperties("http://gateway",
                "/api/course/course-cohorts/{courseCohortId}/participants",
                pageSize, maxPages, Duration.ofSeconds(2), totalTimeout, Duration.ofSeconds(30),
                mode == ClientMode.HTTP ? "course-test-audience" : "",
                mode == ClientMode.HTTP ? PARTICIPANTS_SCOPE : "", mode);
    }

    private static String participantsUrl(int page) {
        return "http://gateway/api/course/course-cohorts/" + COHORT
                + "/participants?role=STUDENT&page=" + page + "&size=2&organization_id="
                + TestOrganization.ID;
    }

    /**
     * Builder con un mapper en snake_case: fija los nombres del wire de Courses
     * con {@code @JsonProperty} explícito, sin depender de ninguna estrategia global.
     */
    private static RestClient.Builder builderWithProductionNaming() {
        JsonMapper mapper = JsonMapper.builder()
                .propertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE)
                .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                .build();
        return RestClient.builder()
                .messageConverters(List.of(new JacksonJsonHttpMessageConverter(mapper)));
    }

    private static String participant(UUID userId, String role, String status) {
        return """
                {"id":"%s","user_id":%s,"role":"%s","status":"%s","first_name":"x","groups":[]}"""
                .formatted(UUID.randomUUID(), userId == null ? "null" : "\"" + userId + "\"", role, status);
    }

    private static String page(int page, int totalPages, String... participants) {
        return """
                {"content":[%s],"page":%d,"size":2,"page_size":2,"total":3,"total_elements":3,"total_pages":%d}"""
                .formatted(String.join(",", participants), page, totalPages);
    }

    @Test
    @DisplayName("trae los studentId validados de todas las páginas, con el token de su scope")
    void returnsValidatedStudentIdsAcrossPages() {
        server.expect(requestTo(participantsUrl(0)))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer technical-token"))
                .andRespond(withSuccess(page(0, 2,
                        participant(STUDENT_A, "STUDENT", "VALIDATED")), MediaType.APPLICATION_JSON));
        server.expect(requestTo(participantsUrl(1))).andRespond(withSuccess(page(1, 2,
                participant(STUDENT_B, "STUDENT", "VALIDATED")), MediaType.APPLICATION_JSON));

        Set<UUID> studentIds = client.validatedStudentIds(COHORT);

        assertThat(studentIds).containsExactlyInAnyOrder(STUDENT_A, STUDENT_B);
        assertThat(requestedTokens)
                .containsExactly(new TechnicalTokenTarget("course-test-audience", PARTICIPANTS_SCOPE));
        server.verify();
    }

    @Test
    @DisplayName("descarta docentes, matrículas no validadas y filas sin usuario")
    void keepsOnlyValidatedStudentsWithUser() {
        server.expect(requestTo(participantsUrl(0))).andRespond(withSuccess(page(0, 1,
                participant(STUDENT_A, "STUDENT", "VALIDATED"),
                participant(UUID.randomUUID(), "PROFESSOR", "ACTIVE"),
                participant(UUID.randomUUID(), "STUDENT", "PENDING"),
                participant(UUID.randomUUID(), "STUDENT", "WITHDRAWN"),
                participant(null, "STUDENT", "PENDING")), MediaType.APPLICATION_JSON));

        assertThat(client.validatedStudentIds(COHORT)).containsExactly(STUDENT_A);
    }

    @Test
    @DisplayName("un alumno repetido entre páginas no se duplica")
    void dedupesARepeatedStudent() {
        server.expect(requestTo(participantsUrl(0))).andRespond(withSuccess(page(0, 2,
                participant(STUDENT_A, "STUDENT", "VALIDATED")), MediaType.APPLICATION_JSON));
        server.expect(requestTo(participantsUrl(1))).andRespond(withSuccess(page(1, 2,
                participant(STUDENT_A, "STUDENT", "VALIDATED")), MediaType.APPLICATION_JSON));

        assertThat(client.validatedStudentIds(COHORT)).containsExactly(STUDENT_A);
        server.verify();
    }

    @Test
    @DisplayName("una cohorte sin participantes devuelve conjunto vacío con una sola llamada")
    void cohortWithoutParticipantsIsEmpty() {
        server.expect(requestTo(participantsUrl(0)))
                .andRespond(withSuccess(page(0, 0), MediaType.APPLICATION_JSON));

        assertThat(client.validatedStudentIds(COHORT)).isEmpty();
        server.verify();
    }

    @Test
    @DisplayName("un 404 de Courses es cohorte inexistente, no una caída")
    void notFoundIsNotAnOutage() {
        server.expect(requestTo(participantsUrl(0))).andRespond(withStatus(HttpStatus.NOT_FOUND));

        assertThatExceptionOfType(ApiException.class)
                .isThrownBy(() -> client.validatedStudentIds(COHORT))
                .isNotInstanceOf(ParticipantsUnavailableException.class)
                .satisfies(e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
    }

    @Test
    @DisplayName("un 403 por falta de scope es indisponibilidad explícita, no conjunto vacío")
    void forbiddenIsUnavailable() {
        server.expect(requestTo(participantsUrl(0))).andRespond(withStatus(HttpStatus.FORBIDDEN));

        assertThatExceptionOfType(ParticipantsUnavailableException.class)
                .isThrownBy(() -> client.validatedStudentIds(COHORT))
                .satisfies(e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE));
    }

    @Test
    @DisplayName("un 5xx en una página intermedia es indisponibilidad: nunca un resultado parcial")
    void serverErrorOnALaterPageIsUnavailable() {
        server.expect(requestTo(participantsUrl(0))).andRespond(withSuccess(page(0, 2,
                participant(STUDENT_A, "STUDENT", "VALIDATED")), MediaType.APPLICATION_JSON));
        server.expect(requestTo(participantsUrl(1))).andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR));

        assertThatExceptionOfType(ParticipantsUnavailableException.class)
                .isThrownBy(() -> client.validatedStudentIds(COHORT));
    }

    @Test
    @DisplayName("una página sin metadatos no se toma como 'sin alumnos'")
    void malformedResponseIsUnavailable() {
        server.expect(requestTo(participantsUrl(0)))
                .andRespond(withSuccess("{\"content\":[]}", MediaType.APPLICATION_JSON));

        assertThatExceptionOfType(ParticipantsUnavailableException.class)
                .isThrownBy(() -> client.validatedStudentIds(COHORT));
    }

    @Test
    @DisplayName("corta la lectura si Courses informa más páginas que el máximo configurado")
    void stopsAtTheConfiguredMaxPages() {
        RestClient.Builder builder = builderWithProductionNaming();
        MockRestServiceServer limitedServer = MockRestServiceServer.bindTo(builder).build();
        HttpCourseParticipantsClient limited = new HttpCourseParticipantsClient(builder, properties(2, 1, ClientMode.HTTP),
                target -> "technical-token");
        limitedServer.expect(requestTo(participantsUrl(0))).andRespond(withSuccess(page(0, 5,
                participant(STUDENT_A, "STUDENT", "VALIDATED")), MediaType.APPLICATION_JSON));

        assertThatExceptionOfType(ParticipantsUnavailableException.class)
                .isThrownBy(() -> limited.validatedStudentIds(COHORT));
        limitedServer.verify();
    }

    @Test
    @DisplayName("vencido el tiempo total no pide otra página y queda indisponible")
    void stopsWhenTheTotalTimeoutExpires() {
        RestClient.Builder builder = builderWithProductionNaming();
        MockRestServiceServer limitedServer = MockRestServiceServer.bindTo(builder).build();
        HttpCourseParticipantsClient limited = new HttpCourseParticipantsClient(builder,
                properties(2, 100, ClientMode.HTTP, Duration.ZERO), target -> "technical-token");
        limitedServer.expect(requestTo(participantsUrl(0))).andRespond(withSuccess(page(0, 2,
                participant(STUDENT_A, "STUDENT", "VALIDATED")), MediaType.APPLICATION_JSON));

        assertThatExceptionOfType(ParticipantsUnavailableException.class)
                .isThrownBy(() -> limited.validatedStudentIds(COHORT));
        limitedServer.verify();
    }

    @Test
    @DisplayName("sin audience/scope el token no se emite: indisponibilidad, no conjunto vacío")
    void missingTokenIsUnavailable() {
        HttpCourseParticipantsClient noTokenClient = new HttpCourseParticipantsClient(builderWithProductionNaming(),
                properties(2, 100, ClientMode.STUB), target -> "technical-token");

        assertThatExceptionOfType(ParticipantsUnavailableException.class)
                .isThrownBy(() -> noTokenClient.validatedStudentIds(COHORT));
    }

    @Test
    @DisplayName("asserts the request organization with organization_id, as Courses requires for a service token")
    void sendsTheRequestOrganization() {
        UUID organizationId = UUID.randomUUID();
        server.expect(requestTo(startsWith("http://gateway/api/course/course-cohorts/" + COHORT + "/participants")))
                .andExpect(queryParam("organization_id", organizationId.toString()))
                .andRespond(withSuccess(page(0, 1, participant(STUDENT_A, "STUDENT", "VALIDATED")),
                        MediaType.APPLICATION_JSON));

        OrganizationContext.withOrganization(organizationId, () -> client.validatedStudentIds(COHORT));

        server.verify();
    }

    @Test
    @DisplayName("trae los profesores asignados de todas las páginas y descarta retirados")
    void returnsAssignedProfessorIdsAcrossPages() {
        UUID profA = UUID.randomUUID();
        UUID profB = UUID.randomUUID();
        UUID profWithdrawn = UUID.randomUUID();

        String profUrl0 = "http://gateway/api/course/course-cohorts/" + COHORT
                + "/participants?role=PROFESSOR&page=0&size=2&organization_id=" + TestOrganization.ID;
        String profUrl1 = "http://gateway/api/course/course-cohorts/" + COHORT
                + "/participants?role=PROFESSOR&page=1&size=2&organization_id=" + TestOrganization.ID;

        server.expect(requestTo(profUrl0))
                .andRespond(withSuccess(page(0, 2,
                        participant(profA, "PROFESSOR", "ACTIVE"),
                        participant(profWithdrawn, "PROFESSOR", "WITHDRAWN")), MediaType.APPLICATION_JSON));
        server.expect(requestTo(profUrl1))
                .andRespond(withSuccess(page(1, 2,
                        participant(profB, "PROFESSOR", "VALIDATED")), MediaType.APPLICATION_JSON));

        Set<UUID> professorIds = client.assignedProfessorIds(COHORT);

        assertThat(professorIds).containsExactlyInAnyOrder(profA, profB);
        server.verify();
    }

    @Test
    @DisplayName("assignedProfessorIds propaga 404 como cohorte no encontrada")
    void assignedProfessors404IsCohortNotFound() {
        String profUrl0 = "http://gateway/api/course/course-cohorts/" + COHORT
                + "/participants?role=PROFESSOR&page=0&size=2&organization_id=" + TestOrganization.ID;
        server.expect(requestTo(profUrl0)).andRespond(withStatus(HttpStatus.NOT_FOUND));

        assertThatExceptionOfType(ApiException.class)
                .isThrownBy(() -> client.assignedProfessorIds(COHORT))
                .satisfies(e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
    }
}
