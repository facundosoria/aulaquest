package ar.edu.utn.frc.tup.p4.administration.controllers;

import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.CourseParameterDefaultDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ValidateParameterRequestDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ValidationResult;
import ar.edu.utn.frc.tup.p4.administration.services.CourseParameterService;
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
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Tests method security (@PreAuthorize) for {@link CourseParameterController} (S3-05).
 */
@Tag("security")
@Tag("unit")
@SpringJUnitConfig(CourseParameterControllerSecurityTest.TestConfig.class)
class CourseParameterControllerSecurityTest {

    @Configuration
    @EnableMethodSecurity
    @Import(AuthzSecurityTestConfiguration.class)
    static class TestConfig {

        @Bean
        public CourseParameterService courseParameterService() {
            return Mockito.mock(CourseParameterService.class);
        }

        @Bean
        public CourseParameterController courseParameterController(CourseParameterService courseParameterService) {
            return new CourseParameterController(courseParameterService);
        }
    }

    @Autowired
    private CourseParameterController controller;

    @Autowired
    private CourseParameterService courseParameterService;

    @BeforeEach
    void resetMock() {
        Mockito.reset(courseParameterService);
    }

    @AfterEach
    void clearSecurityContext() {
        GatewayIdentityTestSupport.clear();
    }

    private void authenticateWith(String... authorities) {
        GatewayIdentityTestSupport.authenticateWith(authorities);
    }

    private ValidateParameterRequestDto request() {
        return ValidateParameterRequestDto.builder().value(5).build();
    }

    @Test
    @DisplayName("getCourseDefaults allows ADMIN")
    void getCourseDefaults_adminRole_allows() {
        // GIVEN
        authenticateWith("ROLE_ADMIN");
        when(courseParameterService.getCourseDefaults()).thenReturn(List.of());

        // WHEN
        Executable call = () -> controller.getCourseDefaults(null);

        // THEN
        assertDoesNotThrow(call);
        verify(courseParameterService).getCourseDefaults();
    }

    @Test
    @DisplayName("getCourseDefaults allows PROFESSOR")
    void getCourseDefaults_professorRole_allows() {
        // GIVEN
        authenticateWith("ROLE_PROFESSOR");
        when(courseParameterService.getCourseDefaults()).thenReturn(List.of());

        // WHEN
        Executable call = () -> controller.getCourseDefaults(null);

        // THEN
        assertDoesNotThrow(call);
    }

    @Test
    @DisplayName("getCourseDefaults allows MS with backoffice.parameters.read")
    void getCourseDefaults_serviceWithReadScope_allows() {
        // GIVEN
        authenticateWith("ROLE_MS", "backoffice.parameters.read");
        when(courseParameterService.getCourseDefaults()).thenReturn(List.of());

        // WHEN
        Executable call = () -> controller.getCourseDefaults(null);

        // THEN
        assertDoesNotThrow(call);
    }

    @Test
    @DisplayName("getCourseDefaults denies STUDENT")
    void getCourseDefaults_studentRole_throwsAccessDenied() {
        // GIVEN
        authenticateWith("ROLE_STUDENT");

        // WHEN
        Executable call = () -> controller.getCourseDefaults(null);

        // THEN
        assertThrows(AccessDeniedException.class, call);
        verifyNoInteractions(courseParameterService);
    }

    @Test
    @DisplayName("getCourseDefaults denies MS without read scope")
    void getCourseDefaults_serviceWithoutScope_throwsAccessDenied() {
        // GIVEN
        authenticateWith("ROLE_MS");

        // WHEN
        Executable call = () -> controller.getCourseDefaults(null);

        // THEN
        assertThrows(AccessDeniedException.class, call);
        verifyNoInteractions(courseParameterService);
    }

    @Test
    @DisplayName("getCourseDefault allows ADMIN")
    void getCourseDefault_adminRole_allows() {
        // GIVEN
        authenticateWith("ROLE_ADMIN");
        when(courseParameterService.getCourseDefault("PAR-12")).thenReturn(new CourseParameterDefaultDto());

        // WHEN
        Executable call = () -> controller.getCourseDefault("PAR-12");

        // THEN
        assertDoesNotThrow(call);
        verify(courseParameterService).getCourseDefault("PAR-12");
    }

    @Test
    @DisplayName("getCourseDefault allows MS with backoffice.parameters.read")
    void getCourseDefault_serviceWithReadScope_allows() {
        // GIVEN
        authenticateWith("ROLE_MS", "backoffice.parameters.read");
        when(courseParameterService.getCourseDefault("PAR-12")).thenReturn(new CourseParameterDefaultDto());

        // WHEN
        Executable call = () -> controller.getCourseDefault("PAR-12");

        // THEN
        assertDoesNotThrow(call);
    }

