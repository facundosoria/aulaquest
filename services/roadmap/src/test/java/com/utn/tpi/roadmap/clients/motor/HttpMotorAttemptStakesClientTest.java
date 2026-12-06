package com.utn.tpi.roadmap.clients.motor;

import com.utn.tpi.roadmap.clients.ClientMode;
import com.utn.tpi.roadmap.clients.auth.TechnicalTokenProvider;
import com.utn.tpi.roadmap.clients.auth.TechnicalTokenTarget;
import com.utn.tpi.roadmap.clients.auth.TechnicalTokenUnavailableException;
import com.utn.tpi.roadmap.clients.motor.MotorAttemptStakesClient.StakeQuery;
import com.utn.tpi.roadmap.common.organization.OrganizationContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/** Cliente HTTP de "¿el próximo intento arriesga una vida?" del Motor (#438, tpi-engine-challenge#538). */
class HttpMotorAttemptStakesClientTest {

    private static final String BASE_URL = "http://gateway";

    private static final String PATH = "/api/engine-challenge/courses/{courseId}/students/{studentId}/next-attempt-stakes";

    /** Token opaco de prueba; no representa credenciales reales. */
    private static final String TOKEN = "technical-token";

    /** Audience ficticia, limitada al test. */
    private static final String AUDIENCE = "engine-challenge-test-audience";

    private static final String SCOPE = "engine-challenge.attempt.stakes.read";

    private static final UUID COHORT = UUID.fromString("0b6a4f8e-1f2a-4b6c-9d3e-5f7a8b9c0d1e");

    private static final UUID ORGANIZATION = UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa");

    private static final UUID STUDENT = UUID.fromString("11111111-1111-1111-1111-111111111111");

    private static final UUID FIRST = UUID.fromString("3fa85f64-5717-4562-b3fc-2c963f66afa6");

    private static final UUID SECOND = UUID.fromString("8b1e2c4a-1234-4a1b-9c3d-abcdef123456");

    private static final UUID THIRD = UUID.fromString("22222222-2222-2222-2222-222222222222");

    private static final String URL = BASE_URL + "/api/engine-challenge/courses/" + COHORT + "/students/" + STUDENT
            + "/next-attempt-stakes?organization_id=" + ORGANIZATION;

    private MockRestServiceServer server;

    private AtomicReference<TechnicalTokenTarget> requestedTarget;

    private HttpMotorAttemptStakesClient client;

    /** Organization bound to the service request under test. */
    private OrganizationContext.Scope organizationScope;

    @BeforeEach
    void setUp() {
        organizationScope = OrganizationContext.open(ORGANIZATION);
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        requestedTarget = new AtomicReference<>();
        TechnicalTokenProvider tokens = target -> {
            requestedTarget.set(target);
            return TOKEN;
        };
        client = new HttpMotorAttemptStakesClient(builder, builder, motor(),
                new MotorAttemptStakesProperties(PATH, SCOPE, Duration.ofSeconds(2)), tokens);
    }

    @AfterEach
    void clearOrganization() {
        organizationScope.close();
    }

    @Test
    @DisplayName("sends organization_id and snake_case with the scoped token and preserves answer order")
    void lifeAtStake_should_mapTheAnswersInRequestOrder() {
        server.expect(requestTo(URL))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Authorization", "Bearer " + TOKEN))
                .andExpect(content().json("{\"challenges\":[{\"challenge_id\":\"" + FIRST + "\",\"allowed_retries\":2},"
                        + "{\"challenge_id\":\"" + SECOND + "\",\"allowed_retries\":null},"
                        + "{\"challenge_id\":\"" + THIRD + "\",\"allowed_retries\":0}]}", true))
                .andRespond(withSuccess("{\"data\":{\"challenges\":["
                        + entry(FIRST, "false") + "," + entry(SECOND, "true") + "," + entry(THIRD, "null") + "]}}",
                        MediaType.APPLICATION_JSON));

        List<Boolean> answers = client.lifeAtStake(COHORT, STUDENT, List.of(new StakeQuery(FIRST, 2),
                new StakeQuery(SECOND, null), new StakeQuery(THIRD, 0)));

        assertThat(answers).containsExactly(false, true, null);
        assertThat(requestedTarget.get()).isEqualTo(new TechnicalTokenTarget(AUDIENCE, SCOPE));
        server.verify();
    }

    @Test
    @DisplayName("the map batch sends organization_id with the same query")
    void lifeAtStakeInBatch_should_askTheSameQuestion() {
        server.expect(requestTo(URL))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withSuccess("{\"data\":{\"challenges\":[" + entry(FIRST, "false") + "]}}",
                        MediaType.APPLICATION_JSON));

