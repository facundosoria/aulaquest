package com.utn.tpi.roadmap.clients.courses;

import com.utn.tpi.roadmap.support.BoundTestOrganization;
import org.junit.jupiter.api.extension.ExtendWith;
import com.utn.tpi.roadmap.support.TestOrganization;
import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.utn.tpi.roadmap.clients.ClientMode;
import com.utn.tpi.roadmap.clients.auth.TechnicalTokenUnavailableException;
import com.utn.tpi.roadmap.common.organization.OrganizationContext;
import com.utn.tpi.roadmap.common.web.ApiException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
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
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.tuple;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.queryParam;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/** Cliente HTTP de secciones de Courses ({@code GET /api/course/course-cohorts/{id}/sections}). */
@ExtendWith(BoundTestOrganization.class)
class HttpCourseSectionsClientTest {

    private static final UUID COHORT = UUID.fromString("0c5bffcc-5fab-4338-9ef5-e15631eb8bd6");

    private static final String URL = "http://gateway/api/course/course-cohorts/" + COHORT + "/sections";

    private MockRestServiceServer server;

    private HttpCourseSectionsClient client;

    private CourseTokenRejectionMonitor rejectionMonitor;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = builderWithProductionNaming();
        server = MockRestServiceServer.bindTo(builder).build();
        rejectionMonitor = new CourseTokenRejectionMonitor(3);
        CourseSectionsProperties properties = properties();
        client = new HttpCourseSectionsClient(builder, properties, target -> "technical-token", rejectionMonitor);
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
    @DisplayName("devuelve las secciones activas ordenadas por posición, sin títulos vacíos (CA2)")
    void returnsActiveSectionsInOrder() {
        server.expect(requestTo(pageUrl(0)))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer technical-token"))
                .andRespond(withSuccess("""
                        {"content":[
                          {"id":"%s","title":"Arreglos","order_index":2,"is_active":true},
                          {"id":"%s","title":" Variables ","order_index":1,"is_active":true},
                          {"id":"%s","title":"Baja","order_index":3,"is_active":false},
                          {"id":"%s","title":"  ","order_index":4,"is_active":true}
                        ],"page":0,"size":50,"total_elements":4,"total_pages":1}
                        """.formatted(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID()),
                        MediaType.APPLICATION_JSON));

        assertThat(client.sectionsOf(COHORT)).extracting(CourseSection::title)
                .containsExactly("Variables", "Arreglos");
        server.verify();
    }

    @Test
    @DisplayName("una sección oculta llega como no visible; sin is_visible cuenta como visible (T-36.3)")
    void readsTheVisibilityOfEachSection() {
        server.expect(requestTo(pageUrl(0))).andRespond(withSuccess("""
                {"content":[
                  {"id":"%s","title":"Visible","order_index":0,"is_active":true,"is_visible":true},
                  {"id":"%s","title":"Oculta","order_index":1,"is_active":true,"is_visible":false},
                  {"id":"%s","title":"Sin dato","order_index":2,"is_active":true}
                ],"page":0,"size":50,"total_elements":3,"total_pages":1}
                """.formatted(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID()),
                MediaType.APPLICATION_JSON));

        assertThat(client.sectionsOf(COHORT)).extracting(CourseSection::title, CourseSection::visible)
                .containsExactly(tuple("Visible", true), tuple("Oculta", false), tuple("Sin dato", true));
        server.verify();
    }

    @Test
    @DisplayName("las subsecciones vienen con su padre, para volverse zonas de su unidad (HU-58)")
    void subsectionsComeWithTheirParent() {
        UUID unitTwo = UUID.randomUUID();
        server.expect(requestTo(pageUrl(0))).andRespond(withSuccess("""
                {"content":[
                  {"id":"%s","title":"Unidad I","order_index":0,"is_active":true,"parent_section_id":null},
                  {"id":"%s","title":"Unidad II","order_index":1,"is_active":true},
                  {"id":"%s","title":"MATERIAL TEORICO","order_index":1,"is_active":true,"parent_section_id":"%s"}
                ],"page":0,"size":50,"total_elements":3,"total_pages":1}
                """.formatted(UUID.randomUUID(), unitTwo, UUID.randomUUID(), unitTwo),
                MediaType.APPLICATION_JSON));

        assertThat(client.sectionsOf(COHORT))
                .extracting(CourseSection::title, CourseSection::isSubsection, CourseSection::parentId)
                .containsExactlyInAnyOrder(tuple("Unidad I", false, null), tuple("Unidad II", false, null),
                        tuple("MATERIAL TEORICO", true, unitTwo));
        server.verify();
    }