    @Test
    @DisplayName("getCourseDefault allows PROFESSOR")
    void getCourseDefault_professorRole_allows() {
        // GIVEN
        authenticateWith("ROLE_PROFESSOR");
        when(courseParameterService.getCourseDefault("PAR-12")).thenReturn(new CourseParameterDefaultDto());

        // WHEN
        Executable call = () -> controller.getCourseDefault("PAR-12");

        // THEN
        assertDoesNotThrow(call);
    }

    @Test
    @DisplayName("getCourseDefault allows MS with legacy SCOPE_READ_PARAMS")
    void getCourseDefault_serviceWithLegacyScope_allows() {
        // GIVEN
        authenticateWith("ROLE_MS", "SCOPE_READ_PARAMS");
        when(courseParameterService.getCourseDefault("PAR-12")).thenReturn(new CourseParameterDefaultDto());

        // WHEN
        Executable call = () -> controller.getCourseDefault("PAR-12");

        // THEN
        assertDoesNotThrow(call);
    }

    @Test
    @DisplayName("getCourseDefault denies MS without read scope")
    void getCourseDefault_serviceWithoutScope_throwsAccessDenied() {
        // GIVEN
        authenticateWith("ROLE_MS");

        // WHEN
        Executable call = () -> controller.getCourseDefault("PAR-12");

        // THEN
        assertThrows(AccessDeniedException.class, call);
        verifyNoInteractions(courseParameterService);
    }

    @Test
    @DisplayName("getCourseDefault denies STUDENT")
    void getCourseDefault_studentRole_throwsAccessDenied() {
        // GIVEN
        authenticateWith("ROLE_STUDENT");

        // WHEN
        Executable call = () -> controller.getCourseDefault("PAR-12");

        // THEN
        assertThrows(AccessDeniedException.class, call);
        verifyNoInteractions(courseParameterService);
    }

    @Test
    @DisplayName("validate allows MS with backoffice.parameters.read")
    void validate_serviceWithReadScope_allows() {
        // GIVEN
        authenticateWith("ROLE_MS", "backoffice.parameters.read");
        when(courseParameterService.validateCourseOverride("PAR-12", 5)).thenReturn(ValidationResult.valid(1));

        // WHEN
        Executable call = () -> controller.validate("PAR-12", request());

        // THEN
        assertDoesNotThrow(call);
        verify(courseParameterService).validateCourseOverride("PAR-12", 5);
    }

    @Test
    @DisplayName("validate allows MS with legacy SCOPE_READ_PARAMS")
    void validate_serviceWithLegacyScope_allows() {
        // GIVEN
        authenticateWith("ROLE_MS", "SCOPE_READ_PARAMS");
        when(courseParameterService.validateCourseOverride("PAR-12", 5)).thenReturn(ValidationResult.valid(1));

        // WHEN
        Executable call = () -> controller.validate("PAR-12", request());

        // THEN
        assertDoesNotThrow(call);
    }

    @Test
    @DisplayName("validate denies MS without read scope")
    void validate_serviceWithoutScope_throwsAccessDenied() {
        // GIVEN
        authenticateWith("ROLE_MS");

        // WHEN
        Executable call = () -> controller.validate("PAR-12", request());

        // THEN
        assertThrows(AccessDeniedException.class, call);
        verifyNoInteractions(courseParameterService);
    }

    @Test
    @DisplayName("validate allows ADMIN because the panel validates before it saves")
    void validate_adminRole_allows() {
        // GIVEN
        authenticateWith("ROLE_ADMIN");
        when(courseParameterService.validateCourseOverride("PAR-12", 5)).thenReturn(ValidationResult.valid(1));

        // WHEN
        Executable call = () -> controller.validate("PAR-12", request());

        // THEN
        assertDoesNotThrow(call);
        verify(courseParameterService).validateCourseOverride("PAR-12", 5);
    }

    @Test
    @DisplayName("validate allows PROFESSOR")
    void validate_professorRole_allows() {
        // GIVEN
        authenticateWith("ROLE_PROFESSOR");
        when(courseParameterService.validateCourseOverride("PAR-12", 5)).thenReturn(ValidationResult.valid(1));

        // WHEN
        Executable call = () -> controller.validate("PAR-12", request());

        // THEN
        assertDoesNotThrow(call);
        verify(courseParameterService).validateCourseOverride("PAR-12", 5);
    }

    @Test
    @DisplayName("validate denies STUDENT")
    void validate_studentRole_throwsAccessDenied() {
        // GIVEN
        authenticateWith("ROLE_STUDENT");

        // WHEN
        Executable call = () -> controller.validate("PAR-12", request());

        // THEN
        assertThrows(AccessDeniedException.class, call);
        verifyNoInteractions(courseParameterService);
    }
}
