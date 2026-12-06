package ar.edu.utn.frc.tup.p4.reporting.controllers.contracts;

import ar.edu.utn.frc.tup.p4.reporting.services.contracts.ReadContractService;
import ar.edu.utn.frc.tup.p4.authz.PermissionDeniedException;
import ar.edu.utn.frc.tup.p4.configs.security.AuthzSecurityTestConfiguration;
import ar.edu.utn.frc.tup.p4.configs.security.GatewayIdentityTestSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Tests that the read contracts endpoint is ADMIN only (@PreAuthorize), over a
 * minimal context with method security, as IngestionReportControllerSecurityTest does.
 */
@Tag("security")
@SpringJUnitConfig(ReadContractControllerSecurityTest.TestConfig.class)
class ReadContractControllerSecurityTest {

    /**
     * Minimal context: method security, the controller and a mocked service.
     */
    @Configuration
    @EnableMethodSecurity
    @Import(AuthzSecurityTestConfiguration.class)
    static class TestConfig {

        @Bean
        ReadContractService readContractService() {
            return Mockito.mock(ReadContractService.class);
        }

        @Bean
        ReadContractController readContractController(ReadContractService readContractService) {
            return new ReadContractController(readContractService);
        }
    }

    @Autowired
    private ReadContractController controller;

    @Autowired
    private ReadContractService readContractService;

    @BeforeEach
    void resetMocks() {
        Mockito.reset(readContractService);
    }

    @AfterEach
    void clearSecurityContext() {
        GatewayIdentityTestSupport.clear();
    }

    private void authenticateWith(String... authorities) {
        GatewayIdentityTestSupport.authenticateWith(authorities);
    }

    @Test
    @DisplayName("ADMIN lists the read contracts")
    void findAll_admin_isAllowed() {
        // GIVEN
        authenticateWith("ROLE_ADMIN");
        when(readContractService.findAll()).thenReturn(List.of());

        // WHEN
        controller.findAll();

        // THEN
        verify(readContractService).findAll();
    }

    @Test
    @DisplayName("PROFESSOR cannot list the read contracts")
    void findAll_professor_isDenied() {
        // GIVEN
        authenticateWith("ROLE_PROFESSOR");

        // WHEN / THEN
        assertThrows(PermissionDeniedException.class, () -> controller.findAll());
        verifyNoInteractions(readContractService);
    }

    @Test
    @DisplayName("STUDENT cannot list the read contracts")
    void findAll_student_isDenied() {
        // GIVEN
        authenticateWith("ROLE_STUDENT");

        // WHEN / THEN
        assertThrows(PermissionDeniedException.class, () -> controller.findAll());
        verifyNoInteractions(readContractService);
    }

    @Test
    @DisplayName("A request without authentication cannot list the read contracts")
    void findAll_anonymous_isRejected() {
        // GIVEN: empty security context

        // WHEN / THEN
        assertThrows(PermissionDeniedException.class, () -> controller.findAll());
        verifyNoInteractions(readContractService);
    }

    @Test
    @DisplayName("A service token, even with the parameters read scope, cannot list the read contracts")
    void findAll_serviceWithReadParamsScope_isDenied() {
        // GIVEN
        authenticateWith("ROLE_MS", "SCOPE_READ_PARAMS");

        // WHEN / THEN
        assertThrows(AccessDeniedException.class, () -> controller.findAll());
        verifyNoInteractions(readContractService);
    }
}
