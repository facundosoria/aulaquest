package com.utn.tpi.roadmap.clients.courses;

import com.utn.tpi.roadmap.clients.ClientMode;
import com.utn.tpi.roadmap.clients.auth.TechnicalTokenTarget;
import com.utn.tpi.roadmap.clients.auth.TechnicalTokenUnavailableException;
import com.utn.tpi.roadmap.clients.support.BlockingRequestFactory;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.common.organization.OrganizationContext;
import com.utn.tpi.roadmap.support.TestOrganization;
import org.junit.jupiter.api.AfterEach;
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
 * Cliente M2M de la política de IA de la cohorte (#332):
 * {@code GET /api/course/course-cohorts/{id}} con Bearer y sin headers de persona.
 */
class HttpCourseAiPolicyClientTest {

    private static final String BASE_URL = "http://gateway";
    private static final UUID COHORT_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final String POLICY_URL = BASE_URL + "/api/course/course-cohorts/" + COHORT_ID
            + "?organization_id=" + TestOrganization.ID;
    private static final Duration FAILURE_TTL = Duration.ofSeconds(5);

    private MockRestServiceServer server;
    private AtomicLong clock;
    private AtomicReference<TechnicalTokenTarget> requestedTarget;
    private HttpCourseAiPolicyClient client;
    private OrganizationContext.Scope organization;

    @AfterEach
    void closeOrganization() {
        organization.close();
    }

    @Test
    @DisplayName("Sin organización en el contexto falla y no llama a Courses")
    void withoutOrganizationFailsWithoutCallingCourses() {
        organization.close();

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> client.isAiEnabled(COHORT_ID))
                .isInstanceOf(IllegalStateException.class);
        server.verify();
        organization = OrganizationContext.open(TestOrganization.ID);
    }

    @BeforeEach
    void setUp() {
        organization = OrganizationContext.open(TestOrganization.ID);
        RestClient.Builder builder = builderWithProductionNaming();
        server = MockRestServiceServer.bindTo(builder).build();
        clock = new AtomicLong(0L);
        requestedTarget = new AtomicReference<>();
        client = new HttpCourseAiPolicyClient(builder, properties(Duration.ofSeconds(60)), target -> {
            requestedTarget.set(target);
            return "technical-token";
        }, () -> clock.get());
    }

    @Test
    @DisplayName("Devuelve true cuando Courses informa ai_enabled=true")
    void returnsTrueWhenCourseEnablesAi() {
        server.expect(once(), requestTo(POLICY_URL))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer technical-token"))
                .andExpect(headerDoesNotExist("X-User-Id"))
                .andRespond(withSuccess("{\"ai_enabled\":true}", MediaType.APPLICATION_JSON));

        assertThat(client.isAiEnabled(COHORT_ID)).isTrue();
        server.verify();
    }

    @Test
    @DisplayName("Devuelve false cuando Courses informa ai_enabled=false")
    void returnsFalseWhenCourseDisablesAi() {
        server.expect(once(), requestTo(POLICY_URL))
                .andRespond(withSuccess("{\"ai_enabled\":false}", MediaType.APPLICATION_JSON));

        assertThat(client.isAiEnabled(COHORT_ID)).isFalse();
        server.verify();
    }

    @Test
    @DisplayName("Una política ausente no concede IA")
    void missingPolicyDoesNotGrantAi() {
        server.expect(once(), requestTo(POLICY_URL))
                .andRespond(withSuccess("{\"id\":\"" + COHORT_ID + "\"}", MediaType.APPLICATION_JSON));

        assertThat(client.isAiEnabled(COHORT_ID)).isFalse();
        server.verify();
    }

    @Test
    @DisplayName("Una cohorte inexistente no concede IA")
    void notFoundDoesNotGrantAi() {
        server.expect(once(), requestTo(POLICY_URL)).andRespond(withResourceNotFound());

        assertThat(client.isAiEnabled(COHORT_ID)).isFalse();
        server.verify();
    }

    @Test
    @DisplayName("Solicita el token con audience course-service y el scope de lectura de la cohorte")
    void requestsTokenForTheCoursesContract() {
        server.expect(once(), requestTo(POLICY_URL))
                .andRespond(withSuccess("{\"ai_enabled\":true}", MediaType.APPLICATION_JSON));

        client.isAiEnabled(COHORT_ID);

        assertThat(requestedTarget.get()).isEqualTo(
                new TechnicalTokenTarget("course-service", "course.enrollment.read"));
        server.verify();
    }

    @Test
    @DisplayName("Un rechazo de Courses se informa como política no disponible")
    void forbiddenIsUnavailable() {
        server.expect(once(), requestTo(POLICY_URL)).andRespond(withStatus(FORBIDDEN));

        assertThatThrownBy(() -> client.isAiEnabled(COHORT_ID))
                .isExactlyInstanceOf(CourseAiPolicyUnavailableException.class)
                .extracting(e -> ((ApiException) e).getDetailMessageCode())
                .isEqualTo("error.courses.ai-policy-unavailable");
        server.verify();
    }

    @Test
    @DisplayName("Un error 500 de Courses se informa como política no disponible")
    void serverErrorIsUnavailable() {
        server.expect(once(), requestTo(POLICY_URL)).andRespond(withServerError());

        assertThatThrownBy(() -> client.isAiEnabled(COHORT_ID))
                .isExactlyInstanceOf(CourseAiPolicyUnavailableException.class);
        server.verify();
    }

    @Test
    @DisplayName("Sin token técnico no se llama a Courses")
    void missingTokenIsUnavailable() {
        RestClient.Builder builder = builderWithProductionNaming();
        MockRestServiceServer untouched = MockRestServiceServer.bindTo(builder).build();
        HttpCourseAiPolicyClient withoutToken = new HttpCourseAiPolicyClient(
                builder, properties(Duration.ofSeconds(60)), target -> {
                    throw new TechnicalTokenUnavailableException("Users no responde");
                }, () -> clock.get());

        assertThatThrownBy(() -> withoutToken.isAiEnabled(COHORT_ID))
                .isExactlyInstanceOf(CourseAiPolicyUnavailableException.class);
        untouched.verify();
    }

    @Test
    @DisplayName("Reutiliza la política cacheada y la renueva al vencer el TTL")
    void cachesPolicyWithinTtlAndRefreshesAfter() {
        server.expect(once(), requestTo(POLICY_URL))
                .andRespond(withSuccess("{\"ai_enabled\":true}", MediaType.APPLICATION_JSON));
        server.expect(once(), requestTo(POLICY_URL))
                .andRespond(withSuccess("{\"ai_enabled\":false}", MediaType.APPLICATION_JSON));

        assertThat(client.isAiEnabled(COHORT_ID)).isTrue();
        assertThat(client.isAiEnabled(COHORT_ID)).isTrue();

        clock.addAndGet(Duration.ofSeconds(61).toNanos());

        assertThat(client.isAiEnabled(COHORT_ID)).isFalse();
        server.verify();
    }

    @Test
    @DisplayName("Un 5xx se recuerda solo por su ventana corta y después se reintenta")
    void aFailureIsCachedForTheFailureTtlAndThenRetried() {
        server.expect(once(), requestTo(POLICY_URL)).andRespond(withServerError());
        server.expect(once(), requestTo(POLICY_URL))
                .andRespond(withSuccess("{\"ai_enabled\":true}", MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> client.isAiEnabled(COHORT_ID))
                .isExactlyInstanceOf(CourseAiPolicyUnavailableException.class);
        assertThatThrownBy(() -> client.isAiEnabled(COHORT_ID))
                .isExactlyInstanceOf(CourseAiPolicyUnavailableException.class);

        clock.addAndGet(FAILURE_TTL.plusSeconds(1).toNanos());

        assertThat(client.isAiEnabled(COHORT_ID)).isTrue();
        server.verify();
    }

    @Test
    @DisplayName("Un false exitoso vive el TTL normal de la política, no el de las fallas")
    void aSuccessfulFalseUsesTheNormalCacheTtl() {
        server.expect(once(), requestTo(POLICY_URL))
                .andRespond(withSuccess("{\"ai_enabled\":false}", MediaType.APPLICATION_JSON));
        server.expect(once(), requestTo(POLICY_URL))
                .andRespond(withSuccess("{\"ai_enabled\":true}", MediaType.APPLICATION_JSON));

        assertThat(client.isAiEnabled(COHORT_ID)).isFalse();
        clock.addAndGet(FAILURE_TTL.plusSeconds(1).toNanos());

        assertThat(client.isAiEnabled(COHORT_ID)).isFalse();
        clock.addAndGet(Duration.ofSeconds(60).toNanos());

        assertThat(client.isAiEnabled(COHORT_ID)).isTrue();
        server.verify();
    }

    @Test
    @DisplayName("N llamadas concurrentes a la misma cohorte hacen una sola consulta a Courses")
    void concurrentCallsForTheSameCohortLoadOnce() throws Exception {
        BlockingRequestFactory downstream = new BlockingRequestFactory(
                HttpStatus.OK, "{\"ai_enabled\":true}");
        HttpCourseAiPolicyClient singleFlight = new HttpCourseAiPolicyClient(
                RestClient.builder().requestFactory(downstream), properties(Duration.ofSeconds(60)),
                target -> "technical-token", () -> clock.get());
        int callers = 12;
        ExecutorService pool = Executors.newFixedThreadPool(callers);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Boolean>> results = new ArrayList<>();
        try {
            for (int i = 0; i < callers; i++) {
                results.add(pool.submit(() -> {
                    start.await();
                    return OrganizationContext.withOrganization(TestOrganization.ID,
                            () -> singleFlight.isAiEnabled(COHORT_ID));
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

    private static CoursesCatalogProperties properties(Duration cacheTtl) {
        return new CoursesCatalogProperties(
                BASE_URL,
                CoursesCatalogProperties.DEFAULT_OWNERSHIP_PATH,
                Duration.ofSeconds(30),
                Duration.ofSeconds(5),
                500,
                "course-service",
                "course.teaching-membership.read",
                CoursesCatalogProperties.DEFAULT_COHORT_PATH,
                CoursesCatalogProperties.DEFAULT_COHORT_TOKEN_SCOPE,
                CoursesCatalogProperties.DEFAULT_VISIBILITY_FALLBACK_PATH,
                CoursesCatalogProperties.DEFAULT_VISIBILITY_FALLBACK_TOKEN_SCOPE,
                CoursesCatalogProperties.DEFAULT_AI_POLICY_PATH,
                cacheTtl,
                FAILURE_TTL,
                500,
                ClientMode.HTTP,
                Duration.ofSeconds(2));
    }

    private static RestClient.Builder builderWithProductionNaming() {
        JsonMapper mapper = JsonMapper.builder()
                .propertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE)
                .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                .build();
        return RestClient.builder()
                .messageConverters(List.of(new JacksonJsonHttpMessageConverter(mapper)));
    }
}
