package com.utn.tpi.roadmap.clients.courses;

import com.utn.tpi.roadmap.common.organization.OrganizationContext;
import com.utn.tpi.roadmap.support.BoundTestOrganization;
import org.junit.jupiter.api.extension.ExtendWith;
import com.utn.tpi.roadmap.support.TestOrganization;
import com.utn.tpi.roadmap.clients.ClientMode;
import com.utn.tpi.roadmap.clients.auth.TechnicalTokenTarget;
import com.utn.tpi.roadmap.clients.auth.TechnicalTokenUnavailableException;
import com.utn.tpi.roadmap.clients.support.BlockingRequestFactory;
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
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.ExpectedCount.once;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.headerDoesNotExist;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withResourceNotFound;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import static org.springframework.http.HttpStatus.FORBIDDEN;

/**
 * Cliente M2M de pertenencia docente de Courses (HU-47):
 * {@code GET /api/course/course-cohorts/{id}/teaching-memberships/{userId}} con
 * {@code Authorization: Bearer} y sin headers de persona.
 */
@ExtendWith(BoundTestOrganization.class)
class HttpCohortOwnershipClientTest {

    private static final String BASE_URL = "http://gateway";
    private static final String OWNERSHIP_PATH =
            "/api/course/course-cohorts/{courseCohortId}/teaching-memberships/{userId}";

    private static final UUID PROFESSOR_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID COHORT_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final UUID ORGANIZATION_ID = TestOrganization.ID;

    private static final String OWNERSHIP_URL =
            BASE_URL + "/api/course/course-cohorts/" + COHORT_ID + "/teaching-memberships/" + PROFESSOR_ID
                    + "?organization_id=" + ORGANIZATION_ID;

    private static final String COHORT_URL = BASE_URL + "/api/course/course-cohorts/" + COHORT_ID
            + "?organization_id=" + ORGANIZATION_ID;

    private static final String SECTIONS_URL = BASE_URL + "/api/course/course-cohorts/" + COHORT_ID
            + "/sections?page=0&size=1&organization_id=" + ORGANIZATION_ID;

    private static final Duration CACHE_TTL = Duration.ofSeconds(30);

    private static final Duration FAILURE_TTL = Duration.ofSeconds(5);

    private MockRestServiceServer server;
    private AtomicLong clock;
    private AtomicReference<TechnicalTokenTarget> requestedTarget;
    private HttpCohortOwnershipClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = builderWithProductionNaming();
        server = MockRestServiceServer.bindTo(builder).build();
        clock = new AtomicLong(0L);
        requestedTarget = new AtomicReference<>();

        CoursesCatalogProperties properties = properties();
        client = new HttpCohortOwnershipClient(builder, properties, target -> {
            requestedTarget.set(target);
            return "technical-token";
        }, () -> clock.get());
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

    /** Configuración de prueba con los defaults HU-47 del contrato M2M. */
    private static CoursesCatalogProperties properties() {
        return new CoursesCatalogProperties(
                BASE_URL,
                OWNERSHIP_PATH,
                CACHE_TTL,
                FAILURE_TTL,
                500,
                "course-service",
                "course.teaching-membership.read",
                CoursesCatalogProperties.DEFAULT_COHORT_PATH,
                CoursesCatalogProperties.DEFAULT_COHORT_TOKEN_SCOPE,
                CoursesCatalogProperties.DEFAULT_VISIBILITY_FALLBACK_PATH,
                CoursesCatalogProperties.DEFAULT_VISIBILITY_FALLBACK_TOKEN_SCOPE,
                CoursesCatalogProperties.DEFAULT_AI_POLICY_PATH,
                CoursesCatalogProperties.DEFAULT_AI_POLICY_CACHE_TTL,
                FAILURE_TTL,
                CoursesCatalogProperties.DEFAULT_AI_POLICY_MAX_CACHE_SIZE,
                ClientMode.HTTP,
                Duration.ofSeconds(2)
        );
    }

