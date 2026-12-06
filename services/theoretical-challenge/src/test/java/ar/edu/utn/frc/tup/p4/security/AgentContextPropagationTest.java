package ar.edu.utn.frc.tup.p4.security;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class AgentContextPropagationTest {

    private final GatewayIdentityFilter filter = new GatewayIdentityFilter();

    private AtomicReference<String> seen(final MockHttpServletRequest request) throws Exception {
        final AtomicReference<String> seen = new AtomicReference<>("none");
        filter.doFilter(request, new MockHttpServletResponse(),
                (ignoredRequest, ignoredResponse) -> seen.set(AgentContext.clientId().orElse(null)));
        return seen;
    }

    @Test
    void exposesTheAgentClientIdDuringTheRequestOnly() throws Exception {
        final MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(IdentityHeaders.AGENT_CLIENT_ID, "claude-code");

        assertThat(seen(request).get()).isEqualTo("claude-code");
        assertThat(AgentContext.isAgent()).isFalse();
    }

    @Test
    void marksTheRequestEvenWithoutAnIdentity() throws Exception {
        final MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(IdentityHeaders.AGENT_CLIENT_ID, "");

        assertThat(seen(request).get()).isEmpty();
    }

    @Test
    void leavesHumanRequestsUnmarked() throws Exception {
        AgentContext.set("leftover");

        assertThat(seen(new MockHttpServletRequest()).get()).isNull();
        assertThat(AgentContext.isAgent()).isFalse();
    }
}
