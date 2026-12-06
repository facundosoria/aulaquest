package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.configs.CoursesCircuitBreakerProperties;
import ar.edu.utn.frc.tup.p4.configs.CoursesClientConfig;
import ar.edu.utn.frc.tup.p4.configs.CoursesClientProperties;
import ar.edu.utn.frc.tup.p4.configs.CoursesMembershipProperties;
import ar.edu.utn.frc.tup.p4.configs.CoursesRosterProperties;
import ar.edu.utn.frc.tup.p4.configs.ServiceTokenClientConfig;
import ar.edu.utn.frc.tup.p4.configs.ServiceTokenProperties;
import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.exceptions.CoursesFailureReason;
import ar.edu.utn.frc.tup.p4.exceptions.CoursesUnavailableException;
import ar.edu.utn.frc.tup.p4.models.CohortLookup;
import ar.edu.utn.frc.tup.p4.models.CohortMembership;
import ar.edu.utn.frc.tup.p4.models.CohortGroup;
import ar.edu.utn.frc.tup.p4.models.CohortRole;
import ar.edu.utn.frc.tup.p4.models.CohortRoster;
import ar.edu.utn.frc.tup.p4.services.CoursesCallGuard;
import ar.edu.utn.frc.tup.p4.services.ServiceTokenClient;
import ar.edu.utn.frc.tup.p4.models.ServiceTokenGrant;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.client.RestClient;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * HU23 (#4809, #4813): el puerto hacia el Tema 02 pregunta si un usuario pertenece a una cohorte.
 *
 * <p>El "gateway" es un servidor HTTP del JDK con el path real de Cursos y el del token. Las respuestas
 * son las de {@code CohortMembershipResponseDto} de {@code tpi-course} ({@code develop}, {@code 25b876f}),
 * con sus nombres de campo exactos: si nuestro DTO no coincidiera con el de Cursos, el escenario 1 falla
 * aca y no en produccion como un {@code invalid_response} en cada llamada.</p>
 */
class G02ClientTest {

    private static final UUID COHORT = UUID.fromString("7d1f2a3b-4c5d-4e6f-8a9b-0c1d2e3f4a5b");
    private static final UUID USER = UUID.fromString("11111111-2222-4333-8444-555555555555");

    /** El path de Cursos detras del gateway, el de application.properties. */
    private static final String MEMBERSHIP_PATH = "/api/course/course-cohorts/{cohortId}/membership";

    /** Los paths del roster (Etapa 1 de la audiencia), los de application.properties. */
    private static final String PARTICIPANTS_PATH = "/api/course/course-cohorts/{cohortId}/participants";
    private static final String GROUPS_PATH = "/api/course/course-cohorts/{cohortId}/groups";
    private static final String PARTICIPANTS_CONTEXT = "/api/course/course-cohorts/" + COHORT + "/participants";
    private static final String GROUPS_CONTEXT = "/api/course/course-cohorts/" + COHORT + "/groups";
    private static final UUID GROUP_A = UUID.fromString("aaaaaaaa-0000-4000-8000-000000000001");
    private static final UUID STUDENT_A = UUID.fromString("aaaaaaaa-0000-4000-8000-00000000000a");
    private static final UUID STUDENT_B = UUID.fromString("aaaaaaaa-0000-4000-8000-00000000000b");
    private static final UUID TEACHER = UUID.fromString("aaaaaaaa-0000-4000-8000-0000000000ff");

    /**
     * Tiempo limite de lectura de Cursos y del token. Corto para que el caso lento no demore la suite, pero
     * con margen para el primer pedido de la clase, que paga el arranque en frio de la JVM.
     */
    private static final Duration READ_TIMEOUT = Duration.ofSeconds(1);

    private final AtomicInteger coursesCalls = new AtomicInteger();
    private final AtomicReference<String> lastQuery = new AtomicReference<>();
    private final AtomicReference<String> lastAuthorization = new AtomicReference<>();
    private final AtomicReference<String> lastAccept = new AtomicReference<>();
    private final AtomicReference<UUID> tokenOrganization = new AtomicReference<>();

    /** Lo que responde Cursos; cada test lo arma. */
    private final AtomicReference<Responder> courses = new AtomicReference<>();

    /** Lo que responde Cursos al roster, por endpoint; cada test lo arma. */
    private final AtomicReference<Responder> groupsResponder = new AtomicReference<>();
    private final AtomicReference<Responder> participantsResponder = new AtomicReference<>();
    private final AtomicInteger groupsCalls = new AtomicInteger();
    private final AtomicInteger participantCalls = new AtomicInteger();
    private final AtomicReference<String> rosterQuery = new AtomicReference<>();
    private final AtomicReference<String> rosterAuthorization = new AtomicReference<>();

    /** El reloj que vence la cache del roster; el test lo adelanta. */
    private final ManualClock clock = new ManualClock(Instant.parse("2026-11-13T12:00:00Z"));

    /** Retiene la respuesta lenta hasta que termina el test. */
    private final CountDownLatch release = new CountDownLatch(1);

    private final MeterRegistry registry = new SimpleMeterRegistry();
    private final List<HttpClient> httpClients = new ArrayList<>();

    private HttpServer server;
    private ExecutorService executor;
    private CircuitBreaker breaker;
    private G02Client port;

    /** Una respuesta de Cursos. */
    @FunctionalInterface
    interface Responder {
        void respond(HttpExchange exchange) throws IOException;
    }

    @BeforeEach
    void startFakeGateway() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        executor = Executors.newCachedThreadPool();
        server.setExecutor(executor);
        server.createContext(ServiceTokenClient.TOKEN_PATH, exchange -> respond(exchange, HttpStatus.OK,
                "{\"access_token\":\"token-1\",\"token_type\":\"Bearer\",\"expires_in\":300}"));
        server.createContext("/api/course/course-cohorts/" + COHORT + "/membership", exchange -> {
            coursesCalls.incrementAndGet();
            lastQuery.set(exchange.getRequestURI().getRawQuery());
            lastAuthorization.set(exchange.getRequestHeaders().getFirst(HttpHeaders.AUTHORIZATION));
            lastAccept.set(exchange.getRequestHeaders().getFirst(HttpHeaders.ACCEPT));
            courses.get().respond(exchange);
        });
        server.createContext(GROUPS_CONTEXT, exchange -> {
            groupsCalls.incrementAndGet();
            rosterAuthorization.set(exchange.getRequestHeaders().getFirst(HttpHeaders.AUTHORIZATION));
            groupsResponder.get().respond(exchange);
        });
        server.createContext(PARTICIPANTS_CONTEXT, exchange -> {
            participantCalls.incrementAndGet();
            rosterQuery.set(exchange.getRequestURI().getRawQuery());
            participantsResponder.get().respond(exchange);
        });
        server.start();

        final URI gateway = URI.create("http://127.0.0.1:" + server.getAddress().getPort());
        final CoursesClientProperties coursesProperties = new CoursesClientProperties(gateway,
                Duration.ofMillis(200), READ_TIMEOUT, Duration.ofSeconds(30));
        final ServiceTokenProperties tokenProperties = new ServiceTokenProperties(gateway,
                "theoretical-challenge-service", "secreto-de-prueba", Duration.ofMillis(200), READ_TIMEOUT,
                Duration.ofSeconds(30));

        final CoursesClientConfig coursesConfig = new CoursesClientConfig();
        final HttpClient coursesHttp = coursesConfig.coursesHttpClient(coursesProperties);
        final ServiceTokenClientConfig tokenConfig = new ServiceTokenClientConfig();
        final HttpClient tokenHttp = tokenConfig.serviceTokenHttpClient(tokenProperties);
        httpClients.add(coursesHttp);
        httpClients.add(tokenHttp);

        final ServiceTokenClient localTokenHarness = new ServiceTokenClient(tokenProperties,
                tokenConfig.serviceTokenRestClient(RestClient.builder(), tokenHttp, tokenProperties), Clock.systemUTC());
        final ServiceTokenProvider tokens = (audience, scopes, onBehalfOf, organizationId) -> {
            tokenOrganization.set(organizationId);
            return localTokenHarness.token(new ServiceTokenGrant(audience, scopes.iterator().next()));
        };
        breaker = coursesConfig.coursesCircuitBreaker(coursesProperties,
                new CoursesCircuitBreakerProperties(50, 20), registry);
        final CoursesCallGuard guard = new CoursesCallGuard(coursesProperties, breaker, tokens, registry);
        port = new G02Client(coursesConfig.coursesRestClient(RestClient.builder(), coursesHttp, coursesProperties,
                tokenProperties), guard,
                new CoursesMembershipProperties(MEMBERSHIP_PATH, "course-service", "course.enrollment.read"),
                new CoursesRosterProperties(PARTICIPANTS_PATH, GROUPS_PATH, Duration.ofSeconds(60)), clock);
    }

    @AfterEach
    void stopFakeGateway() {
        release.countDown();
        server.stop(0);
        executor.shutdownNow();
        httpClients.forEach(HttpClient::close);
    }

    @Test
    @DisplayName("HU23 escenario 1 (#4813): Cursos responde a tiempo que el alumno pertenece y se usa la respuesta")
    void timelyMembershipIsUsed() {
        courses.set(exchange -> respond(exchange, HttpStatus.OK, membership("\"STUDENT\"", true, false)));

        final Optional<CohortMembership> membership = port.membershipOf(TestOrganizations.PRIMARY, COHORT, USER);

        assertEquals(Optional.of(new CohortMembership(COHORT, CohortRole.STUDENT, true, false)), membership);
        assertEquals(0.0, failures(), "una respuesta a tiempo no es una falla");
    }

    @Test
    @DisplayName("HU23 #4809 / HU112: la consulta va al path de Cursos con user_id, organization_id, el token propio y Accept JSON")
    void requestFollowsTheCoursesContract() {
        courses.set(exchange -> respond(exchange, HttpStatus.OK, membership("\"STUDENT\"", true, false)));

        port.membershipOf(TestOrganizations.PRIMARY, COHORT, USER);

        // HU112: the shared provider partitions the token by organization and the query remains a comparison only.
        assertEquals("user_id=" + USER + "&organization_id=" + TestOrganizations.PRIMARY, lastQuery.get());
        assertEquals(TestOrganizations.PRIMARY, tokenOrganization.get());
        assertEquals("Bearer token-1", lastAuthorization.get());
        assertEquals("application/json", lastAccept.get());
    }

    @Test
    @DisplayName("HU23 escenario 1 (#4813): un profesor asignado pertenece con escritura")
    void professorMembershipKeepsItsPermissions() {
        courses.set(exchange -> respond(exchange, HttpStatus.OK, membership("\"PROFESSOR\"", true, true)));

        assertEquals(Optional.of(new CohortMembership(COHORT, CohortRole.PROFESSOR, true, true)),
                port.membershipOf(TestOrganizations.PRIMARY, COHORT, USER));
    }

    @Test
    @DisplayName("Dentro de un pedido HTTP la misma pregunta a Cursos se hace una vez; fuera de uno, cada vez")
    void theSameQuestionIsAskedOncePerRequest() {
        courses.set(exchange -> respond(exchange, HttpStatus.OK, membership("\"PROFESSOR\"", true, true)));

        port.membershipOf(TestOrganizations.PRIMARY, COHORT, USER);
        port.membershipOf(TestOrganizations.PRIMARY, COHORT, USER);
        assertEquals(2, coursesCalls.get(), "sin pedido HTTP no hay donde recordar la respuesta");

        coursesCalls.set(0);
        org.springframework.web.context.request.RequestContextHolder.setRequestAttributes(
                new org.springframework.web.context.request.ServletRequestAttributes(
                        new org.springframework.mock.web.MockHttpServletRequest()));
        try {
            port.membershipOf(TestOrganizations.PRIMARY, COHORT, USER);
            port.membershipOf(TestOrganizations.PRIMARY, COHORT, USER);
            assertEquals(1, coursesCalls.get());
            port.membershipOf(TestOrganizations.OTHER, COHORT, USER);
            assertEquals(2, coursesCalls.get(), "otra organizacion es otra pregunta");
        } finally {
            org.springframework.web.context.request.RequestContextHolder.resetRequestAttributes();
        }
    }

    @Test
    @DisplayName("Una falla de Cursos no se recuerda: la siguiente pregunta del mismo pedido vuelve a Cursos")
    void aFailureIsNotRemembered() {
        courses.set(exchange -> respond(exchange, HttpStatus.INTERNAL_SERVER_ERROR, "{}"));
        org.springframework.web.context.request.RequestContextHolder.setRequestAttributes(
                new org.springframework.web.context.request.ServletRequestAttributes(
                        new org.springframework.mock.web.MockHttpServletRequest()));
        try {
            assertThrows(CoursesUnavailableException.class, () -> port.membershipOf(TestOrganizations.PRIMARY, COHORT, USER));
            courses.set(exchange -> respond(exchange, HttpStatus.OK, membership("\"PROFESSOR\"", true, true)));
            assertTrue(port.membershipOf(TestOrganizations.PRIMARY, COHORT, USER).isPresent());
        } finally {
            org.springframework.web.context.request.RequestContextHolder.resetRequestAttributes();
        }
    }

    @Test
    @DisplayName("HU23 #4809: 200 con role en null es que no pertenece")
    void nullRoleIsNotAMember() {
        courses.set(exchange -> respond(exchange, HttpStatus.OK, membership("null", false, false)));

        assertTrue(port.membershipOf(TestOrganizations.PRIMARY, COHORT, USER).isEmpty());
    }

    @Test
    @DisplayName("HU23 #4809: un 404 (cohorte inexistente o inactiva) es un no, sin contar como falla de Cursos")
    void missingCohortIsNotAMemberNorAFailure() {
        courses.set(exchange -> respond(exchange, HttpStatus.NOT_FOUND, "{\"message\":\"Cohort not found\"}"));

        for (int i = 0; i < 25; i++) {
            assertTrue(port.membershipOf(TestOrganizations.PRIMARY, COHORT, USER).isEmpty());
        }

        assertEquals(0.0, failures());
        assertEquals(CircuitBreaker.State.CLOSED, breaker.getState());
    }

    @Test
    @DisplayName("#169: un 404 de Cursos es una cohorte que no existe o es de otra organizacion, sin contar como falla")
    void notFoundIsAMissingCohort() {
        courses.set(exchange -> respond(exchange, HttpStatus.NOT_FOUND, "{\"message\":\"Cohort not found\"}"));

        final CohortLookup lookup = port.lookup(TestOrganizations.PRIMARY, COHORT, USER);

        assertEquals(CohortLookup.missing(), lookup);
        assertFalse(lookup.found());
        assertTrue(lookup.membership().isEmpty());
        assertEquals(0.0, failures());
    }

    @Test
    @DisplayName("#169: 200 con role en null es una cohorte que existe, de la que el usuario no es miembro")
    void nullRoleIsAnOutsiderOfAnExistingCohort() {
        courses.set(exchange -> respond(exchange, HttpStatus.OK, membership("null", false, false)));

        final CohortLookup lookup = port.lookup(TestOrganizations.PRIMARY, COHORT, USER);

        assertEquals(CohortLookup.outsider(), lookup);
        assertTrue(lookup.found());
        assertTrue(lookup.membership().isEmpty());
    }

    @Test
    @DisplayName("#169: 200 con role es un miembro, con el mismo rol y permisos que devuelve membershipOf")
    void roleIsAMemberWithItsPermissions() {
        courses.set(exchange -> respond(exchange, HttpStatus.OK, membership("\"PROFESSOR\"", true, true)));
        final CohortMembership professor = new CohortMembership(COHORT, CohortRole.PROFESSOR, true, true);

        final CohortLookup lookup = port.lookup(TestOrganizations.PRIMARY, COHORT, USER);

        assertEquals(CohortLookup.member(professor), lookup);
        assertTrue(lookup.found());
        assertEquals(Optional.of(professor), lookup.membership());
        assertEquals(Optional.of(professor), port.membershipOf(TestOrganizations.PRIMARY, COHORT, USER));
    }

    @Test
    @DisplayName("#169: lookup y membershipOf del mismo pedido HTTP comparten una sola llamada a Cursos")
    void lookupAndMembershipShareTheRequestMemo() {
        courses.set(exchange -> respond(exchange, HttpStatus.OK, membership("\"PROFESSOR\"", true, true)));
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(new MockHttpServletRequest()));
        try {
            port.lookup(TestOrganizations.PRIMARY, COHORT, USER);
            port.membershipOf(TestOrganizations.PRIMARY, COHORT, USER);
            assertEquals(1, coursesCalls.get());
        } finally {
            RequestContextHolder.resetRequestAttributes();
        }
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {
        "{\"course_cohort_id\":\"00000000-0000-4000-8000-000000000000\",\"role\":\"STUDENT\",\"can_read\":true,\"can_write\":false}",
        "{\"course_cohort_id\":\"7d1f2a3b-4c5d-4e6f-8a9b-0c1d2e3f4a5b\",\"role\":\"STUDENT\",\"can_write\":false}",
        "{\"course_cohort_id\":\"7d1f2a3b-4c5d-4e6f-8a9b-0c1d2e3f4a5b\",\"role\":\"ADMIN\",\"can_read\":true,\"can_write\":true}",
        "{\"role\":\"STUDENT\",\"can_read\":true,\"can_write\":false}",
        "{\"course_cohort_id\":\"7d1f2a3b-4c5d-4e6f-8a9b-0c1d2e3f4a5b\",\"role\":\"STUDENT\",\"can_read\":null,\"can_write\":false}",
        "{\"course_cohort_id\":\"7d1f2a3b-4c5d-4e6f-8a9b-0c1d2e3f4a5b\",\"role\":\"STUDENT\",\"can_read\":true,\"can_write\":null}",
        "{\"course_cohort_id\":\"7d1f2a3b-4c5d-4e6f-8a9b-0c1d2e3f4a5b\",\"role\":null,\"can_read\":null,\"can_write\":null}",
        ""
    })
    @DisplayName("HU23-CA2 #4809: una respuesta que no se puede usar (otra cohorte, sin campos, permisos en null, rol desconocido, vacia) es 503")
    void unusableAnswerIsUnavailable(final String body) {
        courses.set(exchange -> respond(exchange, HttpStatus.OK, body));

        final CoursesUnavailableException ex = assertThrows(CoursesUnavailableException.class,
                () -> port.membershipOf(TestOrganizations.PRIMARY, COHORT, USER));

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, ex.getStatusCode());
        assertEquals(1.0, failures(CoursesFailureReason.INVALID_RESPONSE));
    }

    @Test
    @DisplayName("HU23-CA2 escenario 2 (#4809): si Cursos no responde a tiempo, el puerto termina en su tiempo limite con 503")
    void slowCoursesEndsWithinTheTimeout() {
        courses.set(exchange -> {
            try {
                release.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
            respond(exchange, HttpStatus.OK, membership("\"STUDENT\"", true, false));
        });
        final long start = System.nanoTime();

        assertThrows(CoursesUnavailableException.class, () -> port.membershipOf(TestOrganizations.PRIMARY, COHORT, USER));

        final Duration elapsed = Duration.ofNanos(System.nanoTime() - start);
        assertTrue(elapsed.compareTo(READ_TIMEOUT.plusMillis(700)) < 0, "tardo " + elapsed);
        assertEquals(1.0, failures(CoursesFailureReason.TIMEOUT));
    }

    @Test
    @DisplayName("HU23-CA2 #4809: un 403 de Cursos nunca autoriza: 503 por rejected")
    void forbiddenNeverAuthorizes() {
        courses.set(exchange -> respond(exchange, HttpStatus.FORBIDDEN, ""));

        assertThrows(CoursesUnavailableException.class, () -> port.membershipOf(TestOrganizations.PRIMARY, COHORT, USER));

        assertEquals(1.0, failures(CoursesFailureReason.REJECTED));
    }

    @Test
    @DisplayName("Etapa 1 audiencia: el roster trae los grupos y los alumnos de todas las paginas, sin los docentes")
    void rosterReadsGroupsAndStudentsAcrossPages() {
        groupsResponder.set(exchange -> respond(exchange, HttpStatus.OK,
                "[{\"id\":\"" + GROUP_A + "\",\"course_cohort_id\":\"" + COHORT + "\",\"name\":\"Grupo A\"}]"));
        participantsResponder.set(exchange -> respond(exchange, HttpStatus.OK,
                exchange.getRequestURI().getRawQuery().contains("page=0")
                        ? participantPage(0, 2, participant(STUDENT_A, "STUDENT", GROUP_A),
                                participant(TEACHER, "PROFESSOR", null))
                        : participantPage(1, 2, participant(STUDENT_B, "STUDENT", null))));

        final CohortRoster roster = port.rosterOf(TestOrganizations.PRIMARY, COHORT).orElseThrow();

        assertEquals(List.of(new CohortGroup(GROUP_A, "Grupo A")), roster.groups());
        assertTrue(roster.hasStudent(STUDENT_A));
        assertEquals(Set.of(GROUP_A), roster.groupIdsOf(STUDENT_A));
        assertTrue(roster.hasStudent(STUDENT_B));
        assertTrue(roster.groupIdsOf(STUDENT_B).isEmpty());
        assertFalse(roster.hasStudent(TEACHER), "un docente no entra en una audiencia");
        assertEquals(2, participantCalls.get(), "dos paginas y ni una mas");
        assertTrue(rosterQuery.get().contains("role=STUDENT"), rosterQuery.get());
        assertEquals("Bearer token-1", rosterAuthorization.get());
    }

    @Test
    @DisplayName("Etapa 1 audiencia: el roster se recuerda 60 s por cohorte y organizacion, y despues vuelve a Cursos")
    void rosterIsRememberedForItsTtl() {
        groupsResponder.set(exchange -> respond(exchange, HttpStatus.OK, "[]"));
        participantsResponder.set(exchange -> respond(exchange, HttpStatus.OK,
                participantPage(0, 1, participant(STUDENT_A, "STUDENT", null))));

        port.rosterOf(TestOrganizations.PRIMARY, COHORT);
        port.rosterOf(TestOrganizations.PRIMARY, COHORT);
        assertEquals(1, participantCalls.get(), "la segunda consulta sale de la cache");

        clock.advance(Duration.ofSeconds(59));
        port.rosterOf(TestOrganizations.PRIMARY, COHORT);
        assertEquals(1, participantCalls.get(), "a los 59 s todavia vale");

        clock.advance(Duration.ofSeconds(2));
        port.rosterOf(TestOrganizations.PRIMARY, COHORT);
        assertEquals(2, participantCalls.get(), "a los 61 s ya vencio");

        port.rosterOf(TestOrganizations.OTHER, COHORT);
        assertEquals(3, participantCalls.get(), "otra organizacion no comparte la cache");
    }

    @Test
    @DisplayName("Etapa 1 audiencia: una cohorte que Cursos no conoce da vacio y no se recuerda, sin contar como falla")
    void missingCohortIsEmptyAndNotRemembered() {
        groupsResponder.set(exchange -> respond(exchange, HttpStatus.NOT_FOUND, "{\"message\":\"Cohort not found\"}"));

        assertTrue(port.rosterOf(TestOrganizations.PRIMARY, COHORT).isEmpty());
        assertTrue(port.rosterOf(TestOrganizations.PRIMARY, COHORT).isEmpty());
        assertEquals(2, groupsCalls.get(), "una cohorte inexistente se vuelve a preguntar");
        assertEquals(0.0, failures());
    }

    @Test
    @DisplayName("Etapa 1 audiencia: un alumno sin user_id es una respuesta que no se puede usar: 503 por invalid_response")
    void studentWithoutUserIdIsUnavailable() {
        groupsResponder.set(exchange -> respond(exchange, HttpStatus.OK, "[]"));
        participantsResponder.set(exchange -> respond(exchange, HttpStatus.OK,
                participantPage(0, 1, "{\"role\":\"STUDENT\",\"groups\":[]}")));

        assertThrows(CoursesUnavailableException.class, () -> port.rosterOf(TestOrganizations.PRIMARY, COHORT));
        assertEquals(1.0, failures(CoursesFailureReason.INVALID_RESPONSE));
    }

    @Test
    @DisplayName("Etapa 1 audiencia: un grupo de otra cohorte no se usa: 503 por invalid_response")
    void groupOfAnotherCohortIsUnavailable() {
        groupsResponder.set(exchange -> respond(exchange, HttpStatus.OK,
                "[{\"id\":\"" + GROUP_A + "\",\"course_cohort_id\":\"" + TEACHER + "\",\"name\":\"Ajeno\"}]"));

        assertThrows(CoursesUnavailableException.class, () -> port.rosterOf(TestOrganizations.PRIMARY, COHORT));
        assertEquals(1.0, failures(CoursesFailureReason.INVALID_RESPONSE));
    }

    @Test
    @DisplayName("Etapa 1 audiencia: si Cursos falla al dar los grupos, el roster sale 503 y no supone nada")
    void groupsFailureIsUnavailable() {
        groupsResponder.set(exchange -> respond(exchange, HttpStatus.INTERNAL_SERVER_ERROR, "{}"));

        assertThrows(CoursesUnavailableException.class, () -> port.rosterOf(TestOrganizations.PRIMARY, COHORT));
    }

    /** Una pagina de participants con la paginacion de {@code CohortParticipantPageResponseDto}. */
    private static String participantPage(final int page, final int totalPages, final String... participants) {
        return "{\"content\":[" + String.join(",", participants) + "],\"page\":" + page
                + ",\"total_pages\":" + totalPages + "}";
    }

    /** Un participante de {@code CohortParticipantDto}, con un grupo o sin ninguno. */
    private static String participant(final UUID userId, final String role, final UUID group) {
        final String groups = group == null ? "[]"
                : "[{\"id\":\"" + group + "\",\"course_cohort_id\":\"" + COHORT + "\",\"name\":\"Grupo A\"}]";
        return "{\"user_id\":\"" + userId + "\",\"role\":\"" + role + "\",\"groups\":" + groups + "}";
    }

    /** Un reloj que avanza solo cuando el test lo dice, para vencer la cache. */
    private static final class ManualClock extends Clock {

        /** El instante actual. */
        private final AtomicReference<Instant> now;

        ManualClock(final Instant start) {
            this.now = new AtomicReference<>(start);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(final ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now.get();
        }

        void advance(final Duration by) {
            now.updateAndGet(current -> current.plus(by));
        }
    }

    /** La respuesta de Cursos con los nombres de {@code CohortMembershipResponseDto}. */
    private static String membership(final String role, final boolean canRead, final boolean canWrite) {
        return "{\"course_cohort_id\":\"" + COHORT + "\",\"cohort_status\":\"ACTIVE\",\"role\":" + role
                + ",\"can_read\":" + canRead + ",\"can_write\":" + canWrite + "}";
    }

    private double failures(final CoursesFailureReason reason) {
        return registry.get(CoursesCallGuard.FAILURES_METRIC)
                .tag(CoursesCallGuard.REASON_TAG, reason.tag())
                .counter()
                .count();
    }

    private double failures() {
        double total = 0;
        for (final CoursesFailureReason reason : CoursesFailureReason.values()) {
            total += failures(reason);
        }
        return total;
    }

    private static void respond(final HttpExchange exchange, final HttpStatus status, final String body)
            throws IOException {
        final byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set(HttpHeaders.CONTENT_TYPE, "application/json");
        exchange.sendResponseHeaders(status.value(), bytes.length == 0 ? -1 : bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }
}
