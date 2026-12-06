package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.mock;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.GitRemote;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.GitRemotePort;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentSessionEntity;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Mock Git remote for E04. The URL uses the configured private route.
 * Its branch is {@code main}.
 */
@Component
@ConditionalOnProperty(prefix = "app.assessment.mock", name = "enabled", havingValue = "true")
public final class MockGitRemoteAdapter implements GitRemotePort {

    /** Branch the app works on. */
    private static final String BRANCH = "main";

    /** Base URL the gateway is reached at. */
    private final String gatewayUrl;

    /** Path of the private routes. */
    private final String publicPath;

    /**
    * Creates the adapter.
     * @param gateway base URL of the gateway
     * @param publicApiPath path of the public routes
     */
    public MockGitRemoteAdapter(@Value("${app.gateway-url}") String gateway,
            @Value("${app.api.private-path}") String publicApiPath) {
        this.gatewayUrl = gateway.endsWith("/") ? gateway.substring(0, gateway.length() - 1) : gateway;
        this.publicPath = publicApiPath.startsWith("/") ? publicApiPath : "/" + publicApiPath;
    }

    @Override
    public GitRemote remoteFor(AssessmentSessionEntity session) {
        return new GitRemote(gatewayUrl + publicPath + "/assessment/git/" + session.getId() + "/repo.git", BRANCH);
    }
}
