package ar.edu.utn.frc.tup.p4.platform.security;

import java.util.Optional;

/**
 * Request-scoped marker of an AI-agent request.
 * {@code GatewayIdentityFilter} fills it from {@code X-Agent-Client-Id}, which
 * the Gateway sets only from a signed agent token, and clears it when
 * the request ends. A present header, even a blank one, marks an agent
 * request (fail closed); an absent header means a human request.
 */
public final class AgentContext {

    /** Client id of the current request; null when the request is not an agent one. */
    private static final ThreadLocal<String> CLIENT_ID = new ThreadLocal<>();

    private AgentContext() {
    }

    /**
     * Marks the current request.
     *
     * @param clientId value of the agent header, or null when the header is absent
     */
    public static void set(String clientId) {
        if (clientId == null) {
            CLIENT_ID.remove();
        } else {
            CLIENT_ID.set(clientId);
        }
    }

    /**
     * Whether the current request came from an agent.
     *
     * @return true when the agent header was present
     */
    public static boolean isAgent() {
        return CLIENT_ID.get() != null;
    }

    /**
     * Client id of the current agent request.
     *
     * @return the id, or empty for a human request
     */
    public static Optional<String> clientId() {
        return Optional.ofNullable(CLIENT_ID.get());
    }

    /** Forgets the current request. */
    public static void clear() {
        CLIENT_ID.remove();
    }
}
