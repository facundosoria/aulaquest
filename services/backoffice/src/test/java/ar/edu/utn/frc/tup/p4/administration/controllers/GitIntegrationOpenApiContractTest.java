package ar.edu.utn.frc.tup.p4.administration.controllers;

import ar.edu.utn.frc.tup.p4.administration.dtos.gitintegration.StartInstallationRequestDto;
import io.swagger.v3.oas.annotations.Operation;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.web.bind.annotation.RequestHeader;

import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Freezes the OpenAPI documentation of the optional installation body: only the
 * relative return_path is authoritative, and the legacy GitHub organization is
 * ignored as a tenant source.
 */
@Tag("unit")
@DisplayName("OpenAPI contract for GitIntegrationController")
class GitIntegrationOpenApiContractTest {

    /** Endpoint that starts the installation. */
    private static final Method START_INSTALLATION = startInstallationMethod();

    /** Public GitHub setup callback. */
    private static final Method CALLBACK = callbackMethod();

    private static Method startInstallationMethod() {
        return Arrays.stream(GitIntegrationController.class.getDeclaredMethods())
                .filter(method -> "startInstallation".equals(method.getName()))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("Missing startInstallation"));
    }

    private static Method callbackMethod() {
        try {
            return GitIntegrationCallbackController.class.getMethod("callback",
                    String.class, String.class, String.class);
        } catch (NoSuchMethodException exception) {
            throw new IllegalStateException(exception);
        }
    }

    @Test
    @DisplayName("callback documents the 302 forward to the course callback")
    void callback_documentsCourseForward() {
        // GIVEN the operation declared on the callback
        // WHEN the Swagger annotation is resolved the same way springdoc does
        Operation operation = AnnotatedElementUtils.findMergedAnnotation(CALLBACK, Operation.class);

        // THEN the dispatch to the other service is documented without changing the public contract
        assertThat(operation).isNotNull();
        assertThat(operation.description()).contains("another service", "302", "course callback",
                "state", "installation_id", "setup_action");
    }

    @Test
    @DisplayName("startInstallation documents the optional return_path and the ignored legacy organization")
    void startInstallation_documentsOptionalReturnPath() {
        // GIVEN the operation declared on the endpoint
        // WHEN
        Operation operation = AnnotatedElementUtils.findMergedAnnotation(START_INSTALLATION, Operation.class);

        // THEN
        assertThat(operation).isNotNull();
        assertThat(operation.description()).contains("return_path", "relative", "organization", "ignored");
        assertThat(StartInstallationRequestDto.class.getDeclaredFields())
                .extracting(field -> field.getName())
                .containsExactlyInAnyOrder("organization", "returnPath");
    }

    @Test
    @DisplayName("startInstallation binds the optional body but never a free tenant")
    void startInstallation_bindsOnlyOptions() {
        // GIVEN
        Parameter[] parameters = START_INSTALLATION.getParameters();

        // WHEN / THEN the actor header and the optional request body reach the controller
        assertThat(parameters).hasSize(2);
        assertThat(parameters[0].isAnnotationPresent(RequestHeader.class)).isTrue();
        assertThat(Arrays.stream(parameters[1].getAnnotations())
                .map(annotation -> annotation.annotationType().getName()))
                .contains("org.springframework.web.bind.annotation.RequestBody");
        assertThat(StartInstallationRequestDto.class.getDeclaredFields())
                .extracting(field -> field.getName())
                .containsExactlyInAnyOrder("organization", "returnPath");
    }
}
