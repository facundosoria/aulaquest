package ar.edu.utn.frc.tup.p4.assessment.robotskin.infrastructure;

import ar.edu.utn.frc.tup.p4.config.ServiceTokenClient;

import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;

import java.util.UUID;
import java.util.function.Function;

/**
 * Runs a call to a peer service with a service token bound to the organization. A {@code 401} means
 * the cached token was refused: it is evicted and the call is repeated once with a fresh one.
 */
@SuppressWarnings("PMD.CommentSize")
@Component
class RobotSkinServiceCaller {

    /** Client-credentials token provider. */
    private final ServiceTokenClient tokens;

    /**
     * Creates the caller.
     * @param serviceTokenClient service token provider
     */
    RobotSkinServiceCaller(ServiceTokenClient serviceTokenClient) {
        this.tokens = serviceTokenClient;
    }

    /**
     * Runs the request with a token and retries it once after a {@code 401}.
     * @param audience destination service identifier
     * @param scope destination scope
     * @param organizationId owner of the resource being accessed
     * @param request call that receives the bearer token value
     * @param <T> type of the answer
     * @return the answer of the peer
     */
    <T> T call(String audience, String scope, UUID organizationId, Function<String, T> request) {
        try {
            return request.apply(tokens.token(audience, scope, organizationId));
        } catch (HttpClientErrorException.Unauthorized unauthorized) {
            tokens.invalidate(audience, scope, organizationId);
            return request.apply(tokens.token(audience, scope, organizationId));
        }
    }
}
