package ar.edu.utn.frc.tup.p4.authoring.infrastructure;

import ar.edu.utn.frc.tup.p4.authoring.application.port.out.CourseAuthoringPolicyPort;
import ar.edu.utn.frc.tup.p4.authoring.domain.exception.AuthoringException;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.workspace.support.TestGitProviderConfiguration;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.http.client.HttpClientSettings;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.time.Duration;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Boots the real application context with the production Courses adapter and
 * proves the wiring, the strict contract, the finite timeout and the
 * no-redirect behaviour of the Gateway client.
 */
@SpringBootTest(properties = {
        "app.git.default-provider=local",
        "app.git.github.base-template-repository=https://git.test/org/base-template",
        "app.git.github.base-template-commit-sha=base-sha",
        "app.authoring.llm.dispatch-enabled=false",
        "app.client-secret=test-secret",
        "app.challenges.provisioning.sweeper-interval=PT1H",
        "app.attempts.provisioning.sweeper-interval=PT1H",
        "spring.http.clients.connect-timeout=500ms",
        "spring.http.clients.read-timeout=500ms"
})
@Import(TestGitProviderConfiguration.class)
class CourseAuthoringPolicyWiringTest {

    private static final String COHORT_ID = "01890ef0-7f90-4000-8000-000000000001";

    private static final String COHORT_PATH = "/api/course/course-cohorts/" + COHORT_ID;

    private static final String ORGANIZATION_ID = "00000000-0000-4000-8000-000000000002";

    @RegisterExtension
    static WireMockExtension gateway = WireMockExtension.newInstance()
            .options(wireMockConfig().dynamicPort()).build();

    @RegisterExtension
    static WireMockExtension redirectTarget = WireMockExtension.newInstance()
            .options(wireMockConfig().dynamicPort()).build();

    @Autowired
    private ApplicationContext context;

    @Autowired
    private CourseAuthoringPolicyPort policy;

    @Autowired
    private HttpClientSettings clientSettings;

    @DynamicPropertySource
    static void gatewayLocation(DynamicPropertyRegistry registry) {
        registry.add("app.gateway-url", gateway::baseUrl);
    }

    @BeforeEach
    void bindsTheCurrentPersonOrganization() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(IdentityHeaders.PRINCIPAL_TYPE, "user");
        request.addHeader(IdentityHeaders.ORGANIZATION_ID, ORGANIZATION_ID);
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    }

    @AfterEach
    void clearsTheCurrentRequest() {
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    void exactlyOneProductionAdapterIsWired() {
        assertThat(context.getBeansOfType(CourseAuthoringPolicyPort.class))
                .hasSize(1)
                .allSatisfy((name, bean) -> assertThat(bean)
                        .isInstanceOf(HttpCourseAuthoringPolicyAdapter.class));
    }

    @ParameterizedTest
    @CsvSource({
            "true, true, true",
            "true, false, false",
            "false, true, false",
            "false, false, false"
    })
    void theFourTruthCasesOfTheContractAreEnforced(boolean aiEnabled, boolean authoringEnabled, boolean allowed) {
        stubCohort(aiEnabled, authoringEnabled);

        if (allowed) {
            policy.requireAuthoringEnabled(COHORT_ID);
        } else {
            assertThatThrownBy(() -> policy.requireAuthoringEnabled(COHORT_ID))
                    .isInstanceOfSatisfying(AuthoringException.class, failure -> {
                        assertThat(failure.getStatus().value()).isEqualTo(503);
                        assertThat(failure.getCode())
                                .isEqualTo(PracticalErrorCode.PRACTICAL_AUTHORING_POLICY_UNAVAILABLE);
                        assertThat(failure.getMessage())
                                .isEqualTo("The course authoring policy cannot be confirmed");
                    });
        }
        gateway.verify(1, getRequestedFor(urlPathEqualTo(COHORT_PATH))
                .withHeader("Authorization", equalTo("Bearer test-service-token"))
                .withHeader(IdentityHeaders.USER_ID, com.github.tomakehurst.wiremock.client.WireMock.absent()));
    }

    @Test
    void aRedirectIsNeverFollowedToTheSameHost() {
        gateway.stubFor(get(urlPathEqualTo(COHORT_PATH)).willReturn(aResponse()
                .withStatus(302).withHeader("Location", gateway.baseUrl() + "/redirected")));
        gateway.stubFor(get(urlEqualTo("/redirected")).willReturn(okJson(
                "{\"id\":\"" + COHORT_ID + "\",\"ai_enabled\":true,\"authoring_enabled\":true}")));

        assertThatThrownBy(() -> policy.requireAuthoringEnabled(COHORT_ID))
                .isInstanceOf(AuthoringException.class);

        gateway.verify(1, getRequestedFor(urlPathEqualTo(COHORT_PATH)));
        gateway.verify(0, getRequestedFor(urlEqualTo("/redirected")));
    }

    @Test
    void aRedirectIsNeverFollowedToAnotherHost() {
        gateway.stubFor(get(urlPathEqualTo(COHORT_PATH)).willReturn(aResponse()
                .withStatus(302).withHeader("Location", redirectTarget.baseUrl() + "/leak")));
        redirectTarget.stubFor(get(urlEqualTo("/leak")).willReturn(okJson(
                "{\"id\":\"" + COHORT_ID + "\",\"ai_enabled\":true,\"authoring_enabled\":true}")));

        assertThatThrownBy(() -> policy.requireAuthoringEnabled(COHORT_ID))
                .isInstanceOf(AuthoringException.class);

        redirectTarget.verify(0, getRequestedFor(urlEqualTo("/leak")));
    }

    @Test
    void theGatewayClientKeepsFiniteConnectAndReadTimeouts() {
        assertThat(clientSettings.connectTimeout()).isNotNull().isLessThanOrEqualTo(Duration.ofSeconds(5));
        assertThat(clientSettings.readTimeout()).isNotNull().isLessThanOrEqualTo(Duration.ofSeconds(5));

        gateway.stubFor(get(urlPathEqualTo(COHORT_PATH)).willReturn(okJson(
                "{\"id\":\"" + COHORT_ID + "\",\"ai_enabled\":true,\"authoring_enabled\":true}")
                .withFixedDelay(2_000)));

        long start = System.nanoTime();
        assertThatThrownBy(() -> policy.requireAuthoringEnabled(COHORT_ID))
                .isInstanceOf(AuthoringException.class);
        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(2));
    }

    private void stubCohort(boolean aiEnabled, boolean authoringEnabled) {
        gateway.stubFor(get(urlPathEqualTo(COHORT_PATH)).willReturn(okJson(
                "{\"id\":\"" + COHORT_ID + "\",\"name\":\"cohort\","
                        + "\"ai_enabled\":" + aiEnabled + ",\"authoring_enabled\":" + authoringEnabled + "}")));
    }
}
