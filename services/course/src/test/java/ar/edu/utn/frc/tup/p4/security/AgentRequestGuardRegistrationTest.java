package ar.edu.utn.frc.tup.p4.security;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Proves that {@link AgentRequestGuardFilter} is registered in the real servlet filter chain of the
 * embedded server, not only that it works when instantiated by hand: an agent request to a route outside
 * the agent surface answers the guard's 403, and the same request without the agent header does not.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class AgentRequestGuardRegistrationTest {

    private static final String GUARD_DETAIL = "This operation is not available to agent requests.";

    @LocalServerPort
    private int port;

    private HttpResponse<String> archive(boolean agent) throws IOException, InterruptedException {
        URI uri = URI.create("http://localhost:" + port + "/api/course/course-cohorts/" + UUID.randomUUID()
                + "/archive");
        HttpRequest.Builder request = HttpRequest.newBuilder(uri)
                .header("Content-Type", "application/json")
                .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(IdentityHeaders.USER_ID, UUID.randomUUID().toString())
                .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                .POST(HttpRequest.BodyPublishers.ofString("{}"));
        if (agent) {
            request.header(IdentityHeaders.AGENT_CLIENT_ID, "claude-code");
        }
        return HttpClient.newHttpClient().send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void theServletChainDeniesAnAgentRouteOutsideTheAgentSurface() throws Exception {
        HttpResponse<String> agent = archive(true);
        HttpResponse<String> human = archive(false);

        assertEquals(403, agent.statusCode());
        assertTrue(agent.body().contains(GUARD_DETAIL), agent.body());
        assertFalse(human.body().contains(GUARD_DETAIL), human.body());
    }
}
