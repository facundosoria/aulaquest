package ar.edu.utn.frc.tup.p4.config;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.client.RestClient;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import static com.github.tomakehurst.wiremock.client.WireMock.absent;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;

class HttpClientConfigTest {

    @RegisterExtension
    static WireMockExtension gateway = WireMockExtension.newInstance()
            .options(wireMockConfig().dynamicPort()).build();

    private final HttpClientConfig config = new HttpClientConfig();

    @AfterEach
    void clearRequestContext() {
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    void gatewayRestClientPropagatesTheIncomingRequestId() {
        gateway.stubFor(get(urlEqualTo("/api/users/profile/u-1")).willReturn(okJson("{}")));
        RestClient client = config.gatewayRestClient(RestClient.builder(), gateway.baseUrl(), "2s", "2s");

        MockHttpServletRequest incomingRequest = new MockHttpServletRequest();
        incomingRequest.addHeader(IdentityHeaders.REQUEST_ID, "req-1");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(incomingRequest));

        client.get().uri("/api/users/profile/u-1").retrieve().toBodilessEntity();

        gateway.verify(1, getRequestedFor(urlEqualTo("/api/users/profile/u-1"))
                .withHeader(IdentityHeaders.REQUEST_ID, equalTo("req-1")));
    }

    @Test
    void withoutIncomingRequestDoesNotPropagateHeadersAndDoesNotFail() {
        gateway.stubFor(get(urlEqualTo("/api/users/profile/u-1")).willReturn(okJson("{}")));
        RestClient client = config.gatewayRestClient(RestClient.builder(), gateway.baseUrl(), "2s", "2s");

        client.get().uri("/api/users/profile/u-1").retrieve().toBodilessEntity();

        gateway.verify(1, getRequestedFor(urlEqualTo("/api/users/profile/u-1"))
                .withHeader(IdentityHeaders.REQUEST_ID, absent()));
    }

    @Test
    void incomingRequestWithoutHeadersDoesNotFail() {
        gateway.stubFor(get(urlEqualTo("/api/users/profile/u-1")).willReturn(okJson("{}")));
        RestClient client = config.gatewayRestClient(RestClient.builder(), gateway.baseUrl(), "2s", "2s");

        RequestContextHolder.setRequestAttributes(
                new ServletRequestAttributes(new MockHttpServletRequest()));

        client.get().uri("/api/users/profile/u-1").retrieve().toBodilessEntity();

        gateway.verify(1, getRequestedFor(urlEqualTo("/api/users/profile/u-1"))
                .withHeader(IdentityHeaders.REQUEST_ID, absent()));
    }

    @Test
    void plainSpringContextParsesDefaultSimpleAndIso8601Timeouts() {
        new ApplicationContextRunner()
                .withUserConfiguration(HttpClientConfig.class)
                .withBean(RestClient.Builder.class, RestClient::builder)
                .run(context -> assertThat(context).hasSingleBean(RestClient.class));

        new ApplicationContextRunner()
                .withUserConfiguration(HttpClientConfig.class)
                .withBean(RestClient.Builder.class, RestClient::builder)
                .withPropertyValues("spring.http.clients.connect-timeout=250ms",
                        "spring.http.clients.read-timeout=PT1S")
                .run(context -> assertThat(context).hasSingleBean(RestClient.class));
    }
}
