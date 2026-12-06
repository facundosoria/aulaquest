package ar.edu.utn.frc.tup.p4.shared.integration.courses;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.platform.config.GatewayServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.shared.domain.model.StreakSettings;
import ar.edu.utn.frc.tup.p4.shared.domain.model.StreakSettings.DayRule;
import ar.edu.utn.frc.tup.p4.shared.error.CourseServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.client.GatewayCourseStreakSettingsClient;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.queryParam;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.io.IOException;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

/** Contract tests for reading streak settings through the Gateway. */
class GatewayCourseStreakSettingsClientTest {

    private static final String GATEWAY = "http://gateway.test";
    private static final String TOKEN_PATH = "/api/users/public/auth/token";
    private static final String SETTINGS_PATH = "/api/course/course-cohorts/{courseCohortId}/streak-settings";
    private static final String SERVICE_ID = "courses-service";
    private static final String SCOPE = "course.cohorts.read";
    private static final UUID COHORT_ID = UUID.fromString("2f8c6f1e-3f5b-4c1d-9f2a-1c3d4e5f6a7b");
    private static final UUID ORGANIZATION_ID = TestOrganizations.TEST_ORGANIZATION;
    private static final String URL = GATEWAY + "/api/course/course-cohorts/" + COHORT_ID
            + "/streak-settings?organization_id=" + ORGANIZATION_ID;
    private static final String SETTINGS = """
            {"timezone":"America/Argentina/Cordoba",
             "daily_goal":{"enabled":true,"target_challenges":3,"bonus_xp":50,"bonus_coins":100},
             "daily_streak":{"enabled":true,"day_rule":"DAILY_GOAL","min_days":3,"bonus_xp":20,
               "bonus_coins":40,"boost_every_days":10,"boost_step_percent":5,"boost_max_percent":30},
             "challenge_streak":{"enabled":false,"min_challenges":3,"bonus_xp":5,"bonus_coins":10,
               "boost_every_challenges":5,"boost_step_percent":1,"boost_max_percent":20}}
            """;

    private MockRestServiceServer server;
    private RestClient http;
    private GatewayServiceTokenProvider tokens;
    private GatewayCourseStreakSettingsClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl(GATEWAY);
        server = MockRestServiceServer.bindTo(builder).build();
        http = builder.build();
        tokens = new GatewayServiceTokenProvider(
                http, "engine-challenge-service", "fixture-secret", TOKEN_PATH, Duration.ofSeconds(5));
        client = new GatewayCourseStreakSettingsClient(http, tokens, SETTINGS_PATH, SERVICE_ID, SCOPE);
    }

    @Test
    void fetchesTheCohortSettingsWithAScopedBearerTokenAndTheOrganization() {
        expectToken();
        server.expect(requestTo(URL))
                .andExpect(method(HttpMethod.GET))
                .andExpect(queryParam("organization_id", ORGANIZATION_ID.toString()))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer fixture-token"))
                .andRespond(withSuccess(SETTINGS, MediaType.APPLICATION_JSON));

        StreakSettings settings = client.fetch(COHORT_ID, ORGANIZATION_ID);

        assertThat(settings.dailyGoal().bonusCoins()).isEqualTo(100);
        assertThat(settings.dailyStreak().dayRule()).isEqualTo(DayRule.DAILY_GOAL);
        assertThat(settings.challengeStreak().enabled()).isFalse();
        server.verify();
    }

    @Test
    void mapsInvalidPayloadToCourseServiceUnavailable() {
        expectToken();
        server.expect(requestTo(URL))
                .andRespond(withSuccess(SETTINGS.replace("\"min_days\":3", "\"min_days\":0"),
                        MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> client.fetch(COHORT_ID, ORGANIZATION_ID))
                .isInstanceOf(CourseServiceUnavailableException.class);
        server.verify();
    }

    @Test
    void mapsTokenFailureToCourseServiceUnavailable() {
        server.expect(requestTo(GATEWAY + TOKEN_PATH)).andRespond(withStatus(HttpStatus.FORBIDDEN));

        assertThatThrownBy(() -> client.fetch(COHORT_ID, ORGANIZATION_ID))
                .isInstanceOf(CourseServiceUnavailableException.class);
        server.verify();
    }

    @Test
    void mapsNotFoundAndServerErrorsToCourseServiceUnavailable() {
        expectToken();
        server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.NOT_FOUND));
        server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));

        assertThatThrownBy(() -> client.fetch(COHORT_ID, ORGANIZATION_ID))
                .isInstanceOf(CourseServiceUnavailableException.class);
        assertThatThrownBy(() -> client.fetch(COHORT_ID, ORGANIZATION_ID))
                .isInstanceOf(CourseServiceUnavailableException.class);
        server.verify();
    }

    @Test
    void mapsNetworkFailureToCourseServiceUnavailable() {
        expectToken();
        server.expect(requestTo(URL)).andRespond(withException(new IOException("connection reset")));

        assertThatThrownBy(() -> client.fetch(COHORT_ID, ORGANIZATION_ID))
                .isInstanceOf(CourseServiceUnavailableException.class);
        server.verify();
    }

    @Test
    void mapsNullResponseToCourseServiceUnavailable() {
        expectToken();
        server.expect(requestTo(URL)).andRespond(withSuccess("null", MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> client.fetch(COHORT_ID, ORGANIZATION_ID))
                .isInstanceOf(CourseServiceUnavailableException.class);
        server.verify();
    }

    @Test
    void failsClosedWhenTheRouteIsMissing() {
        client = new GatewayCourseStreakSettingsClient(http, tokens, "", SERVICE_ID, SCOPE);

        assertThatThrownBy(() -> client.fetch(COHORT_ID, ORGANIZATION_ID))
                .isInstanceOf(CourseServiceUnavailableException.class);
        server.verify();
    }

    @Test
    void failsClosedWhenTheOrganizationIsMissing() {
        assertThatThrownBy(() -> client.fetch(COHORT_ID, null))
                .isInstanceOf(CourseServiceUnavailableException.class);
        server.verify();
    }

    @Test
    void failsClosedWhenTheAudienceIsMissing() {
        client = new GatewayCourseStreakSettingsClient(http, tokens, SETTINGS_PATH, "", SCOPE);

        assertThatThrownBy(() -> client.fetch(COHORT_ID, ORGANIZATION_ID))
                .isInstanceOf(CourseServiceUnavailableException.class);
        server.verify();
    }

    private void expectToken() {
        server.expect(requestTo(GATEWAY + TOKEN_PATH))
                .andExpect(method(HttpMethod.POST))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(content().json("""
                        {"client_id":"engine-challenge-service","client_secret":"fixture-secret",
                         "grant_type":"client_credentials","audience":"courses-service",
                         "scope":"course.cohorts.read"}
                        """))
                .andRespond(withSuccess("{\"access_token\":\"fixture-token\",\"expires_in\":120}",
                        MediaType.APPLICATION_JSON));
    }
}
