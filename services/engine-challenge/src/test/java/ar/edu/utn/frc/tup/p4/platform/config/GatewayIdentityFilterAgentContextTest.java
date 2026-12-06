package ar.edu.utn.frc.tup.p4.platform.config;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.platform.security.AgentContext;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

/** Verifies that the identity filter exposes the agent marker for exactly one request. */
class GatewayIdentityFilterAgentContextTest {

    private final GatewayIdentityFilter filter = new GatewayIdentityFilter();

    private AtomicReference<String> seenDuringRequest(MockHttpServletRequest request) throws Exception {
        AtomicReference<String> seen = new AtomicReference<>("none");
        filter.doFilter(request, new MockHttpServletResponse(),
                (ignoredRequest, ignoredResponse) -> seen.set(AgentContext.clientId().orElse(null)));
        return seen;
    }

    @Test
    void exposesTheAgentClientIdWhileTheRequestRuns() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(IdentityHeaders.AGENT_CLIENT_ID, "claude-code");

        assertThat(seenDuringRequest(request).get()).isEqualTo("claude-code");
        assertThat(AgentContext.isAgent()).isFalse();
    }

    @Test
    void marksTheRequestAsAgentEvenWithoutAnIdentity() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(IdentityHeaders.AGENT_CLIENT_ID, "");

        assertThat(seenDuringRequest(request).get()).isEmpty();
    }

    @Test
    void leavesHumanRequestsUnmarked() throws Exception {
        AgentContext.set("leftover-from-another-request");
        MockHttpServletRequest request = new MockHttpServletRequest();

        assertThat(seenDuringRequest(request).get()).isNull();
        assertThat(AgentContext.isAgent()).isFalse();
    }
}
