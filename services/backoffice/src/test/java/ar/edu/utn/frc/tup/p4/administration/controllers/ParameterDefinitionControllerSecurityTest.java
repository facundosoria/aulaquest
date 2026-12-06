package ar.edu.utn.frc.tup.p4.administration.controllers;

import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ParameterDefinitionRequestDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ParameterDefinitionResponseDto;
import ar.edu.utn.frc.tup.p4.administration.services.ParameterDefinitionService;
import ar.edu.utn.frc.tup.p4.authz.PermissionDeniedException;
import ar.edu.utn.frc.tup.p4.configs.security.AuthzSecurityTestConfiguration;
import ar.edu.utn.frc.tup.p4.configs.security.GatewayIdentityTestSupport;
import ar.edu.utn.frc.tup.p4.administration.services.ParameterCatalogService;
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

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Tests method security (@PreAuthorize) for {@link ParameterDefinitionController} (S3-03).
 */
@Tag("security")
@SpringJUnitConfig(ParameterDefinitionControllerSecurityTest.TestConfig.class)
public class ParameterDefinitionControllerSecurityTest {

    @Configuration
    @EnableMethodSecurity
    @Import(AuthzSecurityTestConfiguration.class)
    static class TestConfig {

        @Bean
        public ParameterDefinitionService parameterDefinitionService() {
            return Mockito.mock(ParameterDefinitionService.class);
        }

        @Bean
        public ParameterCatalogService parameterCatalogService() {
            return Mockito.mock(ParameterCatalogService.class);
        }

        @Bean
        public ParameterDefinitionController parameterDefinitionController(
                ParameterDefinitionService parameterDefinitionService, ParameterCatalogService parameterCatalogService) {
            return new ParameterDefinitionController(parameterDefinitionService, parameterCatalogService);
        }

    }

    @Autowired
    private ParameterDefinitionController controller;

    @Autowired
    private ParameterDefinitionService parameterDefinitionService;

    @BeforeEach
    public void resetMock() {
        Mockito.reset(parameterDefinitionService);
    }

    @AfterEach
    public void clearSecurityContext() {
        GatewayIdentityTestSupport.clear();
    }

    private void authenticateAs(String role) {
        GatewayIdentityTestSupport.authenticateWith("ROLE_" + role);
    }

    private void authenticateWith(String... authorities) {
        GatewayIdentityTestSupport.authenticateWith(authorities);
    }

    private ParameterDefinitionRequestDto sampleRequest() {
        return ParameterDefinitionRequestDto.builder()
                .paramKey("test.param")
                .name("Test Param")
                .ownerMicroservice("T12_BACKOFFICE")
                .parameterType("COURSE")
                .valueType("INTEGER")
                .defaultValue(10)
                .build();
    }

    @Test
    @DisplayName("createDefinition allows ADMIN role")
    public void createDefinition_adminRole_allows() {
        // GIVEN
        authenticateAs("ADMIN");
        ParameterDefinitionResponseDto responseDto = ParameterDefinitionResponseDto.builder()
                .paramKey("test.param")
                .build();
        when(parameterDefinitionService.createDefinition(any(), any())).thenReturn(responseDto);

        // WHEN / THEN
        assertDoesNotThrow(() -> controller.createDefinition(sampleRequest(), "usr-1"));
        verify(parameterDefinitionService).createDefinition(any(), eq("usr-1"));
    }

    @Test
    @DisplayName("createDefinition denies PROFESSOR role")
    public void createDefinition_professorRole_throwsAccessDenied() {
        // GIVEN
        authenticateAs("PROFESSOR");

        // WHEN / THEN
        assertThrows(PermissionDeniedException.class, () -> controller.createDefinition(sampleRequest(), "usr-1"));
        verifyNoInteractions(parameterDefinitionService);
    }

    @Test
    @DisplayName("createDefinition denies STUDENT role")
    public void createDefinition_studentRole_throwsAccessDenied() {
        // GIVEN
        authenticateAs("STUDENT");

        // WHEN / THEN
        assertThrows(PermissionDeniedException.class, () -> controller.createDefinition(sampleRequest(), "usr-1"));
        verifyNoInteractions(parameterDefinitionService);
    }

    @Test
    @DisplayName("createDefinition denies MS service role")
    public void createDefinition_microserviceRole_throwsAccessDenied() {
        // GIVEN
        authenticateWith("ROLE_MS", "backoffice.parameters.read");

        // WHEN / THEN
        assertThrows(AccessDeniedException.class, () -> controller.createDefinition(sampleRequest(), "svc-1"));
        verifyNoInteractions(parameterDefinitionService);
    }

