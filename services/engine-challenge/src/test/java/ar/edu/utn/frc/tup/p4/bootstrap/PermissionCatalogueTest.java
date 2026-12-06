package ar.edu.utn.frc.tup.p4.bootstrap;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.Application;
import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.RestController;

/**
 * Pins the person permissions the engine declares in Compose: exactly the agreed
 * codes of the Identity adoption package, sensitive only where a reversal or a
 * purge happens, and every person route still closed to services by method security.
 */
class PermissionCatalogueTest {

    private static final Set<String> CATALOGUE = Set.of(
            "engine-challenge.challenge.read", "engine-challenge.challenge.write",
            "engine-challenge.challenge.copy",
            "engine-challenge.attempt.read", "engine-challenge.attempt-history.read",
            "engine-challenge.attempt.write", "engine-challenge.attempt.grade",
            "engine-challenge.attempt.annul", "engine-challenge.attempt.reverse",
            "engine-challenge.my-attempt.read", "engine-challenge.course-attempt.read",
            "engine-challenge.attempt-queue.read", "engine-challenge.node-attempt.read",
            "engine-challenge.progress.read", "engine-challenge.grade-roster.read", "engine-challenge.grade.read",
            "engine-challenge.outbox.read", "engine-challenge.outbox.purge",
            "engine-challenge.grade-revision.admin");

    private static final Set<String> SENSITIVE = Set.of(
            "engine-challenge.attempt.reverse", "engine-challenge.outbox.purge");

    /** Roles that hold each permission today: the role to permission table of the pull request. */
    static final Map<String, Set<String>> ROLES_OF = Map.ofEntries(
            Map.entry("engine-challenge.challenge.read", Set.of("PROFESSOR", "ADMIN", "GESTOR")),
            Map.entry("engine-challenge.challenge.write", Set.of("PROFESSOR", "ADMIN", "GESTOR")),
            Map.entry("engine-challenge.challenge.copy", Set.of("PROFESSOR", "ADMIN", "GESTOR")),
            Map.entry("engine-challenge.attempt.read", Set.of("STUDENT", "PROFESSOR", "ADMIN")),
            Map.entry("engine-challenge.attempt-history.read", Set.of("STUDENT", "PROFESSOR", "ADMIN", "GESTOR")),
            Map.entry("engine-challenge.attempt.write", Set.of("STUDENT")),
            Map.entry("engine-challenge.attempt.grade", Set.of("PROFESSOR", "ADMIN")),
            Map.entry("engine-challenge.attempt.annul", Set.of("PROFESSOR", "ADMIN")),
            Map.entry("engine-challenge.attempt.reverse", Set.of("PROFESSOR", "ADMIN")),
            Map.entry("engine-challenge.my-attempt.read", Set.of("STUDENT")),
            Map.entry("engine-challenge.course-attempt.read", Set.of("PROFESSOR", "ADMIN", "GESTOR")),
            Map.entry("engine-challenge.attempt-queue.read", Set.of("PROFESSOR", "ADMIN", "GESTOR")),
            Map.entry("engine-challenge.node-attempt.read", Set.of("STUDENT", "PROFESSOR", "ADMIN", "GESTOR")),
            Map.entry("engine-challenge.progress.read", Set.of("STUDENT", "PROFESSOR", "ADMIN", "GESTOR")),
            Map.entry("engine-challenge.grade-roster.read", Set.of("PROFESSOR", "ADMIN", "GESTOR")),
            Map.entry("engine-challenge.grade.read", Set.of("STUDENT", "PROFESSOR", "ADMIN", "GESTOR")),
            Map.entry("engine-challenge.outbox.read", Set.of("ADMIN")),
            Map.entry("engine-challenge.outbox.purge", Set.of("ADMIN")),
            Map.entry("engine-challenge.grade-revision.admin", Set.of("ADMIN")));

    @Test
    void everyRouteKeepsTheRolesItsPermissionStandsFor() throws Exception {
        for (Method method : guarded()) {
            RequirePermission permission = method.getAnnotation(RequirePermission.class);
            assertThat(Set.of(permission.legacyRoles())).as("legacy roles of %s", method)
                    .isEqualTo(ROLES_OF.get(permission.value()));
        }
    }

    @Test
    void eachRoleHoldsTheAgreedNumberOfPermissions() {
        Map<String, Long> perRole = ROLES_OF.values().stream().flatMap(Set::stream)
                .collect(Collectors.groupingBy(role -> role, Collectors.counting()));

        assertThat(perRole).containsExactlyInAnyOrderEntriesOf(
                Map.of("STUDENT", 7L, "PROFESSOR", 14L, "GESTOR", 10L, "ADMIN", 17L));
    }

    /**
     * Permissions a role gets by default in Compose, before any ALLOW or DENY.
     * @param role legacy role
     * @return its permissions
     */
    static Set<String> permissionsOf(String role) {
        return ROLES_OF.entrySet().stream().filter(entry -> entry.getValue().contains(role))
                .map(Map.Entry::getKey).collect(Collectors.toSet());
    }

    @Test
    void theRoutesDeclareExactlyTheAgreedCatalogue() throws Exception {
        Set<String> declared = guarded().stream().map(method -> method.getAnnotation(RequirePermission.class).value())
                .collect(Collectors.toCollection(TreeSet::new));

        assertThat(declared).containsExactlyInAnyOrderElementsOf(CATALOGUE);
    }

    @Test
    void onlyReversalsAndPurgesAreSensitive() throws Exception {
        Set<String> sensitive = guarded().stream().map(method -> method.getAnnotation(RequirePermission.class))
                .filter(RequirePermission::sensitive).map(RequirePermission::value).collect(Collectors.toSet());

        assertThat(sensitive).isEqualTo(SENSITIVE);
    }

    @Test
    void everyPermissionKeepsTheLegacyRolesAndAMethodSecurityGate() throws Exception {
        for (Method method : guarded()) {
            assertThat(method.getAnnotation(RequirePermission.class).legacyRoles())
                    .as("legacy roles of %s", method).isNotEmpty();
            assertThat(method.getAnnotation(PreAuthorize.class))
                    .as("services must stay out of %s", method).isNotNull();
        }
    }

    private static List<Method> guarded() throws ClassNotFoundException {
        ClassPathScanningCandidateComponentProvider scanner = new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new AnnotationTypeFilter(RestController.class));
        List<Method> methods = new ArrayList<>();
        for (var candidate : scanner.findCandidateComponents(Application.class.getPackageName())) {
            for (Method method : Class.forName(candidate.getBeanClassName()).getDeclaredMethods()) {
                RequirePermission permission = method.getAnnotation(RequirePermission.class);
                if (permission != null && permission.legacyRoles().length > 0) {
                    methods.add(method);
                }
            }
        }
        return methods;
    }
}
