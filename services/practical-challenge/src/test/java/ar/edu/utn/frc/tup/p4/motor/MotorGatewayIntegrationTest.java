package ar.edu.utn.frc.tup.p4.motor;

import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.config.HttpClientConfig;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.config.ServiceClientProperties;
import ar.edu.utn.frc.tup.p4.config.ServiceTokenClient;
import ar.edu.utn.frc.tup.p4.enums.Difficulty;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.client.RestClient;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.UUID;

import static com.github.tomakehurst.wiremock.client.WireMock.absent;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;

/** Exercises production profile defaults and the actual Gateway HTTP boundary. */
class MotorGatewayIntegrationTest {

    private static final UUID ORGANIZATION_ID = UUID.fromString("00000000-0000-4000-8000-0000000000a1");

    private static final String CONTEXT_PATH =
            "/api/engine-challenge/challenges/challenge-1/practical-authoring-context";

    @RegisterExtension
    static WireMockExtension gateway = WireMockExtension.newInstance()
            .options(wireMockConfig().dynamicPort()).build();

    @AfterEach
    void clearRequestContext() {
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    void productionUsesTheGatewayForBothAuthoringPathsWithoutAMotorUrlOverride() {
        gateway.stubFor(get(urlPathEqualTo(CONTEXT_PATH)).willReturn(okJson(
                "{\"author_id\":\"teacher-1\",\"type\":\"PRACTICAL\","
                        + "\"title\":\"Add two numbers\",\"difficulty\":\"BASIC\"}")));
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(IdentityHeaders.REQUEST_ID, "authoring-request-1");
        request.addHeader(IdentityHeaders.USER_ID, "teacher-1");
        request.addHeader("Authorization", "Bearer user-token-not-to-forward");
        request.addHeader("Cookie", "fu_at=user-cookie-not-to-forward");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));

        application("prod").withPropertyValues("app.motor.base-url=http://peer.invalid").run(context -> {
            assertThat(context).hasSingleBean(HttpMotorAuthoringContextClient.class);
            assertThat(context).doesNotHaveBean(NoopMotorAuthoringContext.class);
            assertThat(context.getBean(MotorAuthoringContextPort.class).fetch("challenge-1", ORGANIZATION_ID))
                    .hasValueSatisfying(value -> assertThat(value.getAuthorId()).isEqualTo("teacher-1"));
            context.getBean(MotorAuthoringVerificationPort.class)
                    .verify("challenge-1", ORGANIZATION_ID, "Add two numbers", Difficulty.BASIC);
        });

        gateway.verify(2, getRequestedFor(urlPathEqualTo(CONTEXT_PATH))
                .withQueryParam("organization_id", equalTo(ORGANIZATION_ID.toString()))
                .withHeader("Authorization", equalTo("Bearer motor-service-token"))
                .withHeader(IdentityHeaders.REQUEST_ID, equalTo("authoring-request-1"))
                .withHeader(IdentityHeaders.PRINCIPAL_TYPE, absent())
                .withHeader(IdentityHeaders.SERVICE_ID, absent())
                .withHeader(IdentityHeaders.SERVICE_SCOPES, absent())
                .withHeader(IdentityHeaders.USER_ID, absent())
                .withHeader("Cookie", absent()));
    }

    @Test
    void productionHttpReadsHaveAShortTimeout() {
        gateway.stubFor(get(urlPathEqualTo(CONTEXT_PATH))
                .willReturn(okJson("{\"title\":\"Late context\"}").withFixedDelay(4000)));

        application("prod").run(context ->
                assertThat(context.getBean(MotorAuthoringContextPort.class).fetch("challenge-1", ORGANIZATION_ID)).isEmpty());
    }

    @Test
    void localDevelopmentKeepsTheNoopDefault() {
        application("dev").run(context -> {
            assertThat(context).hasSingleBean(NoopMotorAuthoringContext.class);
            assertThat(context).doesNotHaveBean(HttpMotorAuthoringContextClient.class);
        });
        assertThat(gateway.getAllServeEvents()).isEmpty();
    }

    @Test
    void anExplicitNoopOverrideRemainsAvailableInProduction() {
        application("prod").withPropertyValues("app.motor.verification.mode=noop").run(context -> {
            assertThat(context).hasSingleBean(NoopMotorAuthoringContext.class);
            assertThat(context).doesNotHaveBean(HttpMotorAuthoringContextClient.class);
        });
        assertThat(gateway.getAllServeEvents()).isEmpty();
    }

    private WebApplicationContextRunner application(String profile) {
        return new WebApplicationContextRunner()
                .withInitializer(new ConfigDataApplicationContextInitializer())
                .withPropertyValues("spring.profiles.active=" + profile,
                        "app.gateway-url=" + gateway.baseUrl())
                .withBean(RestClient.Builder.class, RestClient::builder)
                .withBean(ServiceClientProperties.class, () ->
                        new ServiceClientProperties(gateway.baseUrl(), "practical-challenge-service", "test-secret"))
                .withUserConfiguration(HttpClientConfig.class, MotorHttpConfiguration.class,
                        ServiceTokenClient.class, HttpMotorAuthoringContextClient.class,
                        HttpMotorAuthoringVerifier.class, NoopMotorAuthoringContext.class,
                        NoopMotorAuthoringVerifier.class)
                .withBean(ServiceTokenProvider.class,
                        () -> (audience, scopes, onBehalfOf, organizationId) -> "motor-service-token");
    }
}
