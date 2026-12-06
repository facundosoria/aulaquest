package ar.edu.utn.frc.tup.p4.assessment.robotskin.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.robotskin.application.RobotSkinUnavailableException;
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
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The Market adapter lists the owned skins and never reads a failure as "owns nothing". */
class HttpRobotSkinMarketAdapterTest {

    private static final String STUDENT = "student-1";
    private static final String PATH = "/api/market/students/" + STUDENT + "/robot-skins";
    private static final String AUDIENCE = "market-service";
    private static final String SCOPE = "market.robot-skins.read";
    private static final UUID ORGANIZATION = UUID.fromString("00000000-0000-4000-8000-000000000002");

    @RegisterExtension
    static WireMockExtension wireMock = WireMockExtension.newInstance()
            .options(wireMockConfig().dynamicPort())
            .build();

    private final ServiceTokenClient tokens = mock(ServiceTokenClient.class);
    private HttpRobotSkinMarketAdapter adapter;

    @BeforeEach
    void setUp() {
        RobotSkinProperties properties = new RobotSkinProperties("/api/roadmap/students/{studentId}/robot-skin",
                "roadmap-service", "roadmap.robot-skins.read", "roadmap.robot-skins.write",
                "/api/market/students/{studentId}/robot-skins", AUDIENCE, SCOPE, Duration.ofSeconds(1),
                Duration.ofSeconds(2));
        adapter = new HttpRobotSkinMarketAdapter(RestClient.builder().baseUrl(wireMock.baseUrl()).build(),
                new RobotSkinServiceCaller(tokens), properties);
        when(tokens.token(AUDIENCE, SCOPE, ORGANIZATION)).thenReturn("token-1");
    }

    private void stub(int status, String body) {
        wireMock.stubFor(get(urlPathEqualTo(PATH)).willReturn(aResponse().withStatus(status)
                .withHeader("Content-Type", "application/json").withBody(body)));
    }

    @Test
    void listsTheOwnedSkinsWithTheServiceToken() {
        stub(200, "{\"owned\":[\"ROBOT_SKIN_RED\",\"ROBOT_SKIN_GOLD\"]}");

        assertThat(adapter.owned(STUDENT, ORGANIZATION)).containsExactly("ROBOT_SKIN_RED", "ROBOT_SKIN_GOLD");
        wireMock.verify(getRequestedFor(urlPathEqualTo(PATH)).withHeader("Authorization", equalTo("Bearer token-1")));
    }

    @Test
    void anEmptyListIsAValidAnswer() {
        stub(200, "{\"owned\":[]}");

        assertThat(adapter.owned(STUDENT, ORGANIZATION)).isEmpty();
    }

    @Test
    void aServerErrorAForbiddenAndABodyWithoutTheListAreUnavailable() {
        stub(500, "{}");
        assertThatThrownBy(() -> adapter.owned(STUDENT, ORGANIZATION))
                .isInstanceOf(RobotSkinUnavailableException.class);
        stub(403, "{}");
        assertThatThrownBy(() -> adapter.owned(STUDENT, ORGANIZATION))
                .isInstanceOf(RobotSkinUnavailableException.class);
        stub(200, "{}");
        assertThatThrownBy(() -> adapter.owned(STUDENT, ORGANIZATION))
                .isInstanceOf(RobotSkinUnavailableException.class);
    }

    @Test
    void aRejectedTokenIsEvictedAndTheCallRepeatedOnce() {
        when(tokens.token(AUDIENCE, SCOPE, ORGANIZATION)).thenReturn("stale", "fresh");
        wireMock.stubFor(get(urlPathEqualTo(PATH)).inScenario("token").whenScenarioStateIs(Scenario.STARTED)
                .willReturn(aResponse().withStatus(401)).willSetStateTo("refreshed"));
        wireMock.stubFor(get(urlPathEqualTo(PATH)).inScenario("token").whenScenarioStateIs("refreshed")
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody("{\"owned\":[\"ROBOT_SKIN_RED\"]}")));

        assertThat(adapter.owned(STUDENT, ORGANIZATION)).containsExactly("ROBOT_SKIN_RED");
        verify(tokens).invalidate(AUDIENCE, SCOPE, ORGANIZATION);
    }
}
