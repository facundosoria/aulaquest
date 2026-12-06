package ar.edu.utn.frc.tup.p4.support;

import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;

/**
 * Stubbing and verification helper for the shared {@link ServiceTokenProvider}: a call for one destination
 * (audience and a single scope), made on behalf of nobody, for whatever organization the call carries. Call it
 * only inside {@code when(...)}, {@code verify(...)} or {@code doThrow(...).when(...)}.
 */
public final class TokenStubs {

    private TokenStubs() {
    }

    /**
     * Matches a token request for the destination, with no delegated user and any organization.
     *
     * @param provider the mock provider
     * @param audience requested audience
     * @param scope requested scope
     * @return the placeholder return value of the mocked call
     */
    public static String token(ServiceTokenProvider provider, String audience, String scope) {
        return provider.token(eq(audience), eq(List.of(scope)), isNull(), any());
    }
}
