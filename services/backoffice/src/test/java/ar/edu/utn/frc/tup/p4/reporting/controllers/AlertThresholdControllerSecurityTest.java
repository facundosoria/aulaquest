package ar.edu.utn.frc.tup.p4.reporting.controllers;

import ar.edu.utn.frc.tup.p4.reporting.dtos.alerts.AlertThresholdRequestDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.alerts.AlertThresholdResponseDto;
import ar.edu.utn.frc.tup.p4.reporting.entities.AlertIndicator;
import ar.edu.utn.frc.tup.p4.reporting.services.AlertThresholdService;
import ar.edu.utn.frc.tup.p4.authz.PermissionDeniedException;
import ar.edu.utn.frc.tup.p4.configs.security.AuthzSecurityTestConfiguration;
import ar.edu.utn.frc.tup.p4.configs.security.GatewayIdentityTestSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Security and controller authorization tests for {@link AlertThresholdController}.
 * Verifies that all endpoints strictly require the ADMIN role.
 */
@Tag("security")
@Tag("unit")
@SpringJUnitConfig(AlertThresholdControllerSecurityTest.TestConfig.class)
@DisplayName("Security tests for AlertThresholdController")
class AlertThresholdControllerSecurityTest {

    /**
     * Minimal test configuration enabling Spring method security.
     */
    @Configuration
    @EnableMethodSecurity
    @Import(AuthzSecurityTestConfiguration.class)
    static class TestConfig {

        @Bean
        AlertThresholdService alertThresholdService() {
            return Mockito.mock(AlertThresholdService.class);
        }

        @Bean
        AlertThresholdController alertThresholdController(final AlertThresholdService alertThresholdService) {
            return new AlertThresholdController(alertThresholdService);
        }
    }

    @Autowired
    private AlertThresholdController controller;

    @Autowired
    private AlertThresholdService alertThresholdService;

    @BeforeEach
    void resetMocks() {
        Mockito.reset(alertThresholdService);
    }

    @AfterEach
    void clearSecurityContext() {
        GatewayIdentityTestSupport.clear();
    }

    private void authenticateAs(final String role) {
        GatewayIdentityTestSupport.authenticateWith("ROLE_" + role);
    }

    @Test
    @DisplayName("createThreshold: ADMIN is authorized")
    void createThreshold_admin_isAllowed() {
        // GIVEN
        authenticateAs("ADMIN");
        final AlertThresholdRequestDto request = AlertThresholdRequestDto.builder()
                .indicator(AlertIndicator.FAILURE_RATE)
                .minValue(BigDecimal.valueOf(10))
                .maxValue(BigDecimal.valueOf(30))
                .build();
        final AlertThresholdResponseDto expected = AlertThresholdResponseDto.builder()
                .id(UUID.randomUUID())
                .indicator(AlertIndicator.FAILURE_RATE)
                .build();
        when(alertThresholdService.createThreshold(any(AlertThresholdRequestDto.class))).thenReturn(expected);

        // WHEN
        final ResponseEntity<AlertThresholdResponseDto> response = controller.createThreshold(request);

        // THEN
        assertNotNull(response);
        assertEquals(HttpStatus.CREATED, response.getStatusCode());
        verify(alertThresholdService).createThreshold(any(AlertThresholdRequestDto.class));
    }

    @Test
    @DisplayName("createThreshold: PROFESSOR is rejected with PermissionDeniedException")
    void createThreshold_professor_isDenied() {
        // GIVEN
        authenticateAs("PROFESSOR");
        final AlertThresholdRequestDto request = AlertThresholdRequestDto.builder()
                .indicator(AlertIndicator.FAILURE_RATE)
                .build();

        // WHEN
        final Executable action = () -> controller.createThreshold(request);

        // THEN
        assertThrows(PermissionDeniedException.class, action);
        verifyNoInteractions(alertThresholdService);
    }

    @Test
    @DisplayName("createThreshold: STUDENT is rejected with PermissionDeniedException")
    void createThreshold_student_isDenied() {
        // GIVEN
        authenticateAs("STUDENT");
        final AlertThresholdRequestDto request = AlertThresholdRequestDto.builder()
                .indicator(AlertIndicator.FAILURE_RATE)
                .build();

        // WHEN
        final Executable action = () -> controller.createThreshold(request);

        // THEN
        assertThrows(PermissionDeniedException.class, action);
        verifyNoInteractions(alertThresholdService);
    }

    @Test
    @DisplayName("createThreshold: unauthenticated user is rejected")
    void createThreshold_anonymous_isDenied() {
        // GIVEN
        GatewayIdentityTestSupport.clear();
        final AlertThresholdRequestDto request = AlertThresholdRequestDto.builder()
                .indicator(AlertIndicator.FAILURE_RATE)
                .build();

        // WHEN
        final Executable action = () -> controller.createThreshold(request);

        // THEN
        assertThrows(Exception.class, action);
        verifyNoInteractions(alertThresholdService);
    }

    @Test
    @DisplayName("getThresholds: ADMIN is authorized")
    void getThresholds_admin_isAllowed() {
        // GIVEN
        authenticateAs("ADMIN");
        when(alertThresholdService.getThresholds("CS-101")).thenReturn(List.of());

        // WHEN
        final List<AlertThresholdResponseDto> response = controller.getThresholds("CS-101");

        // THEN
        assertNotNull(response);
        verify(alertThresholdService).getThresholds("CS-101");
    }

    @Test
    @DisplayName("getThresholds: PROFESSOR is rejected with PermissionDeniedException")
    void getThresholds_professor_isDenied() {
        // GIVEN
        authenticateAs("PROFESSOR");

        // WHEN
        final Executable action = () -> controller.getThresholds("CS-101");

        // THEN
        assertThrows(PermissionDeniedException.class, action);
        verifyNoInteractions(alertThresholdService);
    }

