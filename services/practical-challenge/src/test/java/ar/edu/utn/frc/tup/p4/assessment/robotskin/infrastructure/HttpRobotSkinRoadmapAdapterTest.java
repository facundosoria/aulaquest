package ar.edu.utn.frc.tup.p4.assessment.robotskin.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.robotskin.application.RobotSkin;
import ar.edu.utn.frc.tup.p4.assessment.robotskin.application.RobotSkinNotOwnedException;
import ar.edu.utn.frc.tup.p4.assessment.robotskin.application.RobotSkinUnavailableException;
import ar.edu.utn.frc.tup.p4.assessment.robotskin.application.UnknownRobotSkinException;
import ar.edu.utn.frc.tup.p4.config.ServiceTokenClient;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import com.github.tomakehurst.wiremock.stubbing.Scenario;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.util.UUID;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.equalToJson;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.put;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.putRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The Roadmap adapter translates the peer answers and retries once after a rejected token. */
class HttpRobotSkinRoadmapAdapterTest {

    private static final String STUDENT = "student-1";
    private static final String PATH = "/api/roadmap/students/" + STUDENT + "/robot-skin";
    private static final String AUDIENCE = "roadmap-service";
    private static final String READ_SCOPE = "roadmap.robot-skins.read";
    private static final String WRITE_SCOPE = "roadmap.robot-skins.write";
    private static final UUID ORGANIZATION = UUID.fromString("00000000-0000-4000-8000-000000000002");

    @RegisterExtension
    static WireMockExtension wireMock = WireMockExtension.newInstance()
            .options(wireMockConfig().dynamicPort())
            .build();

    private final ServiceTokenClient tokens = mock(ServiceTokenClient.class);
    private HttpRobotSkinRoadmapAdapter adapter;

    @BeforeEach
    void setUp() {
        RobotSkinProperties properties = new RobotSkinProperties("/api/roadmap/students/{studentId}/robot-skin",
                AUDIENCE, READ_SCOPE, WRITE_SCOPE, "/api/market/students/{studentId}/robot-skins", "market-service",
                "market.robot-skins.read", Duration.ofSeconds(1), Duration.ofSeconds(2));
        adapter = new HttpRobotSkinRoadmapAdapter(RestClient.builder().baseUrl(wireMock.baseUrl()).build(),
                new RobotSkinServiceCaller(tokens), properties);
        when(tokens.token(AUDIENCE, READ_SCOPE, ORGANIZATION)).thenReturn("read-token");
        when(tokens.token(AUDIENCE, WRITE_SCOPE, ORGANIZATION)).thenReturn("write-token");
    }

    private void stubGet(int status, String body) {
        wireMock.stubFor(get(urlPathEqualTo(PATH)).willReturn(aResponse().withStatus(status)
                .withHeader("Content-Type", "application/json").withBody(body)));
    }

    private void stubPut(int status, String body) {
        wireMock.stubFor(put(urlPathEqualTo(PATH)).willReturn(aResponse().withStatus(status)
                .withHeader("Content-Type", "application/json").withBody(body)));
    }

    @Test
    void readsTheEquippedSkinWithTheServiceToken() {
        stubGet(200, "{\"data\":{\"skin_id\":\"ROBOT_SKIN_RED\",\"robot_variant\":\"B\"}}");

        assertThat(adapter.equipped(STUDENT, ORGANIZATION)).isEqualTo("ROBOT_SKIN_RED");
        wireMock.verify(getRequestedFor(urlPathEqualTo(PATH)).withHeader("Authorization", equalTo("Bearer read-token")));
    }

    @Test
    void equipsASkinSendingTheSnakeCaseBody() {
        stubPut(200, "{\"data\":{\"skin_id\":\"ROBOT_SKIN_GOLD\",\"robot_variant\":\"gold\"}}");

        adapter.equip(STUDENT, ORGANIZATION, RobotSkin.ROBOT_SKIN_GOLD);

        wireMock.verify(putRequestedFor(urlPathEqualTo(PATH))
                .withHeader("Authorization", equalTo("Bearer write-token"))
                .withRequestBody(equalToJson("{\"skin_id\":\"ROBOT_SKIN_GOLD\"}")));
    }

