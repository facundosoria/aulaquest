package ar.edu.utn.frc.tup.p4.community.shared.security;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.util.ClassUtils;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class CommunityPermissionRoleContractTest {

    private static final String BASE_PACKAGE = "ar.edu.utn.frc.tup.p4.community";
    private static final String PRIVATE_PATH = "${app.api.private-path";

    /**
     * Gateway roles never decide cohort routes: PROFESSOR, GESTOR and STUDENT_MODERATOR are cohort roles, so
     * with AUTHZ_MODE=off the decision stays in CohortPermissionService exactly as in develop.
     */
    private static final Set<String> EXPECTED_CODES = Set.of(
            "community.answer.write", "community.audit.read", "community.author.read", "community.cohort.read",
            "community.comment.write", "community.content.hide", "community.content.moderate",
            "community.forum.write", "community.moderator.read", "community.moderator.write",
            "community.post.read", "community.post.write", "community.report.read", "community.report.resolve",
            "community.report.write", "community.vote.write");

    @Test
    void permissionAnnotationsDoNotCompareCohortRolesWithGatewayRoles() {
        final Set<String> seenCodes = new HashSet<>();
        for (final Class<?> controller : controllers()) {
            for (final Method method : controller.getDeclaredMethods()) {
                final RequirePermission permission = method.getAnnotation(RequirePermission.class);
                if (permission == null) {
                    continue;
                }
                seenCodes.add(permission.value());
                assertThat(permission.legacyRoles())
                        .as("legacy roles for %s.%s", controller.getSimpleName(), method.getName())
                        .isEmpty();
            }
        }
        assertThat(seenCodes).isEqualTo(EXPECTED_CODES);
    }

    /** Gateway and JWKS diagnostics are not business routes and stay guarded only by authentication. */
    private static final Set<String> DIAGNOSTIC_ROUTES = Set.of(
            "GatewayDiagnosticsController.whoami", "GatewayDiagnosticsController.internal",
            "JwksStatusController.status");

    /** Admin management routes are platform administration routes guarded by the ADMIN gateway role. */
    private static final Set<String> ADMIN_ROUTES = Set.of(
            "AdminCommunityController.list", "AdminCommunityController.get",
            "AdminCommunityController.updateStatus", "AdminCommunityController.reprovision");

    @Test
    void everyPrivateRouteRequiresAPermission() {
        final List<String> unguarded = new ArrayList<>();
        for (final Class<?> controller : controllers()) {
            for (final Method method : controller.getDeclaredMethods()) {
                final String route = controller.getSimpleName() + "." + method.getName();
                if (isPrivateRoute(controller, method)
                        && !method.isAnnotationPresent(RequirePermission.class)
                        && !DIAGNOSTIC_ROUTES.contains(route)
                        && !ADMIN_ROUTES.contains(route)) {
                    unguarded.add(route);
                }
            }
        }
        assertThat(unguarded).isEmpty();
    }

    @Test
    void adminRoutesAreGuardedByAdminRole() {
        for (final Class<?> controller : controllers()) {
            if ("AdminCommunityController".equals(controller.getSimpleName())) {
                final org.springframework.security.access.prepost.PreAuthorize preAuthorize =
                        controller.getAnnotation(org.springframework.security.access.prepost.PreAuthorize.class);
                assertThat(preAuthorize).isNotNull();
                assertThat(preAuthorize.value()).contains("hasRole('ADMIN')");
            }
        }
    }

    private static boolean isPrivateRoute(final Class<?> controller, final Method method) {
        final RequestMapping methodMapping = AnnotatedElementUtils.findMergedAnnotation(method, RequestMapping.class);
        if (methodMapping == null) {
            return false;
        }
        final RequestMapping classMapping =
                AnnotatedElementUtils.findMergedAnnotation(controller, RequestMapping.class);
        final List<String> paths = new ArrayList<>(List.of(methodMapping.path()));
        if (classMapping != null) {
            paths.addAll(List.of(classMapping.path()));
        }
        return paths.stream().anyMatch(path -> path.startsWith(PRIVATE_PATH));
    }

    private static List<Class<?>> controllers() {
        final ClassPathScanningCandidateComponentProvider scanner =
                new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new AnnotationTypeFilter(RestController.class));
        final List<Class<?>> controllers = new ArrayList<>();
        for (final BeanDefinition candidate : scanner.findCandidateComponents(BASE_PACKAGE)) {
            controllers.add(ClassUtils.resolveClassName(candidate.getBeanClassName(), null));
        }
        assertThat(controllers).as("scanned controllers").hasSizeGreaterThan(20);
        return controllers;
    }
}
