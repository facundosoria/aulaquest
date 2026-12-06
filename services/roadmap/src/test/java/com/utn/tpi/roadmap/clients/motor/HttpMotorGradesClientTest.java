package com.utn.tpi.roadmap.clients.motor;

import com.utn.tpi.roadmap.clients.ClientMode;
import com.utn.tpi.roadmap.clients.auth.TechnicalTokenProvider;
import com.utn.tpi.roadmap.clients.auth.TechnicalTokenTarget;
import com.utn.tpi.roadmap.clients.auth.TechnicalTokenUnavailableException;
import com.utn.tpi.roadmap.common.organization.OrganizationContext;
import com.utn.tpi.roadmap.support.BoundTestOrganization;
import com.utn.tpi.roadmap.support.TestOrganization;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.springframework.test.web.client.ExpectedCount.never;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.anything;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/** Cliente HTTP de las notas de una cohorte en el Motor (tpi-engine-challenge#525). */
@ExtendWith(BoundTestOrganization.class)
class HttpMotorGradesClientTest {

    private static final String BASE_URL = "http://gateway";

    private static final String GRADES_PATH = "/api/engine-challenge/courses/{courseId}/grades";

    /** Token opaco de prueba; no representa credenciales reales. */
    private static final String TOKEN = "technical-token";

    /** Audience ficticia, limitada al test. */
    private static final String AUDIENCE = "engine-challenge-test-audience";

    private static final String SCOPE = "grades.roster.read";

    private static final UUID COHORT = UUID.fromString("0b6a4f8e-1f2a-4b6c-9d3e-5f7a8b9c0d1e");

    private static final UUID CHALLENGE = UUID.fromString("3fa85f64-5717-4562-b3fc-2c963f66afa6");

    private static final UUID MANDATORY = UUID.fromString("8b1e2c4a-1234-4a1b-9c3d-abcdef123456");

    private static final UUID STUDENT = UUID.fromString("11111111-1111-1111-1111-111111111111");

    private static final UUID NO_SCORE = UUID.fromString("22222222-2222-2222-2222-222222222222");

    private static final String GRADES_URL = BASE_URL + "/api/engine-challenge/courses/" + COHORT
            + "/grades?organization_id=" + TestOrganization.ID;

    private MockRestServiceServer server;

    private AtomicReference<TechnicalTokenTarget> requestedTarget;

