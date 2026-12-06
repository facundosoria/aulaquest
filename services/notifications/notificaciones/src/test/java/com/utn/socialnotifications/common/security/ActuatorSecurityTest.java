package com.utn.socialnotifications.common.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

/**
 * Regression tests for Actuator endpoint security and exposure rules.
 * Verifies that metrics and Prometheus endpoints are strictly protected
 * with 401 Unauthorized against anonymous callers on both the application port
 * and management port, while health probes remain accessible without authentication.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@SuppressWarnings("PMD.CommentSize")
class ActuatorSecurityTest {

    private final HttpClient client = HttpClient.newHttpClient();

    @LocalServerPort
    private int serverPort;

    @Value("${local.management.port:${local.server.port}}")
    private int managementPort;

    private HttpResponse<String> get(final String url) throws IOException, InterruptedException {
        final HttpRequest request = HttpRequest.newBuilder(URI.create(url)).GET().build();
        return client.send(request, HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void rejectsAnonymousAccessToPrometheusOnApplicationPort() throws Exception {
        final HttpResponse<String> response = get("http://localhost:" + serverPort + "/actuator/prometheus");
        assertEquals(401, response.statusCode());
    }

    @Test
    void rejectsAnonymousAccessToMetricsOnApplicationPort() throws Exception {
        final HttpResponse<String> response = get("http://localhost:" + serverPort + "/actuator/metrics");
        assertEquals(401, response.statusCode());
    }

    @Test
    void rejectsAnonymousAccessToPrometheusOnManagementPort() throws Exception {
        final HttpResponse<String> response = get("http://localhost:" + managementPort + "/actuator/prometheus");
        assertEquals(401, response.statusCode());
    }

    @Test
    void rejectsAnonymousAccessToMetricsOnManagementPort() throws Exception {
        final HttpResponse<String> response = get("http://localhost:" + managementPort + "/actuator/metrics");
        assertEquals(401, response.statusCode());
    }

    @Test
    void healthEndpointOnManagementPortIsNotBlockedBySecurity() throws Exception {
        final HttpResponse<String> response = get("http://localhost:" + managementPort + "/actuator/health");
        assertNotEquals(401, response.statusCode(), "Health endpoint on management port must not be blocked by security");
        assertTrue(response.body().contains("status"), "Health endpoint response must contain status payload");
    }

    @Test
    void livenessProbeOnManagementPortReturnsOk() throws Exception {
        final HttpResponse<String> response = get("http://localhost:" + managementPort + "/actuator/health/liveness");
        assertNotEquals(401, response.statusCode(), "Liveness probe must not be blocked by security");
        assertEquals(200, response.statusCode(), "Liveness probe must return 200 OK");
        assertTrue(response.body().contains("UP"), "Liveness status must be UP");
    }

    @Test
    void healthEndpointOnApplicationPortIsNotBlockedBySecurity() throws Exception {
        final HttpResponse<String> response = get("http://localhost:" + serverPort + "/actuator/health");
        assertNotEquals(401, response.statusCode(), "Health endpoint on application port must not be blocked with 401");
    }
}