    @Test
    @DisplayName("sin metadatos completos falla en vez de asumir que el catálogo está completo")
    void missingPaginationMetadataIsUnavailable() {
        server.expect(requestTo(pageUrl(0))).andRespond(withSuccess("""
                {"content":[]}
                """, MediaType.APPLICATION_JSON));

        assertThatExceptionOfType(CatalogUnavailableException.class)
                .isThrownBy(() -> client.sectionsOf(COHORT));
        server.verify();
    }

    @Test
    @DisplayName("sin orderIndex la sección queda al final")
    void missingOrderIndexGoesLast() {
        server.expect(requestTo(pageUrl(0))).andRespond(withSuccess("""
                {"content":[
                  {"id":"%s","title":"Sin posición","order_index":null,"is_active":true},
                  {"id":"%s","title":"Primera","order_index":1,"is_active":true}
                ],"page":0,"size":50,"total_elements":2,"total_pages":1}
                """.formatted(UUID.randomUUID(), UUID.randomUUID()), MediaType.APPLICATION_JSON));

        assertThat(client.sectionsOf(COHORT)).extracting(CourseSection::title)
                .containsExactly("Primera", "Sin posición");
        server.verify();
    }

    @Test
    @DisplayName("si una página posterior omite metadatos, falla el catálogo completo")
    void laterPageWithoutMetadataIsUnavailable() {
        server.expect(requestTo(pageUrl(0))).andRespond(withSuccess("""
                {"content":[{"id":"%s","title":"A","order_index":0,"is_active":true}],
                 "page":0,"size":50,"total_elements":51,"total_pages":2}
                """.formatted(UUID.randomUUID()), MediaType.APPLICATION_JSON));
        server.expect(requestTo(pageUrl(1))).andRespond(withSuccess("""
                {"content":[{"id":"%s","title":"B","order_index":1,"is_active":true}],
                 "page":1,"size":50}
                """.formatted(UUID.randomUUID()), MediaType.APPLICATION_JSON));

        assertThatExceptionOfType(CatalogUnavailableException.class)
                .isThrownBy(() -> client.sectionsOf(COHORT));
        server.verify();
    }

    @Test
    @DisplayName("lee todas las páginas del catálogo")
    void readsEveryPage() {
        List<UUID> sectionIds = randomIds(51);
        server.expect(requestTo(pageUrl(0)))
                .andRespond(withSuccess(pageResponse(sectionJson(sectionIds, 0, 50), 0, 51, 2),
                        MediaType.APPLICATION_JSON));
        server.expect(requestTo(pageUrl(1)))
                .andRespond(withSuccess(pageResponse(sectionJson(sectionIds, 50, 1), 1, 51, 2),
                        MediaType.APPLICATION_JSON));

        assertThat(client.sectionsOf(COHORT)).extracting(CourseSection::title)
                .containsExactlyElementsOf(sectionTitles(51));
        server.verify();
    }

    @Test
    @DisplayName("una respuesta sin contenido es indisponibilidad")
    void incompletePageIsUnavailable() {
        server.expect(requestTo(pageUrl(0)))
                .andRespond(withSuccess("""
                        {"content":null,"page":0,"size":50,"total_elements":0,"total_pages":0}
                        """, MediaType.APPLICATION_JSON));

        assertThatExceptionOfType(CatalogUnavailableException.class)
                .isThrownBy(() -> client.sectionsOf(COHORT));
    }

    @Test
    @DisplayName("un cambio de metadatos entre páginas es indisponibilidad")
    void changingPageMetadataIsUnavailable() {
        List<UUID> sectionIds = randomIds(51);
        server.expect(requestTo(pageUrl(0)))
                .andRespond(withSuccess(pageResponse(sectionJson(sectionIds, 0, 50), 0, 51, 2),
                        MediaType.APPLICATION_JSON));
        server.expect(requestTo(pageUrl(1)))
                .andRespond(withSuccess(pageResponse(sectionJson(sectionIds, 50, 1), 1, 52, 2),
                        MediaType.APPLICATION_JSON));

        assertThatExceptionOfType(CatalogUnavailableException.class)
                .isThrownBy(() -> client.sectionsOf(COHORT));
        server.verify();
    }

