package com.utn.tpi.roadmap.clients.courses;

import com.utn.tpi.roadmap.support.BoundTestOrganization;
import org.junit.jupiter.api.extension.ExtendWith;
import com.utn.tpi.roadmap.support.TestOrganization;
import com.utn.tpi.roadmap.clients.ClientMode;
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
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.queryParam;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/** Cliente HTTP de material de Courses por lote (P-11.6, HU-42/HU-46). */
@ExtendWith(BoundTestOrganization.class)
class HttpCoursesMaterialClientTest {

    private static final UUID COHORT = UUID.fromString("0c5bffcc-5fab-4338-9ef5-e15631eb8bd6");

    private static final UUID SECTION_A = UUID.fromString("11111111-1111-4111-8111-111111111111");

    private static final UUID SECTION_B = UUID.fromString("22222222-2222-4222-8222-222222222222");

    private static final String URL = "http://gateway/api/course/course-cohorts/" + COHORT
            + "/activities?sectionIds=" + SECTION_A + "," + SECTION_B
            + "&organization_id=" + TestOrganization.ID;

    private MockRestServiceServer server;

    private HttpCoursesMaterialClient client;

    /** Scopes pedidos al proveedor de token, en orden. */
    private final java.util.List<String> requestedScopes = new java.util.ArrayList<>();

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = builderWithProductionNaming();
        server = MockRestServiceServer.bindTo(builder).build();
        CoursesMaterialProperties properties = new CoursesMaterialProperties("http://gateway",
                "/api/course/course-cohorts/{courseCohortId}/activities",
                "/api/course/course-cohorts/{courseCohortId}/contents", Duration.ofSeconds(2),
                "course-test-audience", "course-test-scope", "course-contents-test-scope",
                ClientMode.HTTP, false);
        client = new HttpCoursesMaterialClient(builder, properties, target -> {
            requestedScopes.add(target.scope());
            return "technical-token";
        });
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

    @Test
    @DisplayName("una sola llamada por lote devuelve el material publicado y el no disponible de 2 unidades")
    void returnsBatchOfTwoUnits() {
        UUID publishedId = UUID.randomUUID();
        UUID draftId = UUID.randomUUID();
        UUID goneId = UUID.randomUUID();
        server.expect(requestTo(URL))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer technical-token"))
                .andRespond(withSuccess("""
                        [
                          {"id":"%s","title":"Guía","type":"FILE",
                           "publication_status":"PUBLISHED","access_url":"https://cdn/x",
                           "access_url_expires_at":"2026-12-31T23:59:59Z"},
                          {"id":"%s","title":"Borrador","type":"LINK","publication_status":"DRAFT"},
                          {"id":"%s","title":"Vieja","type":"QUIZ","publication_status":"NOT_AVAILABLE"}
                        ]
                        """.formatted(publishedId, draftId, goneId),
                        MediaType.APPLICATION_JSON));

        List<CourseMaterial> materials = client.materialOf(COHORT, List.of(SECTION_A, SECTION_B));

        assertThat(materials).hasSize(3);
        CourseMaterial published = materials.get(0);
        assertThat(published.contentId()).isEqualTo(publishedId);
        assertThat(published.courseSectionId()).isNull();
        assertThat(published.title()).isEqualTo("Guía");
        assertThat(published.type()).isEqualTo("FILE");
        assertThat(published.status()).isEqualTo(MaterialPublicationStatus.PUBLISHED);
        assertThat(published.accessUrl()).isEqualTo("https://cdn/x");
        assertThat(published.accessUrlExpiresAt()).isEqualTo(Instant.parse("2026-12-31T23:59:59Z"));
        assertThat(published.isOpenable()).isTrue();
        assertThat(materials.get(1).status()).isEqualTo(MaterialPublicationStatus.DRAFT);
        assertThat(materials.get(1).isOpenable()).isFalse();
        assertThat(materials.get(2).status()).isEqualTo(MaterialPublicationStatus.NOT_AVAILABLE);
    }

    @Test
    @DisplayName("un estado de publicación desconocido se degrada a no disponible")
    void unknownStatusIsNotAvailable() {
        server.expect(requestTo(URL)).andRespond(withSuccess("""
                [{"id":"%s","title":"Guía","type":"FILE",
                  "publication_status":"ARCHIVED","access_url":"https://cdn/x"}]
                """.formatted(UUID.randomUUID()), MediaType.APPLICATION_JSON));

        List<CourseMaterial> materials = client.materialOf(COHORT, List.of(SECTION_A, SECTION_B));

        assertThat(materials).singleElement()
                .extracting(CourseMaterial::status).isEqualTo(MaterialPublicationStatus.NOT_AVAILABLE);
    }

