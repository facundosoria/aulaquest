package ar.edu.utn.frc.tup.p4.security;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;

class AgentContextPropagationTest {

    private final GatewayAuthenticationFilter filter = new GatewayAuthenticationFilter();

    private AtomicReference<String> seen(MockHttpServletRequest request) throws Exception {
        AtomicReference<String> seen = new AtomicReference<>("none");
        filter.doFilter(request, new MockHttpServletResponse(),
                (ignoredRequest, ignoredResponse) -> seen.set(AgentContext.clientId().orElse(null)));
        return seen;
    }

    @Test
    void exposesTheAgentClientIdDuringTheRequestOnly() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(IdentityHeaders.AGENT_CLIENT_ID, "claude-code");

        assertEquals("claude-code", seen(request).get());
        assertFalse(AgentContext.isAgent());
    }

    @Test
    void marksTheRequestEvenWithoutAnIdentity() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(IdentityHeaders.AGENT_CLIENT_ID, "");

        assertEquals("", seen(request).get());
    }

    @Test
    void leavesHumanRequestsUnmarked() throws Exception {
        AgentContext.set("leftover");

        assertNull(seen(new MockHttpServletRequest()).get());
        assertFalse(AgentContext.isAgent());
    }
}
