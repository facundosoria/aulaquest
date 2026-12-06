package ar.edu.utn.frc.tup.p4.administration.controllers;

import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ParameterCatalogQueryDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ParameterHistoryResponseDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ParameterResponseDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.UpdateParameterRequestDto;
import ar.edu.utn.frc.tup.p4.administration.services.GlobalParameterService;
import ar.edu.utn.frc.tup.p4.authz.PermissionDeniedException;
import ar.edu.utn.frc.tup.p4.common.dtos.PageDto;
import ar.edu.utn.frc.tup.p4.common.dtos.PageQueryDto;
import ar.edu.utn.frc.tup.p4.configs.security.AuthzSecurityTestConfiguration;
import ar.edu.utn.frc.tup.p4.configs.security.GatewayIdentityTestSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Tests the role rules of ParameterController (@PreAuthorize) over a minimal context with method security
 * enabled only for the test. The real wiring (gateway headers filter and SecurityConfig) is verified by the
 * integration tests.
 */
@Tag("security")
@SpringJUnitConfig(ParameterControllerSecurityTest.TestConfig.class)
public class ParameterControllerSecurityTest {

    /**
     * Minimal context: method security, the controller and a mocked port.
     */
    @Configuration
    @EnableMethodSecurity
    @Import(AuthzSecurityTestConfiguration.class)
    static class TestConfig {

        /**
         * Mocked use case port.
         * @return the mock
         */
        @Bean
        public GlobalParameterService parameterService() {
            return Mockito.mock(GlobalParameterService.class);
        }

        /**
         * Controller under test.
         * @param parameterService the mocked port
         * @return the controller
         */
        @Bean
        public ParameterController parameterController(GlobalParameterService parameterService) {
            return new ParameterController(parameterService);
        }
    }

    /**
     * Controller proxied with method security.
     */
    @Autowired
    private ParameterController controller;

    /**
     * Mocked use case port.
     */
    @Autowired
    private GlobalParameterService parameterService;

    /**
     * Resets the mock before each test.
     */
    @BeforeEach
    public void resetMock() {
        Mockito.reset(parameterService);
    }

    /**
     * Clears the security context after each test.
     */
    @AfterEach
    public void clearSecurityContext() {
        GatewayIdentityTestSupport.clear();
    }

    /**
     * Helper to authenticate the current thread with a single role.
     */
    private void authenticateAs(String role) {
        GatewayIdentityTestSupport.authenticateWith("ROLE_" + role);
    }

    /**
     * Helper to authenticate the current thread with raw authorities.
     */
    private void authenticateWith(String... authorities) {
        GatewayIdentityTestSupport.authenticateWith(authorities);
    }

    /**
     * Helper to build a valid request.
     */
    private UpdateParameterRequestDto validRequest() {
        return new UpdateParameterRequestDto(4, "Adjusted after sprint 1 faculty meeting");
    }

    /**
     * A PROFESSOR cannot modify and nothing changes.
     */
    @Test
    @DisplayName("update throws AccessDenied and never calls the service when the role is PROFESSOR")
    public void update_professorRole_throwsAccessDeniedWithoutCallingService() {
        // GIVEN
        authenticateAs("PROFESSOR");

        // WHEN / THEN
        assertThrows(PermissionDeniedException.class,
                () -> controller.update("PAR-13", "idem-1", "usr-1", validRequest()));
        verifyNoInteractions(parameterService);
    }

    /**
     * A STUDENT cannot modify either.
     */
    @Test
    @DisplayName("update throws AccessDenied and never calls the service when the role is STUDENT")
    public void update_studentRole_throwsAccessDeniedWithoutCallingService() {
        // GIVEN
        authenticateAs("STUDENT");

        // WHEN / THEN
        assertThrows(PermissionDeniedException.class,
                () -> controller.update("PAR-13", "idem-1", "usr-1", validRequest()));
        verifyNoInteractions(parameterService);
    }

