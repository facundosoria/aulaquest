package ar.edu.utn.frc.tup.p4.engine.rubric.inference;

import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Uses the existing refreshing service-token client, with an optional deployment override.
 *
 * <p>Overrides come from the environment or secret manager, never source control.
 * Token acquisition failure prevents anonymous calls and remains operational recovery work.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public final class ConfiguredServiceTokenProvider implements ServiceTokenProvider {

    /** Existing refreshing client-credentials integration. */
    private final ar.edu.utn.frc.tup.p4.config.ServiceTokenClient tokens;

    /**
     * Binds the shared service-token adapter.
     * @param tokens client-credentials token source
     */
    public ConfiguredServiceTokenProvider(ar.edu.utn.frc.tup.p4.config.ServiceTokenClient tokens) {
        this.tokens = tokens;
    }

    @Override
    public String authorizationHeader(UUID organizationId) {
        return "Bearer " + tokens.tokenForGatewayPeer("llm-service", "llm.inference.invoke", organizationId);
    }
}
