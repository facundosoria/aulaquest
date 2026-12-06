package ar.edu.utn.frc.tup.p4.reporting.configs.t02;

import ar.edu.utn.frc.tup.p4.common.integration.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.configs.GatewayAuthenticationFilter;
import com.github.tomakehurst.wiremock.WireMockServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.web.client.RestClient;

import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Tests of the RestClient to course-service (T02) against a WireMock Gateway: base
 * path /api/course, the service token of the membership scope and X-Request-Id.
 */
@Tag("unit")
@DisplayName("T02RestClientFactory")
class T02RestClientFactoryTest {

    private static final String AUDIENCE = "course-service";
    private static final String SCOPE = "course.teaching-membership.read";
    private static final String PATH = "/course-cohorts/c-1/teaching-memberships/u-1";
    private static final String URL = "/api/course" + PATH;

    private WireMockServer gateway;
    private ServiceTokenProvider tokenProvider;
    private T02ClientProperties properties;

    @BeforeEach
    void setUp() {
        gateway = new WireMockServer(options().dynamicPort());
        gateway.start();
        tokenProvider = mock(ServiceTokenProvider.class);
        when(tokenProvider.tokenFor(AUDIENCE, SCOPE)).thenReturn("tok-1");
        properties = new T02ClientProperties();
        properties.setRetryBackoffMs(0);
        MDC.clear();
    }

    @AfterEach
    void tearDown() {
        gateway.stop();
        MDC.clear();
    }

    private RestClient newClient() {
        return T02RestClientFactory.create(RestClient.builder(), gateway.baseUrl() + "/", properties, tokenProvider);
    }

    @Test
    @DisplayName("A read goes under the base path with the service token and the incoming X-Request-Id")
    void get_withIncomingRequestId_sendsTokenAndRequestIdUnderBasePath() {
        // GIVEN
        gateway.stubFor(get(urlEqualTo(URL)).willReturn(okJson("{}")));
        MDC.put(GatewayAuthenticationFilter.MDC_REQUEST_ID, "req-123");

        // WHEN
        String body = newClient().get().uri(PATH).retrieve().body(String.class);

        // THEN
        assertEquals("{}", body);
        gateway.verify(getRequestedFor(urlEqualTo(URL))
                .withHeader("Authorization", equalTo("Bearer tok-1"))
                .withHeader(GatewayAuthenticationFilter.HEADER_REQUEST_ID, equalTo("req-123")));
    }

    @Test
    @DisplayName("A base path with a trailing slash does not produce a double slash")
    void create_basePathWithTrailingSlash_joinsWithoutDoubleSlash() {
        // GIVEN
        properties.setBasePath("/api/course/");
        gateway.stubFor(get(urlEqualTo(URL)).willReturn(okJson("{}")));

        // WHEN
        String body = newClient().get().uri(PATH).retrieve().body(String.class);

        // THEN
        assertEquals("{}", body);
    }

    @Test
    @DisplayName("The token is requested for the configured audience and scope")
    void get_customAudienceAndScope_requestsTheTokenForThem() {
        // GIVEN
        properties.setAudience("other-service");
        properties.setMembershipScope("other.scope");
        when(tokenProvider.tokenFor("other-service", "other.scope")).thenReturn("tok-2");
        gateway.stubFor(get(urlEqualTo(URL)).willReturn(okJson("{}")));

        // WHEN
        newClient().get().uri(PATH).retrieve().body(String.class);

        // THEN
        verify(tokenProvider).tokenFor("other-service", "other.scope");
        gateway.verify(getRequestedFor(urlEqualTo(URL)).withHeader("Authorization", equalTo("Bearer tok-2")));
    }
}
