package com.utn.socialnotifications.notifications.iagovernance.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.utn.socialnotifications.common.security.IdentityHeaders;
import com.utn.socialnotifications.support.Organizations;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

/**
 * Proves the docente role is really aligned by configuration (G02 HU2/6).
 *
 * <p>The gateway team owns the spelling of that role, so this test runs the application with the
 * role configured as TEACHER and checks that the endpoint follows the configuration instead of a
 * hardcoded name. Without it, "configurable" would only be a claim in a Javadoc.
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "app.ia-governance.docente-role=TEACHER")
@SuppressWarnings("PMD.CommentSize")
class IaGovernanceRoleConfigurationTest {

    private static final String PATH = "/api/notifications/ia-governance/alerts";

    private final HttpClient client = HttpClient.newHttpClient();

    @LocalServerPort
    private int port;

    private HttpResponse<String> listAs(final String roles) throws IOException, InterruptedException {
        HttpRequest.Builder builder = HttpRequest.newBuilder(
                URI.create("http://localhost:" + port + PATH)).GET();
        Map.of(IdentityHeaders.PRINCIPAL_TYPE, "user",
                IdentityHeaders.USER_ID, UUID.randomUUID().toString(),
                IdentityHeaders.USER_ROLES, roles,
                IdentityHeaders.ORGANIZATION_ID, Organizations.ORG_A.toString())
                .forEach(builder::header);
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void acceptsTheConfiguredDocenteRole() throws Exception {
        assertEquals(200, listAs("TEACHER").statusCode());
    }

    @Test
    void refusesTheRoleThatIsNoLongerConfigured() throws Exception {
        assertEquals(403, listAs("PROFESSOR").statusCode());
    }

    @Test
    void theAdminRoleIsNotAffectedByTheConfiguration() throws Exception {
        assertEquals(200, listAs("ADMIN").statusCode());
    }

    @Test
    void aStudentIsStillRefused() throws Exception {
        assertEquals(403, listAs("STUDENT").statusCode());
    }

    @Test
    void aGestorIsRefusedToo() throws Exception {
        // The story restricts these alerts to the docente titular and to ADMIN. GESTOR is a real
        // platform role, so it is worth pinning down that it does not reach the governance console.
        assertEquals(403, listAs("GESTOR").statusCode());
    }

    /**
     * Pins down a trap worth knowing about: the gateway filter turns each X-User-Roles value into
     * {@code ROLE_<value>} verbatim, and Spring Security compares those case-sensitively. So the
     * role name has to match the gateway's spelling exactly, capitalisation included. That is
     * precisely why it is configurable — aligning it is an environment variable, not a recompile.
     */
    @Test
    void theRoleNameIsCaseSensitive() throws Exception {
        assertEquals(403, listAs("Teacher").statusCode());
        assertEquals(200, listAs("TEACHER").statusCode());
    }
}