    /**
     * A microservice cannot modify parameters even with SCOPE_READ_PARAMS.
     */
    @Test
    @DisplayName("update throws AccessDenied when caller is a microservice even with SCOPE_READ_PARAMS")
    public void update_microserviceWithScope_throwsAccessDenied() {
        // GIVEN
        authenticateWith("ROLE_MS", "SCOPE_READ_PARAMS");

        // WHEN / THEN
        assertThrows(AccessDeniedException.class,
                () -> controller.update("PAR-13", "idem-1", "svc-1", validRequest()));
        verifyNoInteractions(parameterService);
    }

    /**
     * An ADMIN can modify.
     */
    @Test
    @DisplayName("update delegates to the service when the role is ADMIN")
    public void update_adminRole_delegatesToService() {
        // GIVEN
        authenticateAs("ADMIN");
        UpdateParameterRequestDto request = validRequest();
        ParameterResponseDto expected = ParameterResponseDto.builder().key("PAR-13").value(4).version(3).build();
        when(parameterService.update(anyString(), any(UpdateParameterRequestDto.class), anyString(), anyString()))
                .thenReturn(expected);

        // WHEN
        ParameterResponseDto result = controller.update("PAR-13", "idem-1", "usr-1", request);

        // THEN
        assertEquals(expected, result);
        verify(parameterService).update("PAR-13", request, "idem-1", "usr-1");
    }

    /**
     * A PROFESSOR can read the catalog.
     */
    @Test
    @DisplayName("findAll delegates to the service when the role is PROFESSOR")
    public void findAll_professorRole_delegatesToService() {
        // GIVEN
        authenticateAs("PROFESSOR");
        ParameterCatalogQueryDto query = new ParameterCatalogQueryDto();
        when(parameterService.findAll(query)).thenReturn(PageDto.of(List.of(), 0, 100));

        // WHEN
        PageDto<ParameterResponseDto> result = controller.findPage(query);

        // THEN
        assertNotNull(result);
        verify(parameterService).findAll(query);
    }

    /**
     * A PROFESSOR can read one parameter.
     */
    @Test
    @DisplayName("findByKey delegates to the service when the role is PROFESSOR")
    public void findByKey_professorRole_delegatesToService() {
        // GIVEN
        authenticateAs("PROFESSOR");
        ParameterResponseDto expected = ParameterResponseDto.builder().key("PAR-13").value(3).version(2).build();
        when(parameterService.findByKey("PAR-13")).thenReturn(expected);

        // WHEN
        ParameterResponseDto result = controller.findByKey("PAR-13");

        // THEN
        assertEquals(expected, result);
    }

    /**
     * An ADMIN can read the catalog.
     */
    @Test
    @DisplayName("findAll delegates to the service when the role is ADMIN")
    public void findAll_adminRole_delegatesToService() {
        // GIVEN
        authenticateAs("ADMIN");
        ParameterCatalogQueryDto query = new ParameterCatalogQueryDto();
        when(parameterService.findAll(query)).thenReturn(PageDto.of(List.of(), 0, 100));

        // WHEN
        PageDto<ParameterResponseDto> result = controller.findPage(query);

        // THEN
        assertNotNull(result);
        verify(parameterService).findAll(query);
    }

    /**
     * A STUDENT cannot read the catalog.
     */
    @Test
    @DisplayName("findAll throws AccessDenied and never calls the service when the role is STUDENT")
    public void findAll_studentRole_throwsAccessDeniedWithoutCallingService() {
        // GIVEN
        authenticateAs("STUDENT");

        // WHEN / THEN
        assertThrows(AccessDeniedException.class, () -> controller.findPage(new ParameterCatalogQueryDto()));
        verifyNoInteractions(parameterService);
    }

    /**
     * A STUDENT cannot read one parameter.
     */
    @Test
    @DisplayName("findByKey throws AccessDenied and never calls the service when the role is STUDENT")
    public void findByKey_studentRole_throwsAccessDeniedWithoutCallingService() {
        // GIVEN
        authenticateAs("STUDENT");

        // WHEN / THEN
        assertThrows(AccessDeniedException.class, () -> controller.findByKey("PAR-13"));
        verifyNoInteractions(parameterService);
    }