    @Test
    @DisplayName("el lote de una sola sección atribuye el material a esa sección")
    void singleSectionBatchKnowsItsSection() {
        server.expect(requestTo("http://gateway/api/course/course-cohorts/" + COHORT
                        + "/activities?sectionIds=" + SECTION_A
                        + "&organization_id=" + TestOrganization.ID))
                .andRespond(withSuccess("""
                        [{"id":"%s","title":"Guía","type":"FILE",
                          "publication_status":"PUBLISHED","access_url":"https://cdn/x"}]
                        """.formatted(UUID.randomUUID()), MediaType.APPLICATION_JSON));

        List<CourseMaterial> materials = client.materialOf(COHORT, List.of(SECTION_A));

        assertThat(materials).singleElement().satisfies(material -> {
            assertThat(material.courseSectionId()).isEqualTo(SECTION_A);
            assertThat(material.status()).isEqualTo(MaterialPublicationStatus.PUBLISHED);
        });
    }

    @Test
    @DisplayName("el course_section_id informado por el ítem se respeta en el lote de varias secciones")
    void itemSectionIdIsRespectedWhenPresent() {
        UUID itemSection = UUID.fromString("33333333-3333-4333-8333-333333333333");
        server.expect(requestTo(URL)).andRespond(withSuccess("""
                [{"id":"%s","title":"Guía","type":"FILE",
                  "course_section_id":"%s",
                  "publication_status":"PUBLISHED","access_url":"https://cdn/x"}]
                """.formatted(UUID.randomUUID(), itemSection), MediaType.APPLICATION_JSON));

        List<CourseMaterial> materials = client.materialOf(COHORT, List.of(SECTION_A, SECTION_B));

        assertThat(materials).singleElement()
                .extracting(CourseMaterial::courseSectionId).isEqualTo(itemSection);
    }

    @Test
    @DisplayName("el order_index del ítem se lee y queda en el material")
    void itemOrderIndexIsRead() {
        server.expect(requestTo(URL)).andRespond(withSuccess("""
                [{"id":"%s","title":"Guía","type":"FILE","order_index":3,
                  "publication_status":"PUBLISHED","access_url":"https://cdn/x"}]
                """.formatted(UUID.randomUUID()), MediaType.APPLICATION_JSON));

        List<CourseMaterial> materials = client.materialOf(COHORT, List.of(SECTION_A, SECTION_B));

        assertThat(materials).singleElement()
                .extracting(CourseMaterial::orderIndex).isEqualTo(3);
    }

    @Test
    @DisplayName("sin secciones no se llama a Courses")
    void emptySectionsDoesNotCall() {
        assertThat(client.materialOf(COHORT, List.of())).isEmpty();
        server.verify();
    }

    @Test
    @DisplayName("consulta contenidos propios de cohorte y considera READY publicado")
    void readsCohortContents() {
        String url = "http://gateway/api/course/course-cohorts/" + COHORT
                + "/contents?organization_id=" + TestOrganization.ID;
        server.expect(requestTo(url)).andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer technical-token"))
                .andRespond(withSuccess("""
                        [{"id":"%s","course_cohort_id":"%s","course_section_id":null,
                          "type":"LINK","title":"Material propio","status":"READY"}]
                        """.formatted(UUID.randomUUID(), COHORT), MediaType.APPLICATION_JSON));

        List<CourseMaterial> materials = client.cohortMaterialOf(COHORT);

        assertThat(materials).singleElement().satisfies(material -> {
            assertThat(material.courseSectionId()).isNull();
            assertThat(material.status()).isEqualTo(MaterialPublicationStatus.PUBLISHED);
        });
        server.verify();
    }

