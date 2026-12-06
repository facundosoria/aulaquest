package com.utn.socialnotifications.chat.message;

import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.stereotype.Component;

/**
 * Default implementation of {@link AgentInvocationLimiter}. Spring reads {@code app.chat.agent.enabled}
 * (off unless {@code CHAT_AGENT_ENABLED=true}). Callers without Spring get invocations allowed.
 */
@Component
@ConditionalOnMissingBean(AgentInvocationLimiter.class)
public final class DefaultAgentInvocationLimiter implements AgentInvocationLimiter {

    /** Whether {@code @agente} opens an invocation. */
    private final boolean enabled;

    /**
     * Allows invocations. Used by unit tests that construct the send path without Spring.
     */
    public DefaultAgentInvocationLimiter() {
        this(true);
    }

    /**
     * Creates the limiter with an explicit flag.
     *
     * @param agentEnabled true when mentions must invoke the agent.
     */
    @Autowired
    public DefaultAgentInvocationLimiter(@Value("${app.chat.agent.enabled:false}") final boolean agentEnabled) {
        this.enabled = agentEnabled;
    }

    @Override
    public boolean allowInvocation(final UUID channelId, final UUID senderId) {
        return enabled;
    }
}
