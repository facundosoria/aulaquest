package com.utn.tpi.roadmap.services;

import ar.edu.utn.frc.tup.p4.authz.PermissionDeniedException;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.support.TestOrganization;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Guardas de {@link RoadmapAuthorizationService} sobre el bean real (con el aspecto de
 * {@code @RequirePermission} activo): cada guarda deja pasar exactamente los roles que declara y
 * rechaza el resto. En los tests de controller este servicio siempre está mockeado, así que nada
 * más verifica que los roles de cada guarda sean los correctos.
 */
@SpringBootTest
class RoadmapAuthorizationServiceTest {

    private static final Set<String> HUMAN_ROLES =
            Set.of(Roles.STUDENT, Roles.ADMIN, Roles.GESTOR, Roles.COURSE_PROFESSOR);

    private static final Set<String> ALL = HUMAN_ROLES;

    private static final Set<String> STAFF = Set.of(Roles.ADMIN, Roles.GESTOR, Roles.COURSE_PROFESSOR);

    private static final Set<String> ADMIN_PROFESSOR = Set.of(Roles.ADMIN, Roles.COURSE_PROFESSOR);

    private static final Set<String> ADMIN_GESTOR = Set.of(Roles.ADMIN, Roles.GESTOR);

    private static final Set<String> ADMIN = Set.of(Roles.ADMIN);

    private static final Set<String> STUDENT = Set.of(Roles.STUDENT);

    @Autowired
    private RoadmapAuthorizationService authorization;

    @AfterEach
    void clearRequest() {
        RequestContextHolder.resetRequestAttributes();
    }

    static Stream<Arguments> guards() {
        return Stream.of(
                guard("requireGraphRead", RoadmapAuthorizationService::requireGraphRead, ALL),
                guard("requireGraphWrite", RoadmapAuthorizationService::requireGraphWrite, STAFF),
                guard("requireGraphToolsRead", RoadmapAuthorizationService::requireGraphToolsRead, STAFF),
                guard("requireCourseRoadmapsRead", RoadmapAuthorizationService::requireCourseRoadmapsRead, ALL),
                guard("requireCourseRoadmapsWrite", RoadmapAuthorizationService::requireCourseRoadmapsWrite, STAFF),
                guard("requireStudentProgressRead", RoadmapAuthorizationService::requireStudentProgressRead, STUDENT),
                guard("requireStudentProgressWrite", RoadmapAuthorizationService::requireStudentProgressWrite,
                        Set.of(Roles.STUDENT, Roles.ADMIN)),
                guard("requireStudentsProgressRead", RoadmapAuthorizationService::requireStudentsProgressRead,
                        ADMIN_PROFESSOR),
                guard("requireCohortProgressRead", RoadmapAuthorizationService::requireCohortProgressRead, ALL),
                guard("requireDashboardRead", RoadmapAuthorizationService::requireDashboardRead, STAFF),
                guard("requireBadgeRead", RoadmapAuthorizationService::requireBadgeRead, STAFF),
                guard("requireBadgeWrite", RoadmapAuthorizationService::requireBadgeWrite, STAFF),
                guard("requireChallengePoolRead", RoadmapAuthorizationService::requireChallengePoolRead, STAFF),
                guard("requireChallengeWindowRead", RoadmapAuthorizationService::requireChallengeWindowRead,
                        ADMIN_PROFESSOR),
                guard("requireMentorRead", RoadmapAuthorizationService::requireMentorRead, ALL),
                guard("requireMentorWrite", RoadmapAuthorizationService::requireMentorWrite, STAFF),
                guard("requireAvatarRead", RoadmapAuthorizationService::requireAvatarRead, STUDENT),
                guard("requireAvatarWrite", RoadmapAuthorizationService::requireAvatarWrite, STUDENT),
                guard("requireRankingRead", RoadmapAuthorizationService::requireRankingRead, ALL),
                guard("requireCohortReader", RoadmapAuthorizationService::requireCohortReader, ADMIN_GESTOR),
                guard("requireCohortManager", RoadmapAuthorizationService::requireCohortManager, ADMIN_GESTOR),
                guard("requireCohortAdmin", RoadmapAuthorizationService::requireCohortAdmin, ADMIN),
                guard("requireMaintenanceWrite", RoadmapAuthorizationService::requireMaintenanceWrite, ADMIN));
    }

    @ParameterizedTest(name = "{0} deja pasar {2}")
    @MethodSource("guards")
    void allowsDeclaredRoles(String name, Consumer<RoadmapAuthorizationService> check, Set<String> allowed) {
        for (String role : allowed) {
            actingAs(role);
            assertThatCode(() -> check.accept(authorization)).as("%s con %s", name, role).doesNotThrowAnyException();
        }
    }

    @ParameterizedTest(name = "{0} rechaza los demás roles")
    @MethodSource("guards")
    void rejectsOtherRoles(String name, Consumer<RoadmapAuthorizationService> check, Set<String> allowed) {
        for (String role : HUMAN_ROLES) {
            if (allowed.contains(role)) {
                continue;
            }
            actingAs(role);
            assertThatThrownBy(() -> check.accept(authorization)).as("%s con %s", name, role)
                    .isInstanceOf(PermissionDeniedException.class);
        }
    }

    private static Arguments guard(String name, Consumer<RoadmapAuthorizationService> check, Set<String> allowed) {
        return Arguments.of(name, check, allowed);
    }

    private static void actingAs(String role) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("X-Principal-Type", "user");
        request.addHeader("X-Organization-Id", TestOrganization.ID.toString());
        request.addHeader("X-User-Id", UUID.randomUUID().toString());
        request.addHeader("X-User-Roles", role);
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    }
}
