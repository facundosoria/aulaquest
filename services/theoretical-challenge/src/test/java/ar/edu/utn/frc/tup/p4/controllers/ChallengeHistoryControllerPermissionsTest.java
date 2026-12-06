package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.security.Permissions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.prepost.PreAuthorize;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Matriz endpoint -> permiso -> roles de plataforma de los endpoints del historial del cuestionario.
 *
 * <p>Es lo que se declara en el registro de la plataforma ({@code default_packs}): si una ruta cambia de
 * permiso o de roles, este test avisa antes de que el registro y el servicio queden desparejos.</p>
 */
class ChallengeHistoryControllerPermissionsTest {

    private static final Map<String, Expected> MATRIX = Map.of(
            "history", new Expected(Permissions.CONTENT_READ,
                    List.of(Permissions.PROFESSOR, Permissions.GESTOR, Permissions.ADMIN)),
            "restore", new Expected(Permissions.CONTENT_WRITE, List.of(Permissions.PROFESSOR, Permissions.GESTOR)),
            "impact", new Expected(Permissions.CONTENT_WRITE,
                    List.of(Permissions.PROFESSOR, Permissions.GESTOR)),
            "deactivationCheck", new Expected(Permissions.CONTENT_READ,
                    List.of(Permissions.PROFESSOR, Permissions.GESTOR, Permissions.ADMIN)));

    @Test
    @DisplayName("Cada endpoint del historial pide una persona y el permiso con los roles de la matriz")
    void everyEndpointDeclaresItsPermission() {
        final List<Method> endpoints = Arrays.stream(ChallengeHistoryController.class.getDeclaredMethods())
                .filter(method -> method.isAnnotationPresent(RequirePermission.class)).toList();

        assertThat(endpoints).extracting(Method::getName).containsExactlyInAnyOrderElementsOf(MATRIX.keySet());
        for (final Method endpoint : endpoints) {
            final Expected expected = MATRIX.get(endpoint.getName());
            final RequirePermission required = endpoint.getAnnotation(RequirePermission.class);
            assertThat(endpoint.getAnnotation(PreAuthorize.class).value()).as(endpoint.getName())
                    .isEqualTo(Permissions.PERSON);
            assertThat(required.value()).as(endpoint.getName()).isEqualTo(expected.permission());
            assertThat(required.legacyRoles()).as(endpoint.getName())
                    .containsExactlyInAnyOrderElementsOf(expected.roles());
        }
    }

    @Test
    @DisplayName("Escribir lo permiten solo PROFESSOR y GESTOR, y ningun endpoint deja entrar a un STUDENT")
    void writesNeverIncludeAdminOrStudent() {
        MATRIX.values().stream().filter(expected -> expected.permission().equals(Permissions.CONTENT_WRITE))
                .forEach(expected -> assertThat(expected.roles())
                        .containsExactlyInAnyOrder(Permissions.PROFESSOR, Permissions.GESTOR));
        MATRIX.values().forEach(expected -> assertThat(expected.roles()).doesNotContain("STUDENT"));
    }

    private record Expected(String permission, List<String> roles) {
    }
}