    @Test
    @DisplayName("getAllDefinitions allows ADMIN role")
    public void getAllDefinitions_adminRole_allows() {
        // GIVEN
        authenticateAs("ADMIN");
        when(parameterDefinitionService.getAllDefinitions()).thenReturn(List.of());

        // WHEN / THEN
        assertDoesNotThrow(() -> controller.getAllDefinitions());
        verify(parameterDefinitionService).getAllDefinitions();
    }

    @Test
    @DisplayName("getAllDefinitions allows PROFESSOR role")
    public void getAllDefinitions_professorRole_allows() {
        // GIVEN
        authenticateAs("PROFESSOR");
        when(parameterDefinitionService.getAllDefinitions()).thenReturn(List.of());

        // WHEN / THEN
        assertDoesNotThrow(() -> controller.getAllDefinitions());
        verify(parameterDefinitionService).getAllDefinitions();
    }

    @Test
    @DisplayName("getAllDefinitions allows MS service with backoffice.parameters.read authority")
    public void getAllDefinitions_microserviceWithReadAuthority_allows() {
        // GIVEN
        authenticateWith("ROLE_MS", "backoffice.parameters.read");
        when(parameterDefinitionService.getAllDefinitions()).thenReturn(List.of());

        // WHEN / THEN
        assertDoesNotThrow(() -> controller.getAllDefinitions());
        verify(parameterDefinitionService).getAllDefinitions();
    }

    @Test
    @DisplayName("getAllDefinitions allows MS service with legacy SCOPE_READ_PARAMS authority")
    public void getAllDefinitions_microserviceWithLegacyScope_allows() {
        // GIVEN
        authenticateWith("ROLE_MS", "SCOPE_READ_PARAMS");
        when(parameterDefinitionService.getAllDefinitions()).thenReturn(List.of());

        // WHEN / THEN
        assertDoesNotThrow(() -> controller.getAllDefinitions());
        verify(parameterDefinitionService).getAllDefinitions();
    }

    @Test
    @DisplayName("getAllDefinitions denies MS service without read authority")
    public void getAllDefinitions_microserviceWithoutAuthority_throwsAccessDenied() {
        // GIVEN
        authenticateWith("ROLE_MS");

        // WHEN / THEN
        assertThrows(AccessDeniedException.class, () -> controller.getAllDefinitions());
        verifyNoInteractions(parameterDefinitionService);
    }

    @Test
    @DisplayName("getAllDefinitions denies STUDENT role")
    public void getAllDefinitions_studentRole_throwsAccessDenied() {
        // GIVEN
        authenticateAs("STUDENT");

        // WHEN / THEN
        assertThrows(AccessDeniedException.class, () -> controller.getAllDefinitions());
        verifyNoInteractions(parameterDefinitionService);
    }

    @Test
    @DisplayName("getDefinitionByKey allows ADMIN role")
    public void getDefinitionByKey_adminRole_allows() {
        // GIVEN
        authenticateAs("ADMIN");
        when(parameterDefinitionService.getDefinitionByKey("PAR-01"))
                .thenReturn(ParameterDefinitionResponseDto.builder().paramKey("PAR-01").build());

        // WHEN / THEN
        assertDoesNotThrow(() -> controller.getDefinitionByKey("PAR-01"));
        verify(parameterDefinitionService).getDefinitionByKey("PAR-01");
    }

    @Test
    @DisplayName("getDefinitionByKey allows PROFESSOR role")
    public void getDefinitionByKey_professorRole_allows() {
        // GIVEN
        authenticateAs("PROFESSOR");
        when(parameterDefinitionService.getDefinitionByKey("PAR-01"))
                .thenReturn(ParameterDefinitionResponseDto.builder().paramKey("PAR-01").build());

        // WHEN / THEN
        assertDoesNotThrow(() -> controller.getDefinitionByKey("PAR-01"));
        verify(parameterDefinitionService).getDefinitionByKey("PAR-01");
    }

    @Test
    @DisplayName("getDefinitionByKey denies STUDENT role")
    public void getDefinitionByKey_studentRole_throwsAccessDenied() {
        // GIVEN
        authenticateAs("STUDENT");

        // WHEN / THEN
        assertThrows(AccessDeniedException.class, () -> controller.getDefinitionByKey("PAR-01"));
        verifyNoInteractions(parameterDefinitionService);
    }
}