        assertThat(client.lifeAtStakeInBatch(COHORT, STUDENT, List.of(new StakeQuery(FIRST, null))))
                .containsExactly(false);
        server.verify();
    }

    @Test
    @DisplayName("sin desafíos no llama al Motor")
    void lifeAtStake_should_notCallTheMotor_when_thereIsNothingToAsk() {
        assertThat(client.lifeAtStake(COHORT, STUDENT, List.of())).isEmpty();

        server.verify();
    }

    @Test
    @DisplayName("fails closed when organization context is missing before acquiring a service token")
    void lifeAtStake_should_failWithoutOrganizationContext() {
        organizationScope.close();

        assertThatThrownBy(() -> client.lifeAtStake(COHORT, STUDENT, List.of(new StakeQuery(FIRST, null))))
                .isInstanceOf(MotorAttemptStakesUnavailableException.class)
                .cause().cause().hasMessage("Organization context is required");
        assertThat(requestedTarget.get()).isNull();
        server.verify();
    }

    @Test
    @DisplayName("una respuesta con otra cantidad de desafíos no se usa")
    void lifeAtStake_should_fail_when_theAnswerHasAnotherSize() {
        server.expect(requestTo(URL))
                .andRespond(withSuccess("{\"data\":{\"challenges\":[" + entry(FIRST, "false") + "]}}",
                        MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> client.lifeAtStake(COHORT, STUDENT,
                List.of(new StakeQuery(FIRST, null), new StakeQuery(SECOND, null))))
                .isInstanceOf(MotorAttemptStakesUnavailableException.class);
    }

    @Test
    @DisplayName("una respuesta en otro orden no se usa: no habilita un nodo con la respuesta de otro")
    void lifeAtStake_should_fail_when_theAnswerIsInAnotherOrder() {
        server.expect(requestTo(URL))
                .andRespond(withSuccess("{\"data\":{\"challenges\":["
                        + entry(SECOND, "false") + "," + entry(FIRST, "true") + "]}}", MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> client.lifeAtStake(COHORT, STUDENT,
                List.of(new StakeQuery(FIRST, null), new StakeQuery(SECOND, null))))
                .isInstanceOf(MotorAttemptStakesUnavailableException.class);
    }

    @Test
    @DisplayName("un error del Motor se informa como indisponible")
    void lifeAtStake_should_fail_when_theMotorAnswersAnError() {
        server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));

        assertThatThrownBy(() -> client.lifeAtStake(COHORT, STUDENT, List.of(new StakeQuery(FIRST, null))))
                .isInstanceOf(MotorAttemptStakesUnavailableException.class);
    }

    @Test
    @DisplayName("un rechazo del Motor deja su status en el error: un 403 no se confunde con un 503")
    void lifeAtStake_should_keepTheStatus_when_theMotorRejects() {
        server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.FORBIDDEN)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body("{\"type\":\"about:blank\",\"status\":403,\"title\":\"Forbidden\"}"));

        assertThatThrownBy(() -> client.lifeAtStake(COHORT, STUDENT, List.of(new StakeQuery(FIRST, null))))
                .isInstanceOf(MotorAttemptStakesUnavailableException.class)
                .cause().hasMessageContaining("El Motor respondió 403");
    }

    @Test
    @DisplayName("sin token no llama al Motor")
    void lifeAtStake_should_fail_when_thereIsNoToken() {
        HttpMotorAttemptStakesClient noToken = new HttpMotorAttemptStakesClient(RestClient.builder(),
                RestClient.builder(), motor(),
                new MotorAttemptStakesProperties(PATH, SCOPE, Duration.ofSeconds(2)), target -> {
                    throw new TechnicalTokenUnavailableException("sin token");
                });

        assertThatThrownBy(() -> noToken.lifeAtStake(COHORT, STUDENT, List.of(new StakeQuery(FIRST, null))))
                .isInstanceOf(MotorAttemptStakesUnavailableException.class);
    }

    @Test
    @DisplayName("más de 100 desafíos no se piden: el Motor no los acepta")
    void lifeAtStake_should_fail_when_theBatchIsTooLarge() {
        List<StakeQuery> tooMany = new ArrayList<>(Arrays.asList(new StakeQuery[MotorAttemptStakesClient.MAX_CHALLENGES + 1]));
        tooMany.replaceAll(ignored -> new StakeQuery(UUID.randomUUID(), null));

        assertThatThrownBy(() -> client.lifeAtStake(COHORT, STUDENT, tooMany))
                .isInstanceOf(MotorAttemptStakesUnavailableException.class);
        server.verify();
    }

    private static String entry(UUID challengeId, String lifeAtStake) {
        return "{\"challenge_id\":\"" + challengeId + "\",\"life_at_stake\":" + lifeAtStake
                + ",\"attempt_number\":2,\"effective_retries\":2}";
    }

    private static MotorCatalogProperties motor() {
        return new MotorCatalogProperties(BASE_URL, "/api/engine-challenge/challenges/{challengeId}",
                Duration.ofSeconds(2), AUDIENCE, "challenges.catalog.read", ClientMode.HTTP,
                "/api/engine-challenge/challenges", 100, 100);
    }
}
