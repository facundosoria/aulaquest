package com.utn.tpi.roadmap;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import com.utn.tpi.roadmap.services.RoadmapAuthorizationService;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.web.bind.annotation.RestController;

/**
 * Every permission code of the service carries exactly one role set, and that set is the one develop
 * allowed for the endpoints that use the code.
 */
class DevelopRolesParityTest {

    /** Only services reach the gate, so it has no human role set to compare with develop. */
    private static final Set<String> SERVICE_ONLY = Set.of("GateController.eligibility",
            "RobotSkinController.equippedOf", "RobotSkinController.equipFor");

    private static final Set<String> STAFF = Set.of("ADMIN", "GESTOR", "PROFESSOR");
    private static final Set<String> ALL = Set.of("STUDENT", "ADMIN", "GESTOR", "PROFESSOR");
    private static final Set<String> ADMIN_PROFESSOR = Set.of("ADMIN", "PROFESSOR");

    private static final Set<String> ADMIN_GESTOR = Set.of("ADMIN", "GESTOR");
    private static final Set<String> ADMIN_ONLY = Set.of("ADMIN");
    private static final Set<String> STUDENT_ONLY = Set.of("STUDENT");
    private static final Set<String> STUDENT_ADMIN = Set.of("STUDENT", "ADMIN");

    private static final Map<String, Set<String>> DEVELOP_ROLES = Map.ofEntries(
            Map.entry("roadmap.avatar.read", STUDENT_ONLY),
            Map.entry("roadmap.avatar.write", STUDENT_ONLY),
            Map.entry("roadmap.badges.read", STAFF),
            Map.entry("roadmap.badges.write", STAFF),
            Map.entry("roadmap.challenge-pool.read", STAFF),
            Map.entry("roadmap.challenge-window.read", ADMIN_PROFESSOR),
            Map.entry("roadmap.cohort-admin.read", ADMIN_ONLY),
            Map.entry("roadmap.cohort-progress.read", ALL),
            Map.entry("roadmap.cohort.read", ADMIN_GESTOR),
            Map.entry("roadmap.cohort.write", ADMIN_GESTOR),
            Map.entry("roadmap.course-roadmaps.read", ALL),
            Map.entry("roadmap.course-roadmaps.write", STAFF),
            Map.entry("roadmap.dashboard.read", STAFF),
            Map.entry("roadmap.graph-tools.read", STAFF),
            Map.entry("roadmap.graph.read", ALL),
            Map.entry("roadmap.graph.write", STAFF),
            Map.entry("roadmap.maintenance.write", ADMIN_ONLY),
            Map.entry("roadmap.mentor.read", ALL),
            Map.entry("roadmap.mentor.write", STAFF),
            Map.entry("roadmap.robot-skin.write", STUDENT_ONLY),
            Map.entry("roadmap.ranking.read", ALL),
            Map.entry("roadmap.ranking-settings.write", Set.of("PROFESSOR")),
            Map.entry("roadmap.student-progress.read", STUDENT_ONLY),
            Map.entry("roadmap.student-progress.write", STUDENT_ADMIN),
            Map.entry("roadmap.students-progress.read", ADMIN_PROFESSOR));

    @Test
    void everyCodeCarriesOneRoleSetEqualToDevelop() throws ClassNotFoundException {
        Map<String, List<String>> rolesByCode = new HashMap<>();
        List<String> sources = new ArrayList<>();
        for (Class<?> type : annotatedClasses()) {
            for (Method method : type.getDeclaredMethods()) {
                RequirePermission permission = method.getAnnotation(RequirePermission.class);
                String source = type.getSimpleName() + "." + method.getName();
                if (permission != null && !SERVICE_ONLY.contains(source)) {
                    sources.add(source);
                    rolesByCode.computeIfAbsent(permission.value(), key -> new ArrayList<>())
                            .add(new TreeSet<>(Arrays.asList(permission.legacyRoles())).toString());
                }
            }
        }

        assertThat(sources).isNotEmpty();
        rolesByCode.forEach((code, roleSets) -> {
            assertThat(DEVELOP_ROLES).as("catalogued code " + code).containsKey(code);
            assertThat(roleSets.stream().distinct().toList()).as("one role set for " + code).hasSize(1);
            assertThat(roleSets.get(0)).as("roles of " + code)
                    .isEqualTo(new TreeSet<>(DEVELOP_ROLES.get(code)).toString());
        });
    }

    @Test
    void authorizationServiceMarkersKeepDevelopRoles() throws NoSuchMethodException {
        assertMarker("requireBadgeRead", "roadmap.badges.read", STAFF);
        assertMarker("requireStudentsProgressRead", "roadmap.students-progress.read", ADMIN_PROFESSOR);
        assertMarker("requireDashboardRead", "roadmap.dashboard.read", STAFF);
        assertMarker("requireStudentProgressRead", "roadmap.student-progress.read", STUDENT_ONLY);
        assertMarker("requireChallengeWindowRead", "roadmap.challenge-window.read", ADMIN_PROFESSOR);
        assertMarker("requireCohortReader", "roadmap.cohort.read", ADMIN_GESTOR);
        assertMarker("requireCohortManager", "roadmap.cohort.write", ADMIN_GESTOR);
        assertMarker("requireCohortAdmin", "roadmap.cohort-admin.read", ADMIN_ONLY);
    }

    private static void assertMarker(String method, String code, Set<String> roles) throws NoSuchMethodException {
        RequirePermission permission = RoadmapAuthorizationService.class.getMethod(method)
                .getAnnotation(RequirePermission.class);
        assertThat(permission.value()).isEqualTo(code);
        assertThat(Set.of(permission.legacyRoles())).isEqualTo(roles);
    }

    private static List<Class<?>> annotatedClasses() throws ClassNotFoundException {
        ClassPathScanningCandidateComponentProvider scanner = new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new AnnotationTypeFilter(RestController.class));
        List<Class<?>> types = new ArrayList<>();
        for (BeanDefinition definition : scanner.findCandidateComponents("com.utn.tpi.roadmap.controllers")) {
            types.add(Class.forName(definition.getBeanClassName()));
        }
        types.add(RoadmapAuthorizationService.class);
        return types;
    }
}