    @Test
    @DisplayName("un 404 de Courses es sección/cohorte inexistente, no una caída")
    void notFoundIsNotAnOutage() {
        server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.NOT_FOUND));

        assertThatExceptionOfType(ApiException.class)
                .isThrownBy(() -> client.materialOf(COHORT, List.of(SECTION_A, SECTION_B)))
                .isNotInstanceOf(MaterialUnavailableException.class)
                .satisfies(e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
    }

    @Test
    @DisplayName("un 5xx de Courses es indisponibilidad explícita")
    void serverErrorIsUnavailable() {
        server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR));

        assertThatExceptionOfType(MaterialUnavailableException.class)
                .isThrownBy(() -> client.materialOf(COHORT, List.of(SECTION_A, SECTION_B)));
    }

    @Test
    @DisplayName("sin audience/scope el token no se emite: indisponibilidad, no lista vacía")
    void missingTokenIsUnavailable() {
        CoursesMaterialProperties noToken = new CoursesMaterialProperties("http://gateway",
                "/api/course/course-cohorts/{courseCohortId}/activities",
                "/api/course/course-cohorts/{courseCohortId}/contents", Duration.ofSeconds(2),
                "", "", "", ClientMode.STUB, false);
        HttpCoursesMaterialClient noTokenClient = new HttpCoursesMaterialClient(builderWithProductionNaming(), noToken,
                target -> "technical-token");

        assertThatExceptionOfType(MaterialUnavailableException.class)
                .isThrownBy(() -> noTokenClient.materialOf(COHORT, List.of(SECTION_A)));
    }

    @Test
    @DisplayName("asserts the request organization with organization_id, as Courses requires for a service token")
    void sendsTheRequestOrganization() {
        UUID organizationId = UUID.randomUUID();
        server.expect(requestTo(startsWith("http://gateway/api/course/course-cohorts/" + COHORT + "/activities")))
                .andExpect(queryParam("organization_id", organizationId.toString()))
                .andRespond(withSuccess("[]", MediaType.APPLICATION_JSON));

        OrganizationContext.withOrganization(organizationId, () -> client.materialOf(COHORT, List.of(SECTION_A)));

        server.verify();
    }

    @Test
    @DisplayName("los contenidos propios usan la organización actual, también al reutilizar el cliente")
    void cohortContentsFollowEachRequestOrganization() {
        UUID otherOrganization = UUID.randomUUID();
        String base = "http://gateway/api/course/course-cohorts/" + COHORT + "/contents?organization_id=";
        server.expect(requestTo(base + otherOrganization))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer technical-token"))
                .andRespond(withSuccess("[]", MediaType.APPLICATION_JSON));
        server.expect(requestTo(base + TestOrganization.ID))
                .andRespond(withSuccess("[]", MediaType.APPLICATION_JSON));

        OrganizationContext.withOrganization(otherOrganization, () -> client.cohortMaterialOf(COHORT));
        client.cohortMaterialOf(COHORT);

        server.verify();
    }

    @Test
    @DisplayName("sin contexto no consulta contenidos de cohorte ni elige una organización de respaldo")
    void cohortContentsRequireOrganization() {
        CompletableFuture.runAsync(() -> {
            assertThat(OrganizationContext.current()).isEmpty();
            assertThatExceptionOfType(IllegalStateException.class)
                    .isThrownBy(() -> client.cohortMaterialOf(COHORT));
        }).join();
        server.verify();
    }

    @Test
    @DisplayName("las actividades piden el scope course.activities.read")
    void activitiesUseTheActivitiesScope() {
        server.expect(requestTo(URL)).andRespond(withSuccess("[]", MediaType.APPLICATION_JSON));

        client.materialOf(COHORT, List.of(SECTION_A, SECTION_B));

        assertThat(requestedScopes).containsExactly("course-test-scope");
    }

    @Test
    @DisplayName("los contenidos propios piden el scope independiente de contents")
    void cohortContentsUseTheContentsScope() {
        String url = "http://gateway/api/course/course-cohorts/" + COHORT
                + "/contents?organization_id=" + TestOrganization.ID;
        server.expect(requestTo(url)).andRespond(withSuccess("[]", MediaType.APPLICATION_JSON));

        client.cohortMaterialOf(COHORT);

        assertThat(requestedScopes).containsExactly("course-contents-test-scope");
    }

    @Test
    @DisplayName("un 403 de contents es un problem accionable del scope, no un 404 ni una lista vacía")
    void forbiddenContentsScopeIsActionable() {
        String url = "http://gateway/api/course/course-cohorts/" + COHORT
                + "/contents?organization_id=" + TestOrganization.ID;
        server.expect(requestTo(url)).andRespond(withStatus(HttpStatus.FORBIDDEN));

        assertThatExceptionOfType(ApiException.class)
                .isThrownBy(() -> client.cohortMaterialOf(COHORT))
                .satisfies(e -> {
                    assertThat(e.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                    assertThat(e.getMessageKey()).isEqualTo("courses.contents-scope-rejected");
                });
    }

    @Test
    @DisplayName("una caída de Courses en contents es indisponibilidad, no lista vacía")
    void contentsOutageIsUnavailable() {
        String url = "http://gateway/api/course/course-cohorts/" + COHORT
                + "/contents?organization_id=" + TestOrganization.ID;
        server.expect(requestTo(url)).andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR));

        assertThatExceptionOfType(MaterialUnavailableException.class)
                .isThrownBy(() -> client.cohortMaterialOf(COHORT));
    }
}
