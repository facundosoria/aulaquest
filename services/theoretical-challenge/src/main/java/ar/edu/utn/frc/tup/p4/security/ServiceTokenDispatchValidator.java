package ar.edu.utn.frc.tup.p4.security;

import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * Production {@link DispatchSignatureValidator}: the dispatch carries no signature.
 *
 * <p>G09 calls through the gateway with its own {@code client_credentials} token,
 * issued for our audience and our scope. By the time the request reaches the
 * controller, the gateway has validated that token and the controller has
 * checked the scope and the service id. A second, home-made signature on top
 * would only add a shared secret to rotate.</p>
 *
 * <p>This relies on the platform, and only holds while it does: the micro runs on
 * the Tailscale mesh with no published port, and the tagged ACLs let only the
 * gateway reach it. Without the ACLs any tailnet node could reach the micro and
 * write the identity headers itself (see the {@code micro-on-the-tailscale-mesh}
 * convention).</p>
 */
@Component
@Profile("prod")
@SuppressWarnings("PMD.AtLeastOneConstructor")
public final class ServiceTokenDispatchValidator implements DispatchSignatureValidator {

    /**
     * Accepts every dispatch: the proof of origin is the service token.
     *
     * @param signatureHeader ignored in production
     * @param deliveryId      ignored in production
     * @param bodyHash        ignored in production
     */
    @Override
    public void validate(final String signatureHeader,
                         final String deliveryId,
                         final String bodyHash) {
        // Intentionally empty: see the class documentation.
    }
}
