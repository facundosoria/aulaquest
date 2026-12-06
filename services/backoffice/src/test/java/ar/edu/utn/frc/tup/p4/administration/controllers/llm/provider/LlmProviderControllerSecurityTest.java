package ar.edu.utn.frc.tup.p4.administration.controllers.llm.provider;

import ar.edu.utn.frc.tup.p4.administration.dtos.llm.provider.ProviderSummaryDto;
import ar.edu.utn.frc.tup.p4.administration.services.llm.provider.LlmProviderService;
import ar.edu.utn.frc.tup.p4.authz.PermissionDeniedException;
import ar.edu.utn.frc.tup.p4.common.dtos.PageDto;
import ar.edu.utn.frc.tup.p4.common.dtos.PageQueryDto;
import ar.edu.utn.frc.tup.p4.configs.security.AuthzSecurityTestConfiguration;
import ar.edu.utn.frc.tup.p4.configs.security.GatewayIdentityTestSupport;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Method security tests for {@link LlmProviderController} evaluating role authorization rules.
 */
@SpringJUnitConfig(LlmProviderControllerSecurityTest.TestConfig.class)
public class LlmProviderControllerSecurityTest {

    @Configuration
    @EnableMethodSecurity
    @Import(AuthzSecurityTestConfiguration.class)
    static class TestConfig {

        @Bean
        public LlmProviderService providerService() {
            return Mockito.mock(LlmProviderService.class);
        }

        @Bean
        public LlmProviderController providerController(LlmProviderService providerService) {
            return new LlmProviderController(providerService);
        }
    }

    @Autowired
    private LlmProviderController controller;

    @Autowired
    private LlmProviderService providerService;

    @AfterEach
    public void tearDown() {
        GatewayIdentityTestSupport.clear();
        Mockito.reset(providerService);
    }

    @Test
    @DisplayName("Admin role can invoke listProviders")
    public void listProviders_whenRoleIsAdmin_shouldSucceed() {
        // GIVEN
        GatewayIdentityTestSupport.authenticateWith("ROLE_ADMIN");
        when(providerService.getProviders(any(PageQueryDto.class))).thenReturn(PageDto.of(List.of(), 0, 10));

        // WHEN & THEN
        assertDoesNotThrow(() -> controller.listProviders(new PageQueryDto()));
        verify(providerService).getProviders(any(PageQueryDto.class));
    }

    @Test
    @DisplayName("Professor role is denied access to listProviders")
    public void listProviders_whenRoleIsProfessor_shouldThrowAccessDenied() {
        // GIVEN
        GatewayIdentityTestSupport.authenticateWith("ROLE_PROFESSOR");

        // WHEN & THEN
        assertThrows(PermissionDeniedException.class, () -> controller.listProviders(new PageQueryDto()));
        verifyNoInteractions(providerService);
    }

    @Test
    @DisplayName("Student role is denied access to listProviders")
    public void listProviders_whenRoleIsStudent_shouldThrowAccessDenied() {
        // GIVEN
        GatewayIdentityTestSupport.authenticateWith("ROLE_STUDENT");

        // WHEN & THEN
        assertThrows(PermissionDeniedException.class, () -> controller.listProviders(new PageQueryDto()));
        verifyNoInteractions(providerService);
    }

    @Test
    @DisplayName("Anonymous invocation throws AuthenticationCredentialsNotFoundException")
    public void listProviders_whenUnauthenticated_shouldThrowException() {
        // GIVEN: empty context

        // WHEN & THEN
        assertThrows(PermissionDeniedException.class, () -> controller.listProviders(new PageQueryDto()));
        verifyNoInteractions(providerService);
    }
}
