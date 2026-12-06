package ar.edu.utn.frc.tup.p4.configs.security;

import ar.edu.utn.frc.tup.p4.common.integration.ServiceTokenProvider;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Exposes local credentials through the starter's provider interface. */
@Component
@RequiredArgsConstructor
public class UsersAuthorizationTokenSupplier {

    /** Cached client-credentials tokens owned by Backoffice. */
    private final ServiceTokenProvider tokenProvider;

    /**
     * Supplies only the service credential authorized to read Users permissions.
     *
     * @return raw access token for the Users authorization endpoint
     */
    public String token() {
        return tokenProvider.tokenFor(AuthzConfig.USERS_AUDIENCE, AuthzConfig.AUTHZ_READ_SCOPE);
    }
}