    @Test
    void anUnwrappedBodyIsAcceptedToo() {
        stubGet(200, "{\"skin_id\":\"ROBOT_SKIN_SILVER\"}");

        assertThat(adapter.equipped(STUDENT, ORGANIZATION)).isEqualTo("ROBOT_SKIN_SILVER");
    }

    @Test
    void theNotOwnedCodeMatchesInAnyCaseAndInTheSlugForm() {
        stubPut(403, "{\"type\":\"https://tpi.utn.frc/errors/robot-skin-not-owned\"}");
        assertThatThrownBy(() -> adapter.equip(STUDENT, ORGANIZATION, RobotSkin.ROBOT_SKIN_GOLD))
                .isInstanceOf(RobotSkinNotOwnedException.class);
        stubPut(403, "{\"error\":{\"code\":\"robot_skin_not_owned\"}}");
        assertThatThrownBy(() -> adapter.equip(STUDENT, ORGANIZATION, RobotSkin.ROBOT_SKIN_GOLD))
                .isInstanceOf(RobotSkinNotOwnedException.class);
    }

    @Test
    void aNotOwnedAnswerIsABusinessRefusal() {
        stubPut(403, "{\"error\":{\"code\":\"ROBOT_SKIN_NOT_OWNED\"}}");

        assertThatThrownBy(() -> adapter.equip(STUDENT, ORGANIZATION, RobotSkin.ROBOT_SKIN_GOLD))
                .isInstanceOf(RobotSkinNotOwnedException.class);
    }

    @Test
    void aForbiddenWithoutTheCodeIsAMissingScopeAndUnavailable() {
        stubPut(403, "{\"type\":\"https://tpi.utn.frc/errors/access-denied\"}");

        assertThatThrownBy(() -> adapter.equip(STUDENT, ORGANIZATION, RobotSkin.ROBOT_SKIN_GOLD))
                .isInstanceOf(RobotSkinUnavailableException.class);
    }

    @Test
    void aBadRequestWithTheUnknownCodeIsAnUnknownSkin() {
        stubPut(400, "{\"error\":{\"code\":\"ROBOT_SKIN_UNKNOWN\"}}");

        assertThatThrownBy(() -> adapter.equip(STUDENT, ORGANIZATION, RobotSkin.ROBOT_SKIN_RED))
                .isInstanceOf(UnknownRobotSkinException.class);
    }

    @Test
    void aServerErrorIsUnavailableForTheReadAndTheWrite() {
        stubGet(503, "{}");
        stubPut(500, "{}");

        assertThatThrownBy(() -> adapter.equipped(STUDENT, ORGANIZATION))
                .isInstanceOf(RobotSkinUnavailableException.class);
        assertThatThrownBy(() -> adapter.equip(STUDENT, ORGANIZATION, RobotSkin.ROBOT_SKIN_RED))
                .isInstanceOf(RobotSkinUnavailableException.class);
    }

    @Test
    void anEmptyAnswerIsUnavailable() {
        stubGet(200, "{}");

        assertThatThrownBy(() -> adapter.equipped(STUDENT, ORGANIZATION))
                .isInstanceOf(RobotSkinUnavailableException.class);
    }

    @Test
    void aRejectedTokenIsEvictedAndTheCallRepeatedOnce() {
        when(tokens.token(AUDIENCE, READ_SCOPE, ORGANIZATION)).thenReturn("stale", "fresh");
        wireMock.stubFor(get(urlPathEqualTo(PATH)).inScenario("token").whenScenarioStateIs(Scenario.STARTED)
                .willReturn(aResponse().withStatus(401)).willSetStateTo("refreshed"));
        wireMock.stubFor(get(urlPathEqualTo(PATH)).inScenario("token").whenScenarioStateIs("refreshed")
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody("{\"skin_id\":\"ROBOT_SKIN_SILVER\"}")));

        assertThat(adapter.equipped(STUDENT, ORGANIZATION)).isEqualTo("ROBOT_SKIN_SILVER");
        verify(tokens).invalidate(AUDIENCE, READ_SCOPE, ORGANIZATION);
        wireMock.verify(1, getRequestedFor(urlPathEqualTo(PATH)).withHeader("Authorization", equalTo("Bearer fresh")));
    }

    @Test
    void aSecondRejectionIsUnavailable() {
        stubGet(401, "{}");

        assertThatThrownBy(() -> adapter.equipped(STUDENT, ORGANIZATION))
                .isInstanceOf(RobotSkinUnavailableException.class);
    }
}
