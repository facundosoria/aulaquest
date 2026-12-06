package ar.edu.utn.frc.tup.p4.platform.config;

import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import java.util.Collection;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

/** Development-only service-token provider for the G09-HU11 demo. */
@Service
@Primary
@Profile("dev & !prod")
@ConditionalOnProperty(name = "challenge.stubs.enabled", havingValue = "true")
public class DevStubServiceTokenProvider implements ServiceTokenProvider {

    /** Fixed bearer value accepted by nobody-checking stubs. */
    private static final String DEV_STUB_TOKEN = "dev-stub-token";

    /** Accepts the former constructor shape while keeping the stub transport-free.
     * @param unusedClient unused Gateway client for test compatibility
     */
    public DevStubServiceTokenProvider(RestClient unusedClient) {
        // Dev stubs ignore Authorization and must never contact Users.
    }

    /** Returns the fixed demo token without contacting anyone.
     * @param audience destination service id
     * @param scopes destination scopes
     * @param onBehalfOf delegated user, ignored by dev stubs
     * @param organizationId organization context, ignored by dev stubs
     * @return fixed demo bearer token
     */
    @Override
    public String token(String audience, Collection<String> scopes, UUID onBehalfOf, UUID organizationId) {
        return DEV_STUB_TOKEN;
    }

    /** Compatibility accessor for existing dev-only callers and tests.
     * @param audience destination service id
     * @param scope destination scope
     * @return fixed demo bearer token
     */
    public String tokenFor(String audience, String scope) {
        return DEV_STUB_TOKEN;
    }
}
