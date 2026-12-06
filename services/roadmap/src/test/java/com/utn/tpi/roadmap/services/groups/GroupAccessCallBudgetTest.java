package com.utn.tpi.roadmap.services.groups;

import com.utn.tpi.roadmap.support.BoundTestOrganization;
import org.junit.jupiter.api.extension.ExtendWith;
import com.utn.tpi.roadmap.support.TestOrganization;
import com.utn.tpi.roadmap.clients.ClientMode;
import com.utn.tpi.roadmap.clients.courses.CourseGroupsProperties;
import com.utn.tpi.roadmap.clients.courses.CourseRestrictionsProperties;
import com.utn.tpi.roadmap.clients.courses.HttpCourseGroupsClient;
import com.utn.tpi.roadmap.clients.courses.HttpCourseRestrictionsClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.test.web.client.ExpectedCount;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.PropertyNamingStrategies;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/**
 * HU-44 (T-44.3): cuántas llamadas HTTP a Courses cuesta una evaluación del
 * gate por comisión, con los clientes HTTP reales sobre un servidor simulado.
 * La consulta está acotada a la unidad evaluada: nunca lee las restricciones
 * del resto del roadmap. Sin caché, la lectura de membresías recorre todas las
 * páginas de participantes de la cohorte.
 */
@ExtendWith(BoundTestOrganization.class)
class GroupAccessCallBudgetTest {

    private static final int PAGE_SIZE = 100;

    private static final String GATEWAY = "http://gateway";

    private static final String ORGANIZATION_QUERY = "?organization_id=" + TestOrganization.ID;

    private final UUID courseCohortId = UUID.randomUUID();

    private final UUID studentId = UUID.randomUUID();

    private final UUID courseSectionId = UUID.randomUUID();

    private final UUID activityId = UUID.randomUUID();

    private final UUID groupId = UUID.randomUUID();

    private final AtomicInteger tokenRequests = new AtomicInteger();

    private MockRestServiceServer server;

    private GroupAccessService service;