    /**
     * Another microservice with the MS role and the read scope can read the catalog.
     */
    @Test
    @DisplayName("findAll delegates to the service for a service caller with MS and the read scope")
    public void findAll_serviceWithMsAndReadScope_delegatesToService() {
        // GIVEN
        authenticateWith("ROLE_MS", "SCOPE_READ_PARAMS");
        ParameterCatalogQueryDto query = new ParameterCatalogQueryDto();
        when(parameterService.findAll(query)).thenReturn(PageDto.of(List.of(), 0, 100));

        // WHEN
        PageDto<ParameterResponseDto> result = controller.findPage(query);

        // THEN
        assertNotNull(result);
        verify(parameterService).findAll(query);
    }

    /**
     * A microservice with MS and SCOPE_READ_PARAMS can read one parameter.
     */
    @Test
    @DisplayName("findByKey delegates to the service for a service caller with MS and the read scope")
    public void findByKey_serviceWithMsAndReadScope_delegatesToService() {
        // GIVEN
        authenticateWith("ROLE_MS", "SCOPE_READ_PARAMS");
        ParameterResponseDto expected = ParameterResponseDto.builder().key("PAR-13").value(3).version(2).build();
        when(parameterService.findByKey("PAR-13")).thenReturn(expected);

        // WHEN
        ParameterResponseDto result = controller.findByKey("PAR-13");

        // THEN
        assertEquals(expected, result);
        verify(parameterService).findByKey("PAR-13");
    }

    /**
     * The read scope alone is not enough: the Gateway contract also requires the MS role.
     */
    @Test
    @DisplayName("findByKey throws AccessDenied for a service caller with the read scope but without MS")
    public void findByKey_serviceWithReadScopeWithoutMs_throwsAccessDenied() {
        // GIVEN
        authenticateWith("SCOPE_READ_PARAMS");

        // WHEN / THEN
        assertThrows(AccessDeniedException.class, () -> controller.findByKey("PAR-13"));
        verifyNoInteractions(parameterService);
    }

    /**
     * A microservice without SCOPE_READ_PARAMS cannot read the catalog.
     */
    @Test
    @DisplayName("findAll throws AccessDenied when microservice lacks SCOPE_READ_PARAMS")
    public void findAll_microserviceWithoutScope_throwsAccessDenied() {
        // GIVEN
        authenticateWith("ROLE_MS");

        // WHEN / THEN
        assertThrows(AccessDeniedException.class, () -> controller.findPage(new ParameterCatalogQueryDto()));
        verifyNoInteractions(parameterService);
    }

    /**
     * An ADMIN can read parameter history.
     */
    @Test
    @DisplayName("findHistoryByKey delegates to the service when the role is ADMIN")
    public void findHistoryByKey_adminRole_delegatesToService() {
        // GIVEN
        authenticateAs("ADMIN");
        PageQueryDto query = new PageQueryDto();
        when(parameterService.findHistoryByKey("PAR-13", query)).thenReturn(PageDto.of(List.of(), 0, 10));

        // WHEN
        PageDto<ParameterHistoryResponseDto> result = controller.findHistoryPage("PAR-13", query);

        // THEN
        assertNotNull(result);
        verify(parameterService).findHistoryByKey("PAR-13", query);
    }

    /**
     * A PROFESSOR cannot read parameter history.
     */
    @Test
    @DisplayName("findHistoryByKey throws AccessDenied when the role is PROFESSOR")
    public void findHistoryByKey_professorRole_throwsAccessDenied() {
        // GIVEN
        authenticateAs("PROFESSOR");

        // WHEN / THEN
        assertThrows(PermissionDeniedException.class,
                () -> controller.findHistoryPage("PAR-13", new PageQueryDto()));
        verifyNoInteractions(parameterService);
    }

    /**
     * A STUDENT cannot read parameter history.
     */
    @Test
    @DisplayName("findHistoryByKey throws AccessDenied when the role is STUDENT")
    public void findHistoryByKey_studentRole_throwsAccessDenied() {
        // GIVEN
        authenticateAs("STUDENT");

        // WHEN / THEN
        assertThrows(PermissionDeniedException.class,
                () -> controller.findHistoryPage("PAR-13", new PageQueryDto()));
        verifyNoInteractions(parameterService);
    }

