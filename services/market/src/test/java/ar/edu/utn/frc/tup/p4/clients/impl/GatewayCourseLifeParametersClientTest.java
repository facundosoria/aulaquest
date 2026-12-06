package ar.edu.utn.frc.tup.p4.clients.impl;

import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.support.TokenStubs;
import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.configs.CourseClientProperties;
import ar.edu.utn.frc.tup.p4.configs.ServiceTokenConfig;
import ar.edu.utn.frc.tup.p4.configs.ServiceTokenProperties;
import ar.edu.utn.frc.tup.p4.exceptions.CourseServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.client.RestClient;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Exercises the real Courses parameter wire contract through an HTTP Gateway fixture. */
class GatewayCourseLifeParametersClientTest {

    private static final String COURSE_ID = "0776184b-80eb-4727-b626-ad50de2c057b";
    private static final String SCOPE = ServiceTokenConfig.COURSE_PARAMETERS_SCOPE;
    private static final String AUDIENCE = ServiceTokenProperties.DEFAULT_COURSE_AUDIENCE;
    private final ServiceTokenProvider tokens = mock(ServiceTokenProvider.class);
    private final AtomicReference<String> requestedUri = new AtomicReference<>();
    private final AtomicReference<String> authorization = new AtomicReference<>();
    private final AtomicInteger requests = new AtomicInteger();
    private HttpServer server;
    private String body;
    private int status = 200;
    private long delayMillis;

    @BeforeEach
    void startServer() throws IOException {
        body = response("{\"initial_lives\":3,\"max_lives\":5}");
        when(TokenStubs.token(tokens, AUDIENCE, SCOPE)).thenReturn("parameter-token");
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/", exchange -> {
            requests.incrementAndGet();
            requestedUri.set(exchange.getRequestURI().toString());
            authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
            try {
                Thread.sleep(delayMillis);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.getResponseHeaders().set("Location", "/must-not-follow");
            exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
            try (var output = exchange.getResponseBody()) {
                output.write(bytes);
            }
        });
        server.start();
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    void readsTheCohortOverrideWithTheParameterToken() {
        assertThat(client(1000).getMaxLives(COURSE_ID)).isEqualTo(5);
        assertThat(requestedUri.get()).isEqualTo("/api/course/course-cohorts/" + COURSE_ID
                + "/parameters/PAR-12");
        assertThat(authorization.get()).isEqualTo("Bearer parameter-token");
    }

    @Test
    void readsTheCohortInTheCallerOrganization() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString());
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));

        assertThat(client(1000).getMaxLives(COURSE_ID)).isEqualTo(5);
        assertThat(requestedUri.get()).isEqualTo("/api/course/course-cohorts/" + COURSE_ID
                + "/parameters/PAR-12?organization_id=" + TestOrganizations.ORG_A);
    }

    @Test
    void readsTheEffectiveValueInsteadOfTheGlobalDefaultAndDoesNotCacheIt() {
        var client = client(1000);
        body = response("{\"initial_lives\":1,\"max_lives\":7}");
        assertThat(client.getMaxLives(COURSE_ID)).isEqualTo(7);
        body = response("{\"initial_lives\":0,\"max_lives\":0}");
        assertThat(client.getMaxLives(COURSE_ID)).isZero();
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "null", "[]", "{}", "not-json",
            "{\"key\":\"PAR-11\",\"course_cohort_id\":\"0776184b-80eb-4727-b626-ad50de2c057b\"}",
            "{\"key\":\"PAR-12\",\"course_cohort_id\":\"another-cohort\"}"})
    void rejectsMissingInvalidOrUnrelatedResponses(String invalidBody) {
        body = invalidBody;
        assertUnavailable();
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "null", "{\"initial_lives\":3}",
            "{\"initial_lives\":3,\"max_lives\":2}", "{\"initial_lives\":0,\"max_lives\":-1}",
            "{\"initial_lives\":0,\"max_lives\":2.5}", "{\"initial_lives\":0,\"max_lives\":2147483648}",
            "{\"initial_lives\":0,\"max_lives\":\"5\"}", "{\"initial_lives\":null,\"max_lives\":5}"})
    void rejectsInvalidLifeParameters(String value) {
        body = response(value);
        assertUnavailable();
    }

    @ParameterizedTest
    @ValueSource(ints = {204, 302, 401, 403, 404, 500, 503})
    void rejectsNonSuccessfulResponsesWithoutFollowingRedirects(int httpStatus) {
        status = httpStatus;
        if (status == 204) body = "";
        assertUnavailable();
        assertThat(requests.get()).isEqualTo(1);
    }

    @Test
    void boundsTheReadWhenCoursesDoesNotRespond() {
        delayMillis = 250;
        assertThatThrownBy(() -> client(30).getMaxLives(COURSE_ID))
                .isInstanceOf(CourseServiceUnavailableException.class);
    }

    @Test
    void refusesWhenTheParameterTokenCannotBeObtained() {
        when(TokenStubs.token(tokens, AUDIENCE, SCOPE)).thenThrow(new IllegalStateException("unavailable"));
        assertUnavailable();
        assertThat(requests.get()).isZero();
    }

    private void assertUnavailable() {
        assertThatThrownBy(() -> client(1000).getMaxLives(COURSE_ID))
                .isInstanceOf(CourseServiceUnavailableException.class);
    }

    private GatewayCourseLifeParametersClient client(int readTimeout) {
        CourseClientProperties properties = new CourseClientProperties();
        properties.setReadTimeoutMs(readTimeout);
        return new GatewayCourseLifeParametersClient(
                RestClient.builder().baseUrl("http://localhost:" + server.getAddress().getPort()).build(), properties,
                new ServiceTokenBearerInterceptor(tokens, AUDIENCE, SCOPE));
    }

    private static String response(String value) {
        return "{\"course_cohort_id\":\"" + COURSE_ID + "\",\"key\":\"PAR-12\",\"value\":" + value
                + ",\"configuration_revision\":4,\"mode\":\"OVERRIDE\",\"overridden\":true}";
    }
}
