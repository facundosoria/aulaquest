package ar.edu.utn.frc.tup.p4.configs.security;

import ar.edu.utn.frc.tup.p4.common.integration.ServiceTokenProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class UsersAuthorizationTokenSupplierTest {

    @Mock
    private ServiceTokenProvider tokenProvider;

    @InjectMocks
    private UsersAuthorizationTokenSupplier supplier;

    @Test
    void token_validServiceCredentials_requestsUsersAuthorizationScope() {
        // GIVEN
        when(tokenProvider.tokenFor("users-service", "users.authz.read")).thenReturn("service-token");

        // WHEN
        String token = new AuthzConfig().authzServiceTokenProvider(supplier).token();

        // THEN
        assertEquals("service-token", token);
        verify(tokenProvider).tokenFor("users-service", "users.authz.read");
        verifyNoMoreInteractions(tokenProvider);
    }
}
