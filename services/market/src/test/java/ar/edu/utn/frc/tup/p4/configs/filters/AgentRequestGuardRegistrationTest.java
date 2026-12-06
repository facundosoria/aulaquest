package ar.edu.utn.frc.tup.p4.configs.filters;

import ar.edu.utn.frc.tup.p4.clients.CourseCohortClient;
import ar.edu.utn.frc.tup.p4.clients.CourseCohortClientStub;
import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.client.RestClient;

import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The agent guard with the real servlet filter chain of an embedded Tomcat,
 * the way the service runs behind the Gateway. Unlike the unit tests, which
 * build the filter by hand, this proves the guard is registered and sits in
 * front of the controllers. Runs on a random port with the same bean
 * overrides as the acceptance classes, so it shares their cached context.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class AgentRequestGuardRegistrationTest {

    private static final String TEACHER = "b76ec63a-7200-57be-8d2b-3e8f7943ab96";
    private static final String ORG = "11111111-1111-1111-1111-111111111111";

    /** Placing an order moves coins: it is outside the agent surface. */
    private static final String DENIED_ROUTE = "/api/market/orders";

    @MockitoBean
    private CourseCohortClient courseCohortClient;

    @LocalServerPort
    private int port;

    private RestClient client;

    @BeforeEach
    void setUp() {
        CourseCohortClientStub.install(courseCohortClient);
        client = RestClient.builder().baseUrl("http://localhost:" + port).build();
    }

    private ResponseEntity<String> exchange(HttpMethod method, String path, Consumer<HttpHeaders> headers) {
        return client.method(method).uri(path).headers(h -> {
            h.set(IdentityHeaders.PRINCIPAL_TYPE, "user");
            h.set(IdentityHeaders.USER_ID, TEACHER);
            h.set(IdentityHeaders.USER_ROLES, "PROFESSOR");
            h.set(IdentityHeaders.ORGANIZATION_ID, ORG);
            headers.accept(h);
        }).contentType(MediaType.APPLICATION_JSON).body("{\"amount\":1000}")
                .exchange((request, response) -> ResponseEntity.status(response.getStatusCode())
                        .body(new String(response.getBody().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8)));
    }

    @Test
    @DisplayName("An agent request to a route outside the agent surface gets 403 from the registered guard")
    void anAgentOnADeniedRouteIsForbidden() {
        ResponseEntity<String> response = exchange(HttpMethod.POST, DENIED_ROUTE,
                h -> h.set(AgentRequestGuardFilter.AGENT_CLIENT_ID, "mcp-client"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(response.getBody()).contains(AgentRequestGuardFilter.DENIED_DETAIL);
    }

    @Test
    @DisplayName("The same request without the agent header is a human one and never meets the guard")
    void theSameHumanRequestIsUntouched() {
        ResponseEntity<String> response = exchange(HttpMethod.POST, DENIED_ROUTE, h -> { });

        assertThat(response.getBody()).doesNotContain(AgentRequestGuardFilter.DENIED_DETAIL);
    }

    @Test
    @DisplayName("An agent read inside the surface passes the guard and reaches the controller")
    void anAgentReadInsideTheSurfacePasses() {
        ResponseEntity<String> response = client.get().uri("/api/market/templates").headers(h -> {
            h.set(IdentityHeaders.PRINCIPAL_TYPE, "user");
            h.set(IdentityHeaders.USER_ID, TEACHER);
            h.set(IdentityHeaders.USER_ROLES, "PROFESSOR");
            h.set(IdentityHeaders.ORGANIZATION_ID, ORG);
            h.set(AgentRequestGuardFilter.AGENT_CLIENT_ID, "mcp-client");
        }).exchange((request, reply) -> ResponseEntity.status(reply.getStatusCode())
                .body(new String(reply.getBody().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8)));

        assertThat(response.getStatusCode()).as(response.getBody()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).doesNotContain(AgentRequestGuardFilter.DENIED_DETAIL);
    }
}