    private HttpMotorGradesClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        requestedTarget = new AtomicReference<>();
        TechnicalTokenProvider tokens = target -> {
            requestedTarget.set(target);
            return TOKEN;
        };
        client = new HttpMotorGradesClient(builder, motor(), new MotorGradesProperties(GRADES_PATH, SCOPE, Duration.ofSeconds(5)), tokens);
    }

    @Test
    @DisplayName("Pide las notas con el alcance en snake_case, el Bearer y el scope grades.roster.read")
    void postsTheScopeWithTheServiceToken() {
        server.expect(requestTo(GRADES_URL))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN))
                .andExpect(jsonPath("$.challenge_ids[0]").value(CHALLENGE.toString()))
                .andExpect(jsonPath("$.challenge_ids[1]").value(MANDATORY.toString()))
                .andExpect(jsonPath("$.mandatory_challenge_ids[0]").value(MANDATORY.toString()))
                .andExpect(jsonPath("$.student_ids").doesNotExist())
                .andExpect(jsonPath("$.organization_id").doesNotExist())
                .andRespond(withSuccess(gradesBody(), MediaType.APPLICATION_JSON));

        client.gradesOf(COHORT, List.of(CHALLENGE, MANDATORY), List.of(MANDATORY));

        assertThat(requestedTarget.get()).isEqualTo(new TechnicalTokenTarget(AUDIENCE, SCOPE));
        server.verify();
    }

    @Test
    @DisplayName("Mapea la nota por alumno; null queda null y pending_correction llega tal cual")
    void mapsTheGradeOfEachStudent() {
        server.expect(requestTo(GRADES_URL)).andRespond(withSuccess(gradesBody(), MediaType.APPLICATION_JSON));

        Map<UUID, MotorGrade> grades = client.gradesOf(COHORT, List.of(CHALLENGE), List.of());

        assertThat(grades).containsOnlyKeys(STUDENT, NO_SCORE);
        assertThat(grades.get(STUDENT).finalScore()).isEqualByComparingTo("87.50");
        assertThat(grades.get(STUDENT).pendingCorrection()).isEqualTo(1);
        assertThat(grades.get(NO_SCORE).finalScore()).isNull();
        assertThat(grades.get(NO_SCORE).pendingCorrection()).isZero();
    }

    @Test
    @DisplayName("Una respuesta sin content es una cohorte sin notas, no una falla")
    void emptyContentIsNoGrades() {
        server.expect(requestTo(GRADES_URL)).andRespond(withSuccess("""
                {"course_id":"%s","content":[],"total_elements":0}
                """.formatted(COHORT), MediaType.APPLICATION_JSON));

        assertThat(client.gradesOf(COHORT, List.of(CHALLENGE), List.of())).isEmpty();
    }

    @Test
    @DisplayName("403 (scope no habilitado) y 5xx son indisponibilidad, nunca 'sin notas'")
    void rejectionAndServerErrorAreUnavailability() {
        server.expect(requestTo(GRADES_URL)).andRespond(withStatus(HttpStatus.FORBIDDEN));
        assertThatExceptionOfType(MotorGradesUnavailableException.class)
                .isThrownBy(() -> client.gradesOf(COHORT, List.of(CHALLENGE), List.of()));

        server.reset();
        server.expect(requestTo(GRADES_URL)).andRespond(withServerError());
        assertThatExceptionOfType(MotorGradesUnavailableException.class)
                .isThrownBy(() -> client.gradesOf(COHORT, List.of(CHALLENGE), List.of()));
    }

    @Test
    @DisplayName("Sin token no llama al Motor")
    void missingTokenDoesNotCallTheMotor() {
        TechnicalTokenProvider failing = target -> {
            throw new TechnicalTokenUnavailableException("sin credenciales");
        };
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer silent = MockRestServiceServer.bindTo(builder).build();
        silent.expect(never(), anything());
        HttpMotorGradesClient withoutToken = new HttpMotorGradesClient(builder, motor(),
                new MotorGradesProperties(GRADES_PATH, SCOPE, Duration.ofSeconds(5)), failing);

        assertThatExceptionOfType(MotorGradesUnavailableException.class)
                .isThrownBy(() -> withoutToken.gradesOf(COHORT, List.of(CHALLENGE), List.of()));
        silent.verify();
    }

    @Test
    @DisplayName("Más desafíos de los que acepta el Motor: no parte la consulta, porque cambiaría el promedio")
    void tooManyChallengesIsUnavailableWithoutCalling() {
        server.expect(never(), anything());
        List<UUID> challenges = IntStream.range(0, MotorGradesClient.MAX_CHALLENGES + 1)
                .mapToObj(i -> UUID.randomUUID())
                .toList();

        assertThatExceptionOfType(MotorGradesUnavailableException.class)
                .isThrownBy(() -> client.gradesOf(COHORT, challenges, List.of()));
        server.verify();
    }

    @Test
    @DisplayName("notas manda la organización por query en cada request sin agregarla al body")
    void gradesFollowEachRequestOrganization() {
        UUID otherOrganization = UUID.randomUUID();
        server.expect(requestTo(BASE_URL + "/api/engine-challenge/courses/" + COHORT
                        + "/grades?organization_id=" + otherOrganization))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN))
                .andExpect(jsonPath("$.organization_id").doesNotExist())
                .andRespond(withSuccess(gradesBody(), MediaType.APPLICATION_JSON));
        server.expect(requestTo(GRADES_URL))
                .andRespond(withSuccess(gradesBody(), MediaType.APPLICATION_JSON));

        OrganizationContext.withOrganization(otherOrganization,
                () -> client.gradesOf(COHORT, List.of(CHALLENGE), List.of()));
        client.gradesOf(COHORT, List.of(CHALLENGE), List.of());

        server.verify();
    }

    @Test
    @DisplayName("sin organización las notas no consultan al Motor ni usan una organización por defecto")
    void gradesRequireOrganization() {
        CompletableFuture.runAsync(() -> {
            assertThat(OrganizationContext.current()).isEmpty();
            assertThatExceptionOfType(IllegalStateException.class)
                    .isThrownBy(() -> client.gradesOf(COHORT, List.of(CHALLENGE), List.of()));
        }).join();
        server.verify();
    }

    private static String gradesBody() {
        return """
                {"course_id":"%s","rule":"AVERAGE_MANDATORY","approval_threshold":60,
                 "content":[
                   {"student_id":"%s","final_score":87.50,"status":"APPROVED","pending_correction":1},
                   {"student_id":"%s","final_score":null,"status":"IN_PROGRESS","pending_correction":0}
                 ],
                 "total_elements":2}
                """.formatted(COHORT, STUDENT, NO_SCORE);
    }

    private static MotorCatalogProperties motor() {
        return new MotorCatalogProperties(BASE_URL, "/api/engine-challenge/challenges/{challengeId}",
                Duration.ofSeconds(2), AUDIENCE, "challenges.catalog.read", ClientMode.HTTP,
                "/api/engine-challenge/challenges", 100, 3);
    }
}
