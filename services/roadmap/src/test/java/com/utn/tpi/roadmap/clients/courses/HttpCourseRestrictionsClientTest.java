package com.utn.tpi.roadmap.clients.courses;

import com.utn.tpi.roadmap.support.BoundTestOrganization;
import org.junit.jupiter.api.extension.ExtendWith;
import com.utn.tpi.roadmap.support.TestOrganization;
import com.utn.tpi.roadmap.clients.ClientMode;
import com.utn.tpi.roadmap.common.organization.OrganizationContext;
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
import java.time.LocalDateTime;
import java.util.Arrays;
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

/** Cliente HTTP de restricciones de sección de Courses (HU-44, T-44.1; acta T-10.1 §3.4). */
@ExtendWith(BoundTestOrganization.class)
class HttpCourseRestrictionsClientTest {

    private static final UUID SECTION_A = UUID.fromString("11111111-1111-4111-8111-111111111111");

    private static final UUID SECTION_B = UUID.fromString("22222222-2222-4222-8222-222222222222");

    private static final UUID ACTIVITY_A = UUID.fromString("33333333-3333-4333-8333-333333333333");

    private static final UUID GROUP_2W1 = UUID.fromString("8b1f0c5e-2a4d-4e3b-9f1a-0c7d5e2a1b34");

    private static final UUID GROUP_2W2 = UUID.fromString("c2d9e7a1-5b6f-4c8d-a3e2-1f0b9d8c7a65");

    private MockRestServiceServer server;

    private HttpCourseRestrictionsClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = builderWithProductionNaming();
        server = MockRestServiceServer.bindTo(builder).build();
        client = new HttpCourseRestrictionsClient(builder, properties(ClientMode.HTTP), target -> "technical-token");
    }

    private static CourseRestrictionsProperties properties(ClientMode mode) {
        boolean http = mode == ClientMode.HTTP;
        return new CourseRestrictionsProperties("http://gateway",
                "/api/course/course-sections/{courseSectionId}/restrictions",
                "/api/course/course-activities/{courseActivityId}/restrictions", Duration.ofSeconds(2),
                http ? "course-test-audience" : "", http ? "course-test-scope" : "", mode,
                "America/Argentina/Buenos_Aires");
    }

    private static String url(UUID courseSectionId) {
        return "http://gateway/api/course/course-sections/" + courseSectionId + "/restrictions"
                + "?organization_id=" + TestOrganization.ID;
    }

    private static String activityUrl(UUID courseActivityId) {
        return "http://gateway/api/course/course-activities/" + courseActivityId + "/restrictions"
                + "?organization_id=" + TestOrganization.ID;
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

    private static String groupCondition(UUID groupId) {
        return "{\"type\":\"GROUP\",\"cohort_group_id\":\"" + groupId + "\"}";
    }

    private static String dateCondition(String from, String until) {
        return "{\"type\":\"DATE\",\"from\":\"" + from + "\",\"until\":\"" + until + "\"}";
    }

    private static String configuration(String operator, String... conditions) {
        return "{\"operator\":\"" + operator + "\",\"on_unmet\":\"HIDDEN\",\"conditions\":["
                + String.join(",", conditions) + "]}";
    }

    @Test
    @DisplayName("una sección restringida a dos comisiones devuelve el operador y ambas comisiones")
    void returnsOperatorAndGroups() {
        server.expect(requestTo(url(SECTION_A)))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer technical-token"))
                .andRespond(withSuccess(configuration("ANY", groupCondition(GROUP_2W1), groupCondition(GROUP_2W2)),
                        MediaType.APPLICATION_JSON));

        Map<UUID, SectionGroupRestriction> restrictions = client.restrictionsOf(List.of(SECTION_A));

        assertThat(restrictions).containsOnlyKeys(SECTION_A);
        assertThat(restrictions.get(SECTION_A)).isEqualTo(new SectionGroupRestriction(
                SectionGroupRestriction.Operator.ANY, List.of(GROUP_2W1, GROUP_2W2)));
        server.verify();
    }

    @Test
    @DisplayName("lee una sección por llamada y deduplica las pedidas")
    void readsOneSectionPerCall() {
        server.expect(requestTo(url(SECTION_A))).andRespond(withSuccess(
                configuration("ALL", groupCondition(GROUP_2W1)), MediaType.APPLICATION_JSON));
        server.expect(requestTo(url(SECTION_B))).andRespond(withSuccess(
                configuration("ALL"), MediaType.APPLICATION_JSON));

        Map<UUID, SectionGroupRestriction> restrictions =
                client.restrictionsOf(Arrays.asList(SECTION_A, SECTION_B, SECTION_A, null));

        assertThat(restrictions).containsOnlyKeys(SECTION_A, SECTION_B);
        assertThat(restrictions.get(SECTION_A).operator()).isEqualTo(SectionGroupRestriction.Operator.ALL);
        assertThat(restrictions.get(SECTION_A).groupIds()).containsExactly(GROUP_2W1);
        assertThat(restrictions.get(SECTION_B).restrictsByGroup()).isFalse();
        server.verify();
    }

    @Test
    @DisplayName("captura la ventana DATE (offset normalizado a la zona de Courses) e ignora SECTION_COMPLETED")
    void capturesDateAndIgnoresSectionCompleted() {
        server.expect(requestTo(url(SECTION_A))).andRespond(withSuccess(configuration("ALL",
                dateCondition("2026-10-01T00:00:00Z", "2026-12-01T00:00:00Z"),
                "{\"type\":\"SECTION_COMPLETED\",\"required_section_id\":\"" + SECTION_B + "\"}"),
                MediaType.APPLICATION_JSON));

        SectionGroupRestriction restriction = client.restrictionsOf(List.of(SECTION_A)).get(SECTION_A);

        assertThat(restriction.restrictsByGroup()).isFalse();
        assertThat(restriction.dateWindows()).containsExactly(new SectionGroupRestriction.DateWindow(
                LocalDateTime.of(2026, 9, 30, 21, 0), LocalDateTime.of(2026, 11, 30, 21, 0)));
    }

    @Test
    @DisplayName("una fecha sola se interpreta como medianoche de la zona de Courses")
    void parsesDateOnlyBound() {
        server.expect(requestTo(url(SECTION_A))).andRespond(withSuccess(
                configuration("ALL", dateCondition("2026-10-01", "")), MediaType.APPLICATION_JSON));

        SectionGroupRestriction restriction = client.restrictionsOf(List.of(SECTION_A)).get(SECTION_A);

        assertThat(restriction.dateWindows()).containsExactly(new SectionGroupRestriction.DateWindow(
                LocalDateTime.of(2026, 10, 1, 0, 0), null));
    }

    @Test
    @DisplayName("un cierre con fecha sola abarca ese día completo (fin exclusivo al día siguiente)")
    void dateOnlyClosingIncludesTheWholeDay() {
        server.expect(requestTo(url(SECTION_A))).andRespond(withSuccess(
                configuration("ALL", dateCondition("", "2026-10-20")), MediaType.APPLICATION_JSON));

        SectionGroupRestriction restriction = client.restrictionsOf(List.of(SECTION_A)).get(SECTION_A);

        assertThat(restriction.dateWindows()).containsExactly(new SectionGroupRestriction.DateWindow(
                null, LocalDateTime.of(2026, 10, 21, 0, 0)));
    }

    @Test
    @DisplayName("una ventana DATE vacía o invertida (from >= until) es indisponibilidad")
    void invertedOrEmptyDateWindowIsUnavailable() {
        server.expect(requestTo(url(SECTION_A))).andRespond(withSuccess(
                configuration("ALL", dateCondition("2026-12-01", "2026-10-01")), MediaType.APPLICATION_JSON));
        server.expect(requestTo(url(SECTION_B))).andRespond(withSuccess(
                configuration("ALL", dateCondition("2026-10-01T08:00", "2026-10-01T08:00")),
                MediaType.APPLICATION_JSON));

        assertThatExceptionOfType(RestrictionsUnavailableException.class)
                .isThrownBy(() -> client.restrictionsOf(List.of(SECTION_A)));
        assertThatExceptionOfType(RestrictionsUnavailableException.class)
                .isThrownBy(() -> client.restrictionsOf(List.of(SECTION_B)));
    }

    @Test
    @DisplayName("una condición DATE inválida o sin extremos es indisponibilidad, nunca 'sin restricción'")
    void malformedDateConditionsAreUnavailable() {
        server.expect(requestTo(url(SECTION_A))).andRespond(withSuccess(
                configuration("ALL", dateCondition("no-es-fecha", "")), MediaType.APPLICATION_JSON));
        server.expect(requestTo(url(SECTION_B))).andRespond(withSuccess(
                configuration("ALL", "{\"type\":\"DATE\"}"), MediaType.APPLICATION_JSON));

        assertThatExceptionOfType(RestrictionsUnavailableException.class)
                .isThrownBy(() -> client.restrictionsOf(List.of(SECTION_A)));
        assertThatExceptionOfType(RestrictionsUnavailableException.class)
                .isThrownBy(() -> client.restrictionsOf(List.of(SECTION_B)));
    }

    @Test
    @DisplayName("sin secciones no se llama a Courses ni se pide token")
    void emptySectionsDoesNotCall() {
        assertThat(client.restrictionsOf(List.of())).isEmpty();
        assertThat(client.restrictionsOf(null)).isEmpty();
        server.verify();
    }

    @Test
    @DisplayName("una sección que Courses no encuentra (404) no figura en el resultado ni se inventa sin restricción")
    void notFoundSectionIsOmitted() {
        server.expect(requestTo(url(SECTION_A))).andRespond(withStatus(HttpStatus.NOT_FOUND));
        server.expect(requestTo(url(SECTION_B))).andRespond(withSuccess(
                configuration("ANY", groupCondition(GROUP_2W2)), MediaType.APPLICATION_JSON));

        assertThat(client.restrictionsOf(List.of(SECTION_A, SECTION_B))).containsOnlyKeys(SECTION_B);
    }

    @Test
    @DisplayName("un 403 o un 5xx es indisponibilidad explícita, nunca 'sin restricción'")
    void errorsAreUnavailable() {
        server.expect(requestTo(url(SECTION_A))).andRespond(withStatus(HttpStatus.FORBIDDEN));
        server.expect(requestTo(url(SECTION_B))).andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR));

        assertThatExceptionOfType(RestrictionsUnavailableException.class)
                .isThrownBy(() -> client.restrictionsOf(List.of(SECTION_A)))
                .satisfies(e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE));
        assertThatExceptionOfType(RestrictionsUnavailableException.class)
                .isThrownBy(() -> client.restrictionsOf(List.of(SECTION_B)));
    }

    @Test
    @DisplayName("una respuesta sin condiciones o una condición GROUP sin comisión no se toma como 'sin restricción'")
    void malformedResponsesAreUnavailable() {
        server.expect(requestTo(url(SECTION_A)))
                .andRespond(withSuccess("{\"operator\":\"ALL\"}", MediaType.APPLICATION_JSON));
        server.expect(requestTo(url(SECTION_B))).andRespond(withSuccess(
                configuration("ALL", "{\"type\":\"GROUP\"}"), MediaType.APPLICATION_JSON));

        assertThatExceptionOfType(RestrictionsUnavailableException.class)
                .isThrownBy(() -> client.restrictionsOf(List.of(SECTION_A)));
        assertThatExceptionOfType(RestrictionsUnavailableException.class)
                .isThrownBy(() -> client.restrictionsOf(List.of(SECTION_B)));
    }

    @Test
    @DisplayName("una actividad restringida usa el path de actividades y devuelve el operador y sus comisiones")
    void returnsActivityOperatorAndGroups() {
        server.expect(requestTo(activityUrl(ACTIVITY_A)))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer technical-token"))
                .andRespond(withSuccess(configuration("ANY", groupCondition(GROUP_2W1)), MediaType.APPLICATION_JSON));

        Map<UUID, SectionGroupRestriction> restrictions = client.restrictionsOfActivities(List.of(ACTIVITY_A));

        assertThat(restrictions).containsOnlyKeys(ACTIVITY_A);
        assertThat(restrictions.get(ACTIVITY_A)).isEqualTo(new SectionGroupRestriction(
                SectionGroupRestriction.Operator.ANY, List.of(GROUP_2W1)));
        server.verify();
    }

    @Test
    @DisplayName("una actividad que Courses no encuentra (404) no figura en el resultado")
    void notFoundActivityIsOmitted() {
        server.expect(requestTo(activityUrl(ACTIVITY_A))).andRespond(withStatus(HttpStatus.NOT_FOUND));

        assertThat(client.restrictionsOfActivities(List.of(ACTIVITY_A))).isEmpty();
        server.verify();
    }

    @Test
    @DisplayName("sin actividades no se llama a Courses ni se pide token")
    void emptyActivitiesDoesNotCall() {
        assertThat(client.restrictionsOfActivities(List.of())).isEmpty();
        assertThat(client.restrictionsOfActivities(null)).isEmpty();
        server.verify();
    }

    @Test
    @DisplayName("una respuesta de actividad que no cumple el contrato es indisponibilidad, nunca 'sin restricción'")
    void malformedActivityResponseIsUnavailable() {
        server.expect(requestTo(activityUrl(ACTIVITY_A)))
                .andRespond(withSuccess("{\"operator\":\"ALL\"}", MediaType.APPLICATION_JSON));

        assertThatExceptionOfType(RestrictionsUnavailableException.class)
                .isThrownBy(() -> client.restrictionsOfActivities(List.of(ACTIVITY_A)));
    }

    @Test
    @DisplayName("sin audience/scope el token no se emite: indisponibilidad")
    void missingTokenIsUnavailable() {
        HttpCourseRestrictionsClient noTokenClient = new HttpCourseRestrictionsClient(
                builderWithProductionNaming(), properties(ClientMode.STUB), target -> "technical-token");

        assertThatExceptionOfType(RestrictionsUnavailableException.class)
                .isThrownBy(() -> noTokenClient.restrictionsOf(List.of(SECTION_A)));
    }

    @Test
    @DisplayName("asserts the request organization with organization_id, as Courses requires for a service token")
    void sendsTheRequestOrganization() {
        UUID organizationId = UUID.randomUUID();
        server.expect(requestTo(startsWith("http://gateway/api/course/course-sections/" + SECTION_A + "/restrictions")))
                .andExpect(queryParam("organization_id", organizationId.toString()))
                .andRespond(withSuccess(configuration("ALL"), MediaType.APPLICATION_JSON));

        OrganizationContext.withOrganization(organizationId, () -> client.restrictionsOf(List.of(SECTION_A)));

        server.verify();
    }
}