    /**
     * A microservice cannot read parameter history.
     */
    @Test
    @DisplayName("findHistoryByKey throws AccessDenied when caller is a microservice")
    public void findHistoryByKey_microservice_throwsAccessDenied() {
        // GIVEN
        authenticateWith("ROLE_MS", "SCOPE_READ_PARAMS");

        // WHEN / THEN
        assertThrows(AccessDeniedException.class,
                () -> controller.findHistoryPage("PAR-13", new PageQueryDto()));
        verifyNoInteractions(parameterService);
    }

    /**
     * The bare array catalog keeps the read matrix of the paginated one.
     */
    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"PROFESSOR", "ADMIN"})
    @DisplayName("findAll without paging delegates to the service for PROFESSOR and ADMIN")
    void findAllArray_readerRole_delegatesToService(String role) {
        // GIVEN
        authenticateAs(role);
        List<ParameterResponseDto> expected =
                List.of(ParameterResponseDto.builder().key("PAR-13").value(3).version(2).build());
        when(parameterService.findAll()).thenReturn(expected);

        // WHEN
        List<ParameterResponseDto> result = controller.findAll();

        // THEN
        assertEquals(expected, result);
        verify(parameterService).findAll();
    }

    /**
     * A service caller with MS and the read scope reads the bare array catalog.
     */
    @Test
    @DisplayName("findAll without paging delegates to the service for a service caller with MS and the read scope")
    void findAllArray_serviceWithMsAndReadScope_delegatesToService() {
        // GIVEN
        authenticateWith("ROLE_MS", "SCOPE_READ_PARAMS");
        when(parameterService.findAll()).thenReturn(List.of());

        // WHEN
        List<ParameterResponseDto> result = controller.findAll();

        // THEN
        assertNotNull(result);
        verify(parameterService).findAll();
    }

    /**
     * The bare array catalog stays closed to a STUDENT and to a service without the scope.
     */
    @Test
    @DisplayName("findAll without paging throws AccessDenied for a STUDENT and for MS without the read scope")
    void findAllArray_studentOrServiceWithoutScope_throwsAccessDenied() {
        // GIVEN
        authenticateAs("STUDENT");

        // WHEN / THEN
        assertThrows(AccessDeniedException.class, () -> controller.findAll());
        authenticateWith("ROLE_MS");
        assertThrows(AccessDeniedException.class, () -> controller.findAll());
        verifyNoInteractions(parameterService);
    }

    /**
     * An ADMIN reads the bare array history.
     */
    @Test
    @DisplayName("findHistoryByKey without paging delegates to the service when the role is ADMIN")
    void findHistoryArray_adminRole_delegatesToService() {
        // GIVEN
        authenticateAs("ADMIN");
        when(parameterService.findHistoryByKey("PAR-13")).thenReturn(List.of());

        // WHEN
        List<ParameterHistoryResponseDto> result = controller.findHistoryByKey("PAR-13");

        // THEN
        assertNotNull(result);
        verify(parameterService).findHistoryByKey("PAR-13");
    }

    /**
     * The bare array history stays ADMIN only.
     */
    @Test
    @DisplayName("findHistoryByKey without paging is denied to PROFESSOR, STUDENT and microservices")
    void findHistoryArray_nonAdminCallers_areDenied() {
        // GIVEN
        authenticateAs("PROFESSOR");

        // WHEN / THEN
        assertThrows(PermissionDeniedException.class, () -> controller.findHistoryByKey("PAR-13"));
        authenticateAs("STUDENT");
        assertThrows(PermissionDeniedException.class, () -> controller.findHistoryByKey("PAR-13"));
        authenticateWith("ROLE_MS", "SCOPE_READ_PARAMS");
        assertThrows(AccessDeniedException.class, () -> controller.findHistoryByKey("PAR-13"));
        verifyNoInteractions(parameterService);
    }
}
