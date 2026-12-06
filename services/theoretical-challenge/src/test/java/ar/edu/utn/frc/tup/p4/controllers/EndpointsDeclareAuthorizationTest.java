package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * HU18: un endpoint sin {@code @PreAuthorize} queda abierto a cualquier principal autenticado,
 * incluido otro microservicio con su token. Este test falla si alguien agrega uno sin declarar
 * quien puede llamarlo; el mensaje nombra el controller y el metodo.
 *
 * <p>Las rutas publicas a proposito van en {@link #PUBLIC}.</p>
 *
 * <p>HU112: a person endpoint declares {@code @RequirePermission} and a service endpoint keeps its
 * {@code @PreAuthorize} with {@code ROLE_MS} and scope. A person endpoint must not keep a role
 * {@code @PreAuthorize} next to its permission: in {@code on} mode it would keep restricting by role.</p>
 */
class EndpointsDeclareAuthorizationTest {

    /** Endpoints anonimos a proposito: cuelgan de {@code app.api.public-path}. */
    private static final Set<String> PUBLIC = Set.of("PingController.pong");

    /** HU112: a person-role rule, which a permission endpoint must not keep. */
    private static final String ROLE_RULE = ".*hasRole\\('(PROFESSOR|STUDENT|ADMIN|GESTOR)'\\).*";

    @Test
    @DisplayName("HU18/HU112: todo endpoint declara @PreAuthorize o @RequirePermission, salvo los publicos a proposito")
    void everyEndpointDeclaresWhoCanCallIt() throws ClassNotFoundException {
        final ClassPathScanningCandidateComponentProvider scanner = new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new AnnotationTypeFilter(RestController.class));
        final List<String> open = new ArrayList<>();
        for (final var candidate : scanner.findCandidateComponents("ar.edu.utn.frc.tup.p4")) {
            final Class<?> controller = Class.forName(candidate.getBeanClassName());
            if (isTestFixture(controller)) {
                continue;
            }
            for (final Method method : controller.getDeclaredMethods()) {
                final String name = controller.getSimpleName() + "." + method.getName();
                if (AnnotatedElementUtils.hasAnnotation(method, RequestMapping.class)
                        && !method.isAnnotationPresent(PreAuthorize.class)
                        && !method.isAnnotationPresent(RequirePermission.class)
                        && !PUBLIC.contains(name)) {
                    open.add(name);
                }
            }
        }
        assertThat(open).as("endpoints sin @PreAuthorize ni @RequirePermission").isEmpty();
    }

    @Test
    @DisplayName("HU112: ningun endpoint conserva un @PreAuthorize de rol de persona; solo principal.user o MS")
    void permissionEndpointsDoNotKeepARoleRule() throws ClassNotFoundException {
        final ClassPathScanningCandidateComponentProvider scanner = new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new AnnotationTypeFilter(RestController.class));
        final List<String> doubled = new ArrayList<>();
        for (final var candidate : scanner.findCandidateComponents("ar.edu.utn.frc.tup.p4")) {
            final Class<?> controller = Class.forName(candidate.getBeanClassName());
            for (final Method method : controller.getDeclaredMethods()) {
                final PreAuthorize role = method.getAnnotation(PreAuthorize.class);
                if (role != null && role.value().matches(ROLE_RULE)) {
                    doubled.add(controller.getSimpleName() + "." + method.getName() + " -> " + role.value());
                }
            }
        }
        assertThat(doubled).as("endpoints de persona que todavia deciden por rol").isEmpty();
    }

    /** Los controllers que arman los tests para ejercitar filtros no son parte del API. */
    private static boolean isTestFixture(final Class<?> controller) {
        return controller.getProtectionDomain().getCodeSource().getLocation().getPath().contains("test-classes");
    }
}
