package ar.edu.utn.frc.tup.p4.community.cohorts.security;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.community.cohorts.services.CommunityRole;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.CohortPermissionService;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.ErrorTypes;
import ar.edu.utn.frc.tup.p4.community.shared.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.community.shared.security.UserIdentity;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;

@ExtendWith(MockitoExtension.class)
class CohortAccessGuardTest {

    @Mock
    private CohortPermissionService permissionService;

    private CohortAccessGuard guard;

    private final UUID cohortId = UUID.randomUUID();
    private final UUID userId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        guard = new CohortAccessGuard(permissionService);
    }

    @Test
    @DisplayName("Does not throw when the effective role grants the permission")
    void require_roleGrantsPermission_doesNotThrow() {
        final GatewayPrincipal professor = GatewayPrincipal.person(userId, Set.of());
        when(permissionService.resolveRole(cohortId, new UserIdentity(userId, Set.of())))
                .thenReturn(CommunityRole.PROFESSOR);

        assertThatCode(() -> guard.require(cohortId, professor, CohortPermission.CREATE_FORUMS))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("requireRole checks an already resolved role without resolving it again")
    void requireRole_usesTheGivenRole() {
        assertThatCode(() -> guard.requireRole(CommunityRole.PROFESSOR, CohortPermission.CREATE_FORUMS))
                .doesNotThrowAnyException();
        assertThatThrownBy(() -> guard.requireRole(CommunityRole.STUDENT, CohortPermission.CREATE_FORUMS))
                .isInstanceOf(CommunityException.class)
                .extracting(ex -> ((CommunityException) ex).getType())
                .isEqualTo(ErrorTypes.ACCESS_DENIED);

        verifyNoInteractions(permissionService);
    }

    @Test
    @DisplayName("Throws 403 access-denied when the effective role lacks the permission")
    void require_roleLacksPermission_throwsAccessDenied() {
        final GatewayPrincipal student = GatewayPrincipal.person(userId, Set.of());
        when(permissionService.resolveRole(cohortId, new UserIdentity(userId, Set.of())))
                .thenReturn(CommunityRole.STUDENT);

        assertThatThrownBy(() -> guard.require(cohortId, student, CohortPermission.CREATE_FORUMS))
                .isInstanceOf(CommunityException.class)
                .hasMessageContaining("Your cohort role does not allow this action")
                .extracting(ex -> ((CommunityException) ex).getStatus())
                .isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    @DisplayName("Throws 403 access-denied when the caller has no cohort access (NONE)")
    void require_roleNone_throwsAccessDenied() {
        final GatewayPrincipal caller = GatewayPrincipal.person(userId, Set.of());
        when(permissionService.resolveRole(cohortId, new UserIdentity(userId, Set.of())))
                .thenReturn(CommunityRole.NONE);

        assertThatThrownBy(() -> guard.require(cohortId, caller, CohortPermission.CREATE_POSTS))
                .isInstanceOf(CommunityException.class)
                .extracting(ex -> ((CommunityException) ex).getType())
                .isEqualTo(ErrorTypes.ACCESS_DENIED);
    }

    @Test
    @DisplayName("Throws 403 access-denied for a null caller without consulting membership")
    void require_nullCaller_throwsAccessDeniedWithoutMembershipQuery() {
        assertThatThrownBy(() -> guard.require(cohortId, null, CohortPermission.CREATE_POSTS))
                .isInstanceOf(CommunityException.class)
                .hasMessageContaining("A user identity is required");
    }

    @Test
    @DisplayName("Throws 403 access-denied for a service caller without consulting membership")
    void require_serviceCaller_throwsAccessDeniedWithoutMembershipQuery() {
        final GatewayPrincipal service =
                GatewayPrincipal.service("course-service", Set.of("course.enrollment.read"));

        assertThatThrownBy(() -> guard.require(cohortId, service, CohortPermission.CREATE_POSTS))
                .isInstanceOf(CommunityException.class)
                .hasMessageContaining("A user identity is required");
    }

    @Test
    @DisplayName("Translates the caller into the UserIdentity passed to the role resolver")
    void require_personCaller_passesUserIdentity() {
        final UserIdentity expectedUser = new UserIdentity(userId, Set.of("PROFESSOR"));
        final GatewayPrincipal professor = GatewayPrincipal.person(userId, Set.of("PROFESSOR"));
        when(permissionService.resolveRole(cohortId, expectedUser)).thenReturn(CommunityRole.PROFESSOR);

        guard.require(cohortId, professor, CohortPermission.CREATE_FORUMS);

        verify(permissionService).resolveRole(cohortId, expectedUser);
    }

    @Test
    @DisplayName("requireResolved checks the given role and the caller identity without resolving anything")
    void requireResolved_checksTheGivenRoleAndIdentity() {
        final GatewayPrincipal person = GatewayPrincipal.person(userId, Set.of());

        assertThatCode(() -> guard.requireResolved(person, CommunityRole.STUDENT, CohortPermission.REPLY))
                .doesNotThrowAnyException();
        assertThatThrownBy(() -> guard.requireResolved(person, CommunityRole.NONE, CohortPermission.REPLY))
                .isInstanceOf(CommunityException.class)
                .hasMessageContaining("Your cohort role does not allow this action");
        assertThatThrownBy(() -> guard.requireResolved(null, CommunityRole.PROFESSOR, CohortPermission.REPLY))
                .isInstanceOf(CommunityException.class)
                .hasMessageContaining("A user identity is required");

        verifyNoInteractions(permissionService);
    }
}
