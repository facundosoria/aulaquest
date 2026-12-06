package ar.edu.utn.frc.tup.p4.community.controllers;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.community.support.AbstractIntegrationTest;
import ar.edu.utn.frc.tup.p4.community.support.IdentityRequests;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** End-to-end check of the public and private routes against the full context. */
class PingEndpointIT extends AbstractIntegrationTest {

    private static final String WHOAMI = "/api/community/whoami";

    @Test
    void publicPingNeedsNoIdentity() throws Exception {
        mvc.perform(get("/api/community/public/ping"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
    }

    @Test
    void privateRouteWithoutIdentityIs401() throws Exception {
        mvc.perform(get(WHOAMI))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/not-authenticated"))
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"))
                .andExpect(jsonPath("$.params").isEmpty())
                .andExpect(jsonPath("$.errors").isEmpty())
                .andExpect(jsonPath("$.timestamp").isString());
    }

    @Test
    void privateRouteWithUserIdentityIsAuthenticated() throws Exception {
        final UUID userId = UUID.randomUUID();

        mvc.perform(get(WHOAMI).with(IdentityRequests.asUser(userId, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.principal").value(userId.toString()))
                .andExpect(jsonPath("$.authorities[0]").value("ROLE_STUDENT"));
    }

    @Test
    void internalRouteAcceptsAServiceBuiltWithHeaders() throws Exception {
        mvc.perform(get("/api/community/internal")
                        .headers(IdentityRequests.serviceHeaders("users-service"))
                        .with(IdentityRequests.withRequestId("req-1")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.principal").value("users-service"))
                .andExpect(jsonPath("$.receivedHeaders['X-Request-Id']").value("req-1"));
    }

    @Test
    void internalRouteAcceptsAServicePostProcessorAndRejectsPeople() throws Exception {
        mvc.perform(get("/api/community/internal").with(IdentityRequests.asService("users-service", "extra")))
                .andExpect(status().isOk());
        mvc.perform(get("/api/community/internal").with(IdentityRequests.asUser(UUID.randomUUID(), "ADMIN")))
                .andExpect(status().isForbidden());
    }
}