    @BeforeEach
    void setUp() {
        JsonMapper mapper = JsonMapper.builder()
                .propertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE)
                .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                .build();
        RestClient.Builder builder = RestClient.builder()
                .messageConverters(List.of(new JacksonJsonHttpMessageConverter(mapper)));
        server = MockRestServiceServer.bindTo(builder).build();
        HttpCourseGroupsClient groups = new HttpCourseGroupsClient(builder, new CourseGroupsProperties(GATEWAY,
                "/api/course/course-cohorts/{courseCohortId}/groups",
                "/api/course/course-cohorts/{courseCohortId}/participants", PAGE_SIZE, 100,
                Duration.ofSeconds(2), Duration.ofSeconds(8), "course-service", "course.enrollment.read", "course.enrollment.read",
                ClientMode.HTTP), target -> token());
        CourseRestrictionsProperties restrictionProperties = new CourseRestrictionsProperties(GATEWAY,
                "/api/course/course-sections/{courseSectionId}/restrictions",
                "/api/course/course-activities/{courseActivityId}/restrictions",
                Duration.ofSeconds(2), "course-service", "course.restrictions.read", ClientMode.HTTP,
                "America/Argentina/Buenos_Aires");
        HttpCourseRestrictionsClient restrictions = new HttpCourseRestrictionsClient(builder,
                restrictionProperties, target -> token());
        service = new GroupAccessService(groups, restrictions,
                restrictionProperties);
    }

    private String token() {
        tokenRequests.incrementAndGet();
        return "technical-token";
    }

    @Test
    @DisplayName("unidad manual: 0 llamadas a Courses y ningún token")
    void manualUnitCostsNothing() {
        assertThat(service.accessOf(courseCohortId, studentId, null, null)).isEqualTo(UnitGroupAccess.ALLOWED);

        server.verify();
        assertThat(tokenRequests).hasValue(0);
    }

    @Test
    @DisplayName("unidad general: 1 llamada (su restricción) y no se leen participantes")
    void generalUnitCostsOneCall() {
        expectRestriction("{\"operator\":\"ALL\",\"on_unmet\":\"LOCKED\",\"conditions\":[]}");

        assertThat(service.accessOf(courseCohortId, studentId, courseSectionId, null))
                .isEqualTo(UnitGroupAccess.ALLOWED);

        server.verify();
        assertThat(tokenRequests).hasValue(1);
    }

    @Test
    @DisplayName("unidad con comisiones en una cohorte de 250 alumnos: 1 restricción + 3 páginas de participantes")
    void restrictedUnitCostsOneCallPlusEveryParticipantsPage() {
        expectRestriction("{\"operator\":\"ANY\",\"on_unmet\":\"HIDDEN\",\"conditions\":["
                + "{\"type\":\"GROUP\",\"cohort_group_id\":\"" + groupId + "\"}]}");
        expectParticipantsPage(0, 3, PAGE_SIZE, false);
        expectParticipantsPage(1, 3, PAGE_SIZE, false);
        expectParticipantsPage(2, 3, 50, true);

        assertThat(service.accessOf(courseCohortId, studentId, courseSectionId, null))
                .isEqualTo(UnitGroupAccess.ALLOWED);

        server.verify();
        assertThat(tokenRequests).hasValue(2);
    }

    @Test
    @DisplayName("sección general y actividad restringida: 1 restricción de sección + 1 de actividad + participantes")
    void activityRestrictionCostsAnExtraSectionAndActivityCall() {
        server.expect(ExpectedCount.once(),
                        requestTo(GATEWAY + "/api/course/course-sections/" + courseSectionId + "/restrictions" + ORGANIZATION_QUERY))
                .andRespond(withSuccess("{\"operator\":\"ALL\",\"on_unmet\":\"LOCKED\",\"conditions\":[]}",
                        MediaType.APPLICATION_JSON));
        server.expect(ExpectedCount.once(),
                        requestTo(GATEWAY + "/api/course/course-activities/" + activityId + "/restrictions" + ORGANIZATION_QUERY))
                .andRespond(withSuccess("{\"operator\":\"ANY\",\"on_unmet\":\"HIDDEN\",\"conditions\":["
                        + "{\"type\":\"GROUP\",\"cohort_group_id\":\"" + groupId + "\"}]}",
                        MediaType.APPLICATION_JSON));
        expectParticipantsPage(0, 1, 1, true);

        assertThat(service.accessOf(courseCohortId, studentId, courseSectionId, activityId))
                .isEqualTo(UnitGroupAccess.ALLOWED);

        server.verify();
        assertThat(tokenRequests).hasValue(3);
    }

    private void expectRestriction(String body) {
        server.expect(ExpectedCount.once(),
                        requestTo(GATEWAY + "/api/course/course-sections/" + courseSectionId + "/restrictions" + ORGANIZATION_QUERY))
                .andRespond(withSuccess(body, MediaType.APPLICATION_JSON));
    }

    /** Página de alumnos validados; el alumno evaluado va último, en la comisión de la unidad. */
    private void expectParticipantsPage(int page, int totalPages, int items, boolean withTheStudent) {
        List<String> rows = new ArrayList<>();
        for (int i = 0; i < items - (withTheStudent ? 1 : 0); i++) {
            rows.add(participant(UUID.randomUUID(), "[]"));
        }
        if (withTheStudent) {
            rows.add(participant(studentId, "[{\"id\":\"" + groupId + "\",\"name\":\"2W1\"}]"));
        }
        server.expect(ExpectedCount.once(), requestTo(GATEWAY + "/api/course/course-cohorts/" + courseCohortId
                        + "/participants?role=STUDENT&page=" + page + "&size=" + PAGE_SIZE
                        + "&organization_id=" + TestOrganization.ID))
                .andRespond(withSuccess("{\"content\":[" + String.join(",", rows) + "],\"page\":" + page
                        + ",\"size\":" + PAGE_SIZE + ",\"total_elements\":250,\"total_pages\":" + totalPages + "}",
                        MediaType.APPLICATION_JSON));
    }

    private static String participant(UUID userId, String groups) {
        return "{\"id\":\"" + UUID.randomUUID() + "\",\"user_id\":\"" + userId
                + "\",\"role\":\"STUDENT\",\"status\":\"VALIDATED\",\"groups\":" + groups + "}";
    }
}