    @Test
    @DisplayName("Devuelve true cuando Courses responde 200 en teaching-memberships usando Bearer y sin headers de persona")
    void returnsTrueOn200() {
        server.expect(once(), requestTo(OWNERSHIP_URL))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer technical-token"))
                .andExpect(headerDoesNotExist("X-Principal-Type"))
                .andExpect(headerDoesNotExist("X-User-Id"))
                .andExpect(headerDoesNotExist("X-User-Roles"))
                .andRespond(withSuccess("{\"can_write\":true}", MediaType.APPLICATION_JSON));

        boolean isOwner = client.isOwner(PROFESSOR_ID, COHORT_ID);

        assertThat(isOwner).isTrue();
        server.verify();
    }

    @Test
    @DisplayName("Solicita el token técnico con audience course-service y scope course.teaching-membership.read")
    void requestsTokenForTheCoursesContract() {
        server.expect(once(), requestTo(OWNERSHIP_URL))
                .andRespond(withSuccess("{\"can_write\":true}", MediaType.APPLICATION_JSON));

        client.isOwner(PROFESSOR_ID, COHORT_ID);

        assertThat(requestedTarget.get()).isEqualTo(
                new TechnicalTokenTarget("course-service", "course.teaching-membership.read"));
        server.verify();
    }

    @Test
    @DisplayName("No trata una asignación de solo lectura como permiso para editar")
    void returnsFalseForReadOnlyTeachingAssignment() {
        server.expect(once(), requestTo(OWNERSHIP_URL))
                .andRespond(withSuccess("{\"can_write\":false}", MediaType.APPLICATION_JSON));

        assertThat(client.isOwner(PROFESSOR_ID, COHORT_ID)).isFalse();
        server.verify();
    }

    @Test
    @DisplayName("Incluye organization_id al consultar una cohorte con scope course.enrollment.read")
    void checksCohortInTheRequestedOrganization() {
        server.expect(once(), requestTo(COHORT_URL))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer technical-token"))
                .andExpect(headerDoesNotExist("X-Principal-Type"))
                .andExpect(headerDoesNotExist("X-User-Id"))
                .andRespond(withSuccess());

        assertThat(client.isInOrganization(COHORT_ID, ORGANIZATION_ID)).isTrue();
        assertThat(requestedTarget.get()).isEqualTo(
                new TechnicalTokenTarget("course-service", "course.enrollment.read"));
        server.verify();
    }

    @Test
    void readsCurrentArchiveStatusEvenWhenVisibilityIsCached() {
        server.expect(once(), requestTo(COHORT_URL)).andRespond(withSuccess());
        server.expect(once(), requestTo(COHORT_URL))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer technical-token"))
                .andRespond(withSuccess("{\"status\":\"ACTIVE\"}", MediaType.APPLICATION_JSON));
        server.expect(once(), requestTo(COHORT_URL))
                .andRespond(withSuccess("{\"status\":\"ARCHIVED\"}", MediaType.APPLICATION_JSON));

        assertThat(client.isInOrganization(COHORT_ID, ORGANIZATION_ID)).isTrue();
        assertThat(client.isArchived(COHORT_ID)).isFalse();
        assertThat(client.isArchived(COHORT_ID)).isTrue();
        assertThat(requestedTarget.get()).isEqualTo(new TechnicalTokenTarget("course-service", "course.enrollment.read"));
        server.verify();
    }