    @Test
    @DisplayName("getThresholdById: ADMIN is authorized")
    void getThresholdById_admin_isAllowed() {
        // GIVEN
        authenticateAs("ADMIN");
        final UUID id = UUID.randomUUID();
        when(alertThresholdService.getThresholdById(id)).thenReturn(AlertThresholdResponseDto.builder().id(id).build());

        // WHEN
        final AlertThresholdResponseDto response = controller.getThresholdById(id);

        // THEN
        assertNotNull(response);
        verify(alertThresholdService).getThresholdById(id);
    }

    @Test
    @DisplayName("getThresholdById: PROFESSOR is rejected with PermissionDeniedException")
    void getThresholdById_professor_isDenied() {
        // GIVEN
        authenticateAs("PROFESSOR");
        final UUID id = UUID.randomUUID();

        // WHEN
        final Executable action = () -> controller.getThresholdById(id);

        // THEN
        assertThrows(PermissionDeniedException.class, action);
        verifyNoInteractions(alertThresholdService);
    }

    @Test
    @DisplayName("getThresholdById: STUDENT is rejected with PermissionDeniedException")
    void getThresholdById_student_isDenied() {
        // GIVEN
        authenticateAs("STUDENT");
        final UUID id = UUID.randomUUID();

        // WHEN
        final Executable action = () -> controller.getThresholdById(id);

        // THEN
        assertThrows(PermissionDeniedException.class, action);
        verifyNoInteractions(alertThresholdService);
    }

    @Test
    @DisplayName("getThresholdById: unauthenticated user is rejected")
    void getThresholdById_anonymous_isDenied() {
        // GIVEN
        GatewayIdentityTestSupport.clear();
        final UUID id = UUID.randomUUID();

        // WHEN
        final Executable action = () -> controller.getThresholdById(id);

        // THEN
        assertThrows(Exception.class, action);
        verifyNoInteractions(alertThresholdService);
    }

    @Test
    @DisplayName("updateThreshold: ADMIN is authorized")
    void updateThreshold_admin_isAllowed() {
        // GIVEN
        authenticateAs("ADMIN");
        final UUID id = UUID.randomUUID();
        final AlertThresholdRequestDto request = AlertThresholdRequestDto.builder()
                .indicator(AlertIndicator.FAILURE_RATE)
                .minValue(BigDecimal.valueOf(15))
                .maxValue(BigDecimal.valueOf(25))
                .build();
        when(alertThresholdService.updateThreshold(eq(id), any(AlertThresholdRequestDto.class)))
                .thenReturn(AlertThresholdResponseDto.builder().id(id).build());

        // WHEN
        final AlertThresholdResponseDto response = controller.updateThreshold(id, request);

        // THEN
        assertNotNull(response);
        verify(alertThresholdService).updateThreshold(eq(id), any(AlertThresholdRequestDto.class));
    }

    @Test
    @DisplayName("updateThreshold: PROFESSOR is rejected with PermissionDeniedException")
    void updateThreshold_professor_isDenied() {
        // GIVEN
        authenticateAs("PROFESSOR");
        final UUID id = UUID.randomUUID();
        final AlertThresholdRequestDto request = AlertThresholdRequestDto.builder()
                .indicator(AlertIndicator.FAILURE_RATE)
                .build();

        // WHEN
        final Executable action = () -> controller.updateThreshold(id, request);

        // THEN
        assertThrows(PermissionDeniedException.class, action);
        verifyNoInteractions(alertThresholdService);
    }

    @Test
    @DisplayName("updateThreshold: STUDENT is rejected with PermissionDeniedException")
    void updateThreshold_student_isDenied() {
        // GIVEN
        authenticateAs("STUDENT");
        final UUID id = UUID.randomUUID();
        final AlertThresholdRequestDto request = AlertThresholdRequestDto.builder()
                .indicator(AlertIndicator.FAILURE_RATE)
                .build();

        // WHEN
        final Executable action = () -> controller.updateThreshold(id, request);

        // THEN
        assertThrows(PermissionDeniedException.class, action);
        verifyNoInteractions(alertThresholdService);
    }

    @Test
    @DisplayName("updateThreshold: anonymous caller is rejected")
    void updateThreshold_anonymous_isDenied() {
        // GIVEN
        GatewayIdentityTestSupport.clear();
        final UUID id = UUID.randomUUID();
        final AlertThresholdRequestDto request = AlertThresholdRequestDto.builder()
                .indicator(AlertIndicator.FAILURE_RATE)
                .build();

        // WHEN
        final Executable action = () -> controller.updateThreshold(id, request);

        // THEN
        assertThrows(Exception.class, action);
        verifyNoInteractions(alertThresholdService);
    }

    @Test
    @DisplayName("deleteThreshold: ADMIN is authorized")
    void deleteThreshold_admin_isAllowed() {
        // GIVEN
        authenticateAs("ADMIN");
        final UUID id = UUID.randomUUID();

        // WHEN
        final ResponseEntity<Void> response = controller.deleteThreshold(id);

        // THEN
        assertNotNull(response);
        assertEquals(HttpStatus.NO_CONTENT, response.getStatusCode());
        verify(alertThresholdService).deleteThreshold(id);
    }

    @Test
    @DisplayName("deleteThreshold: PROFESSOR is rejected with PermissionDeniedException")
    void deleteThreshold_professor_isDenied() {
        // GIVEN
        authenticateAs("PROFESSOR");
        final UUID id = UUID.randomUUID();

        // WHEN
        final Executable action = () -> controller.deleteThreshold(id);

        // THEN
        assertThrows(PermissionDeniedException.class, action);
        verifyNoInteractions(alertThresholdService);
    }
}