    @Test
    @DisplayName("un 404 de Courses es cohorte inexistente, no una caída: no se usan unidades por defecto")
    void notFoundIsACohortThatDoesNotExist() {
        server.expect(requestTo(pageUrl(0))).andRespond(withStatus(HttpStatus.NOT_FOUND));

        assertThatExceptionOfType(ApiException.class)
                .isThrownBy(() -> client.sectionsOf(COHORT))
                .isNotInstanceOf(CatalogUnavailableException.class)
                .satisfies(e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
        server.verify();
    }

    @Test
    @DisplayName("un 403 de Courses (token sin el scope) es indisponibilidad")
    void forbiddenIsUnavailable() {
        server.expect(requestTo(pageUrl(0))).andRespond(withStatus(HttpStatus.FORBIDDEN));

        assertThatExceptionOfType(CatalogUnavailableException.class).isThrownBy(() -> client.sectionsOf(COHORT));
        server.verify();
    }

    @Test
    @DisplayName("un 401 se registra y no se reintenta: una sola llamada y falla")
    void unauthorizedIsLoggedAndNotRetried() {
        Logger logger = (Logger) LoggerFactory.getLogger(HttpCourseSectionsClient.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            server.expect(requestTo(pageUrl(0))).andRespond(withStatus(HttpStatus.UNAUTHORIZED));

            assertThatExceptionOfType(CatalogUnavailableException.class)
                    .isThrownBy(() -> client.sectionsOf(COHORT));

            assertThat(appender.list)
                    .anyMatch(event -> event.getLevel() == Level.WARN
                            && event.getFormattedMessage().contains("401"));
            server.verify();
        } finally {
            logger.detachAppender(appender);
        }
    }

    @Test
    @DisplayName("un 5xx de Courses es indisponibilidad")
    void serverErrorIsUnavailable() {
        server.expect(requestTo(pageUrl(0))).andRespond(withServerError());

        assertThatExceptionOfType(CatalogUnavailableException.class).isThrownBy(() -> client.sectionsOf(COHORT));
        server.verify();
    }

    @Test
    @DisplayName("sin token técnico no se llama a Courses y se señala indisponibilidad")
    void missingTokenIsUnavailable() {
        RestClient.Builder builder = builderWithProductionNaming();
        MockRestServiceServer untouched = MockRestServiceServer.bindTo(builder).build();
        HttpCourseSectionsClient withoutToken = new HttpCourseSectionsClient(
                builder, properties(), target -> "", new CourseTokenRejectionMonitor(3));

        assertThatExceptionOfType(CatalogUnavailableException.class)
                .isThrownBy(() -> withoutToken.sectionsOf(COHORT));
        untouched.verify();
    }

    @Test
    @DisplayName("si el emisor no entrega token no se llama a Courses")
    void tokenProviderFailureIsUnavailable() {
        RestClient.Builder builder = builderWithProductionNaming();
        MockRestServiceServer untouched = MockRestServiceServer.bindTo(builder).build();
        HttpCourseSectionsClient withoutToken = new HttpCourseSectionsClient(builder, properties(), target -> {
            throw new TechnicalTokenUnavailableException("Users no responde");
        }, new CourseTokenRejectionMonitor(3));

        assertThatExceptionOfType(CatalogUnavailableException.class)
                .isThrownBy(() -> withoutToken.sectionsOf(COHORT));
        untouched.verify();
    }

    @Test
    @DisplayName("el recorrido se corta en max-pages: un totalPages absurdo no dispara llamadas sin fin")
    void stopsAtTheConfiguredPageLimit() {
        RestClient.Builder builder = builderWithProductionNaming();
        MockRestServiceServer capped = MockRestServiceServer.bindTo(builder).build();
        HttpCourseSectionsClient limited = new HttpCourseSectionsClient(builder, properties(2),
                target -> "technical-token", new CourseTokenRejectionMonitor(3));

        capped.expect(requestTo(pageUrl(0))).andRespond(withSuccess("""
                {"content":[{"id":"%s","title":"Unidad","order_index":0,"is_active":true}],
                 "page":0,"size":50,"total_elements":401,"total_pages":9}
                """.formatted(UUID.randomUUID()), MediaType.APPLICATION_JSON));

        assertThatExceptionOfType(CatalogUnavailableException.class)
                .isThrownBy(() -> limited.sectionsOf(COHORT));
        capped.verify();
    }

    @Test
    @DisplayName("vencido el tiempo total no pide otra página y queda indisponible")
    void stopsWhenTheTotalTimeoutExpires() {
        RestClient.Builder builder = builderWithProductionNaming();
        MockRestServiceServer capped = MockRestServiceServer.bindTo(builder).build();
        HttpCourseSectionsClient limited = new HttpCourseSectionsClient(builder, properties(100, Duration.ZERO),
                target -> "technical-token", new CourseTokenRejectionMonitor(3));

        capped.expect(requestTo(pageUrl(0))).andRespond(withSuccess("""
                {"content":[{"id":"%s","title":"Unidad","order_index":0,"is_active":true}],
                 "page":0,"size":50,"total_elements":51,"total_pages":2}
                """.formatted(UUID.randomUUID()), MediaType.APPLICATION_JSON));

        assertThatExceptionOfType(CatalogUnavailableException.class)
                .isThrownBy(() -> limited.sectionsOf(COHORT));
        capped.verify();
    }

    @Test
    @DisplayName("is_visible no se re-filtra: la lista de Courses se consume tal cual (§7.7)")
    void visibilityIsNotRefilteredClientSide() {
        server.expect(requestTo(pageUrl(0))).andRespond(withSuccess("""
                {"content":[
                  {"id":"%s","title":"Primera","order_index":1,"is_active":true,"is_visible":true},
                  {"id":"%s","title":"Segunda","order_index":2,"is_active":true,"is_visible":false}
                ],"page":0,"size":50,"total_elements":2,"total_pages":1}
                """.formatted(UUID.randomUUID(), UUID.randomUUID()), MediaType.APPLICATION_JSON));

        assertThat(client.sectionsOf(COHORT)).extracting(CourseSection::title)
                .containsExactly("Primera", "Segunda");
        server.verify();
    }

    @Test
    @DisplayName("campos de Courses fuera del contrato no rompen el binding (§7.7)")
    void unknownFieldsAreIgnored() {
        server.expect(requestTo(pageUrl(0))).andRespond(withSuccess("""
                {"content":[
                  {"id":"%s","title":"Unidad","order_index":1,"is_active":true,
                   "required_group_id":null,"extra_desconocido":"x"}
                ],"page":0,"size":50,"total_elements":1,"total_pages":1,"sort":"order_index"}
                """.formatted(UUID.randomUUID()), MediaType.APPLICATION_JSON));

        assertThat(client.sectionsOf(COHORT)).extracting(CourseSection::title)
                .containsExactly("Unidad");
        server.verify();
    }

    /** Configuración de prueba con el par audience/scope del contrato M2M. */
    private static CourseSectionsProperties properties() {
        return properties(100);
    }

    /** Configuración de prueba con el tope de páginas indicado. */
    private static CourseSectionsProperties properties(int maxPages) {
        return properties(maxPages, Duration.ofSeconds(8));
    }

    /** Configuración de prueba con el tope de páginas y el tiempo total indicados. */
    private static CourseSectionsProperties properties(int maxPages, Duration totalTimeout) {
        return new CourseSectionsProperties("http://gateway",
                "/api/course/course-cohorts/{courseCohortId}/sections", 50, maxPages, Duration.ofSeconds(2),
                totalTimeout, "course-service", "course.sections.read", ClientMode.HTTP);
    }

    /** URL de una página concreta del listado. */
    private static String pageUrl(int page) {
        return URL + "?page=" + page + "&size=50&organization_id=" + TestOrganization.ID;
    }

    private String pageResponse(String content, int page, long totalElements, int totalPages) {
        return """
                {"content":[%s],"page":%d,"size":50,"total_elements":%d,"total_pages":%d}
                """.formatted(content, page, totalElements, totalPages);
    }

    private String sectionJson(List<UUID> ids, int offset, int count) {
        List<String> items = new ArrayList<>();
        for (int index = offset; index < offset + count; index++) {
            items.add("""
                    {"id":"%s","title":"Section %d","order_index":%d,"is_active":true}
                    """.formatted(ids.get(index), index, index).trim());
        }
        return String.join(",", items);
    }

    private List<UUID> randomIds(int count) {
        List<UUID> ids = new ArrayList<>();
        for (int index = 0; index < count; index++) {
            ids.add(UUID.randomUUID());
        }
        return ids;
    }

    private List<String> sectionTitles(int count) {
        List<String> titles = new ArrayList<>();
        for (int index = 0; index < count; index++) {
            titles.add("Section " + index);
        }
        return titles;
    }

    @Test
    @DisplayName("asserts the request organization with organization_id, as Courses requires for a service token")
    void sendsTheRequestOrganization() {
        UUID organizationId = UUID.randomUUID();
        server.expect(requestTo(startsWith(URL)))
                .andExpect(queryParam("organization_id", organizationId.toString()))
                .andRespond(withSuccess("""
                        {"content":[],"page":0,"size":50,"total_elements":0,"total_pages":0}
                        """, MediaType.APPLICATION_JSON));

        OrganizationContext.withOrganization(organizationId, () -> client.sectionsOf(COHORT));

        server.verify();
    }
}