    @Test
    void doesNotTreatAMissingStatusAsEditable() {
        server.expect(once(), requestTo(COHORT_URL)).andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> client.isArchived(COHORT_ID)).isInstanceOf(OwnershipUnavailableException.class);
        server.verify();
    }

    @Test
    @DisplayName("Devuelve false cuando Courses oculta la cohorte por organización")
    void returnsFalseWhenCohortIsOutsideTheOrganization() {
        server.expect(once(), requestTo(COHORT_URL)).andRespond(withResourceNotFound());
        server.expect(once(), requestTo(SECTIONS_URL)).andRespond(withResourceNotFound());

        assertThat(client.isInOrganization(COHORT_ID, ORGANIZATION_ID)).isFalse();
        server.verify();
    }

    @Test
    @DisplayName("Acepta una cohorte DRAFT si el listado de secciones la expone")
    void acceptsACohortWhoseDetailIsHiddenButSectionsAreVisible() {
        server.expect(once(), requestTo(COHORT_URL)).andRespond(withResourceNotFound());
        server.expect(once(), requestTo(SECTIONS_URL))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer technical-token"))
                .andExpect(headerDoesNotExist("X-Principal-Type"))
                .andExpect(headerDoesNotExist("X-User-Id"))
                .andRespond(withSuccess("[]", MediaType.APPLICATION_JSON));

        assertThat(client.isInOrganization(COHORT_ID, ORGANIZATION_ID)).isTrue();
        assertThat(requestedTarget.get()).isEqualTo(
                new TechnicalTokenTarget("course-service", "course.sections.read"));
        server.verify();
    }

    @Test
    @DisplayName("También usa el listado de secciones cuando el detalle responde 403")
    void acceptsACohortWhenTheDetailIsForbiddenButSectionsAreVisible() {
        server.expect(once(), requestTo(COHORT_URL)).andRespond(withStatus(FORBIDDEN));
        server.expect(once(), requestTo(SECTIONS_URL)).andRespond(withSuccess("[]", MediaType.APPLICATION_JSON));

        assertThat(client.isInOrganization(COHORT_ID, ORGANIZATION_ID)).isTrue();
        server.verify();
    }

    @Test
    @DisplayName("Un 403 del listado de secciones es indisponibilidad, no una cohorte oculta")
    void aForbiddenSectionsFallbackIsUnavailable() {
        server.expect(once(), requestTo(COHORT_URL)).andRespond(withResourceNotFound());
        server.expect(once(), requestTo(SECTIONS_URL)).andRespond(withStatus(FORBIDDEN));

        assertThatThrownBy(() -> client.isInOrganization(COHORT_ID, ORGANIZATION_ID))
                .isExactlyInstanceOf(OwnershipUnavailableException.class)
                .extracting(e -> ((ApiException) e).getDetailMessageCode())
                .isEqualTo("error.courses.ownership-unavailable");
        server.verify();
    }

    @Test
    @DisplayName("Un 5xx del listado de secciones es indisponibilidad")
    void aFailingSectionsFallbackIsUnavailable() {
        server.expect(once(), requestTo(COHORT_URL)).andRespond(withResourceNotFound());
        server.expect(once(), requestTo(SECTIONS_URL)).andRespond(withServerError());

        assertThatThrownBy(() -> client.isInOrganization(COHORT_ID, ORGANIZATION_ID))
                .isExactlyInstanceOf(OwnershipUnavailableException.class);
        server.verify();
    }

    @Test
    @DisplayName("Una cohorte DRAFT visible por secciones no está archivada")
    void aDraftCohortVisibleThroughSectionsIsNotArchived() {
        server.expect(once(), requestTo(COHORT_URL)).andRespond(withResourceNotFound());
        server.expect(once(), requestTo(SECTIONS_URL)).andRespond(withSuccess("[]", MediaType.APPLICATION_JSON));

        assertThat(client.isArchived(COHORT_ID)).isFalse();
        server.verify();
    }

    @Test
    @DisplayName("Devuelve false cuando Courses responde 403 Forbidden")
    void returnsFalseWhenForbidden() {
        server.expect(once(), requestTo(OWNERSHIP_URL))
                .andRespond(withStatus(FORBIDDEN));

        boolean isOwner = client.isOwner(PROFESSOR_ID, COHORT_ID);

        assertThat(isOwner).isFalse();
        server.verify();
    }

    @Test
    @DisplayName("Devuelve false cuando Courses responde 404 Not Found")
    void returnsFalseWhenNotFound() {
        server.expect(once(), requestTo(OWNERSHIP_URL))
                .andRespond(withResourceNotFound());

        boolean isOwner = client.isOwner(PROFESSOR_ID, COHORT_ID);

        assertThat(isOwner).isFalse();
        server.verify();
    }

    @Test
    @DisplayName("Lanza OwnershipUnavailableException ante error 500 de Courses")
    void throwsExceptionOnServerError() {
        server.expect(once(), requestTo(OWNERSHIP_URL))
                .andRespond(withServerError());

        assertThatThrownBy(() -> client.isOwner(PROFESSOR_ID, COHORT_ID))
                .isExactlyInstanceOf(OwnershipUnavailableException.class)
                .extracting(e -> ((ApiException) e).getDetailMessageCode())
                .isEqualTo("error.courses.ownership-unavailable");

        server.verify();
    }

    @Test
    @DisplayName("Sin token técnico no se llama a Courses y se señala indisponibilidad")
    void missingTokenIsUnavailable() {
        RestClient.Builder builder = builderWithProductionNaming();
        MockRestServiceServer untouched = MockRestServiceServer.bindTo(builder).build();
        HttpCohortOwnershipClient withoutToken = new HttpCohortOwnershipClient(
                builder, properties(), target -> {
                    throw new TechnicalTokenUnavailableException("Users no responde");
                }, () -> clock.get());

        assertThatThrownBy(() -> withoutToken.isOwner(PROFESSOR_ID, COHORT_ID))
                .isExactlyInstanceOf(OwnershipTokenUnavailableException.class)
                .extracting(e -> ((ApiException) e).getDetailMessageCode())
                .isEqualTo("error.courses.ownership-token-unavailable");
        untouched.verify();
    }

    @Test
    @DisplayName("Utiliza la caché en memoria y no repite la petición HTTP dentro del TTL")
    void usesCacheWithinTtl() {
        server.expect(once(), requestTo(OWNERSHIP_URL))
                .andRespond(withSuccess("{\"can_write\":true}", MediaType.APPLICATION_JSON));

        assertThat(client.isOwner(PROFESSOR_ID, COHORT_ID)).isTrue();
        // Segunda llamada dentro del TTL no va a Courses
        assertThat(client.isOwner(PROFESSOR_ID, COHORT_ID)).isTrue();

        server.verify();
    }

    @Test
    @DisplayName("Un 5xx se recuerda solo por su ventana corta y después se reintenta")
    void aFailureIsCachedForTheFailureTtlAndThenRetried() {
        server.expect(once(), requestTo(OWNERSHIP_URL)).andRespond(withServerError());
        server.expect(once(), requestTo(OWNERSHIP_URL))
                .andRespond(withSuccess("{\"can_write\":true}", MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> client.isOwner(PROFESSOR_ID, COHORT_ID))
                .isExactlyInstanceOf(OwnershipUnavailableException.class);
        assertThatThrownBy(() -> client.isOwner(PROFESSOR_ID, COHORT_ID))
                .isExactlyInstanceOf(OwnershipUnavailableException.class);

        clock.addAndGet(FAILURE_TTL.plusSeconds(1).toNanos());

        assertThat(client.isOwner(PROFESSOR_ID, COHORT_ID)).isTrue();
        server.verify();
    }

    @Test
    @DisplayName("#474: si Courses falla, una cohorte con datos en la organización sigue visible")
    void aFailingVisibilityCheckIsConfirmedByLocalData() {
        List<UUID> organizations = new ArrayList<>();
        HttpCohortOwnershipClient withEvidence = clientWithEvidence(cohort -> {
            organizations.add(OrganizationContext.requireCurrent());
            return COHORT_ID.equals(cohort);
        });
        server.expect(once(), requestTo(COHORT_URL)).andRespond(withServerError());

        assertThat(withEvidence.isInOrganization(COHORT_ID, ORGANIZATION_ID)).isTrue();
        // La falla queda recordada: el siguiente request no vuelve a esperar a Courses.
        assertThat(withEvidence.isInOrganization(COHORT_ID, ORGANIZATION_ID)).isTrue();
        assertThat(organizations).containsOnly(ORGANIZATION_ID);
        server.verify();
    }

    @Test
    @DisplayName("#474: sin datos locales de la cohorte, la falla de Courses sigue siendo indisponibilidad")
    void aFailingVisibilityCheckWithoutLocalDataIsUnavailable() {
        HttpCohortOwnershipClient withEvidence = clientWithEvidence(cohort -> false);
        server.expect(once(), requestTo(COHORT_URL)).andRespond(withServerError());

        assertThatThrownBy(() -> withEvidence.isInOrganization(COHORT_ID, ORGANIZATION_ID))
                .isExactlyInstanceOf(OwnershipUnavailableException.class);
        server.verify();
    }

    @Test
    @DisplayName("#474: los datos locales no contradicen a Courses cuando niega la cohorte")
    void localDataDoesNotOverrideAHiddenCohort() {
        HttpCohortOwnershipClient withEvidence = clientWithEvidence(cohort -> true);
        server.expect(once(), requestTo(COHORT_URL)).andRespond(withResourceNotFound());
        server.expect(once(), requestTo(SECTIONS_URL)).andRespond(withResourceNotFound());

        assertThat(withEvidence.isInOrganization(COHORT_ID, ORGANIZATION_ID)).isFalse();
        server.verify();
    }

    private HttpCohortOwnershipClient clientWithEvidence(CohortLocalEvidence evidence) {
        RestClient.Builder builder = builderWithProductionNaming();
        server = MockRestServiceServer.bindTo(builder).build();
        return new HttpCohortOwnershipClient(builder, properties(), target -> "technical-token",
                () -> clock.get(), evidence);
    }

    @Test
    @DisplayName("Una falla de la consulta de visibilidad se recuerda y no repite la espera en cada request")
    void aVisibilityFailureIsRememberedForTheFailureTtl() {
        server.expect(once(), requestTo(COHORT_URL)).andRespond(withServerError());
        server.expect(once(), requestTo(COHORT_URL)).andRespond(withSuccess());

        assertThatThrownBy(() -> client.isInOrganization(COHORT_ID, ORGANIZATION_ID))
                .isExactlyInstanceOf(OwnershipUnavailableException.class);
        assertThatThrownBy(() -> client.isInOrganization(COHORT_ID, ORGANIZATION_ID))
                .isExactlyInstanceOf(OwnershipUnavailableException.class);

        clock.addAndGet(FAILURE_TTL.plusSeconds(1).toNanos());

        assertThat(client.isInOrganization(COHORT_ID, ORGANIZATION_ID)).isTrue();
        server.verify();
    }

    @Test
    @DisplayName("Un false exitoso vive el TTL normal, no el de las fallas")
    void aSuccessfulFalseUsesTheNormalCacheTtl() {
        server.expect(once(), requestTo(OWNERSHIP_URL)).andRespond(withStatus(FORBIDDEN));
        server.expect(once(), requestTo(OWNERSHIP_URL))
                .andRespond(withSuccess("{\"can_write\":true}", MediaType.APPLICATION_JSON));

        assertThat(client.isOwner(PROFESSOR_ID, COHORT_ID)).isFalse();
        clock.addAndGet(FAILURE_TTL.plusSeconds(1).toNanos());

        assertThat(client.isOwner(PROFESSOR_ID, COHORT_ID)).isFalse();
        clock.addAndGet(CACHE_TTL.toNanos());

        assertThat(client.isOwner(PROFESSOR_ID, COHORT_ID)).isTrue();
        server.verify();
    }

    @Test
    @DisplayName("N llamadas concurrentes a la misma clave hacen una sola consulta a Courses")
    void concurrentCallsForTheSameKeyLoadOnce() throws Exception {
        BlockingRequestFactory downstream = new BlockingRequestFactory(HttpStatus.OK, "{\"can_write\":true}");
        HttpCohortOwnershipClient singleFlight = new HttpCohortOwnershipClient(
                RestClient.builder().requestFactory(downstream), properties(), target -> "technical-token",
                () -> clock.get());
        int callers = 12;
        ExecutorService pool = Executors.newFixedThreadPool(callers);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Boolean>> results = new ArrayList<>();
        try {
            for (int i = 0; i < callers; i++) {
                results.add(pool.submit(() -> {
                    start.await();
                    return OrganizationContext.withOrganization(TestOrganization.ID, () -> singleFlight.isOwner(PROFESSOR_ID, COHORT_ID));
                }));
            }
            start.countDown();
            assertThat(downstream.awaitFirstRequest()).isTrue();
            downstream.release();

            for (Future<Boolean> result : results) {
                assertThat(result.get(5, TimeUnit.SECONDS)).isTrue();
            }
            assertThat(downstream.requests()).isEqualTo(1);
        } finally {
            downstream.release();
            pool.shutdownNow();
        }
    }
}
