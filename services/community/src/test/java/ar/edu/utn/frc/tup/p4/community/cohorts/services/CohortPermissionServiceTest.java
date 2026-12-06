package ar.edu.utn.frc.tup.p4.community.cohorts.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.community.cohorts.entities.CohortCommunityEntity;
import ar.edu.utn.frc.tup.p4.community.cohorts.repositories.CohortCommunityJpaRepository;
import ar.edu.utn.frc.tup.p4.community.cohorts.repositories.CohortModeratorAssignmentJpaRepository;
import ar.edu.utn.frc.tup.p4.authz.AuthzIdentity;
import ar.edu.utn.frc.tup.p4.authz.PermissionDeniedException;
import ar.edu.utn.frc.tup.p4.authz.PermissionEvaluator;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.shared.security.UserIdentity;
import ar.edu.utn.frc.tup.p4.community.shared.security.OrganizationPolicy;
import ar.edu.utn.frc.tup.p4.community.shared.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import java.time.Instant;
import java.util.Optional;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.ArgumentCaptor;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

@ExtendWith(MockitoExtension.class)
class CohortPermissionServiceTest {

    @Mock
    private CohortMembershipPort cohortMembershipPort;

    @Mock
    private CohortModeratorAssignmentJpaRepository moderatorRepository;

    @Mock
    private CohortCommunityJpaRepository cohortCommunityJpaRepository;

    @Mock
    private PermissionEvaluator permissionEvaluator;

    private CohortPermissionService service;

    private final UUID cohortId = UUID.randomUUID();
    private final UUID userId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        final var authentication = UsernamePasswordAuthenticationToken.authenticated(
                GatewayPrincipal.person(userId, TestOrganizations.ORGANIZATION_ID, Set.of()), null, List.of());
        final var context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        SecurityContextHolder.setContext(context);
        lenient().doAnswer(invocation -> {
            final AuthzIdentity identity = invocation.getArgument(0);
            if (identity.roles().contains("ADMIN") || identity.roles().contains("GESTOR")) {
                return null;
            }
            throw new PermissionDeniedException();
        }).when(permissionEvaluator).require(any(AuthzIdentity.class),
                eq(CohortPermissionService.COHORT_OVERSIGHT_PERMISSION), any(String[].class));
        service = new CohortPermissionService(cohortMembershipPort, moderatorRepository,
                cohortCommunityJpaRepository, new OrganizationPolicy(), permissionEvaluator);
    }

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("Should return NONE when user is null or userId is null")
    void resolveRole_nullUser_returnsNone() {
        assertThat(service.resolveRole(cohortId, null)).isEqualTo(CommunityRole.NONE);
        assertThat(service.resolveRole(cohortId, new UserIdentity(null, Set.of("STUDENT"))))
                .isEqualTo(CommunityRole.NONE);
    }

    @Test
    @DisplayName("Should return ADMIN when authz grants cohort oversight without consulting membership")
    void resolveRole_adminGateway_returnsAdmin() {
        UserIdentity adminUser = new UserIdentity(userId, TestOrganizations.ORGANIZATION_ID, Set.of("ADMIN"));

        CommunityRole role = service.resolveRole(cohortId, adminUser);

        assertThat(role).isEqualTo(CommunityRole.ADMIN);
        verify(cohortMembershipPort, never()).findRole(any(), any());
    }

    @Test
    @DisplayName("Should return GESTOR when authz grants cohort oversight without consulting membership")
    void resolveRole_gestorGateway_returnsGestor() {
        UserIdentity gestorUser = new UserIdentity(userId, TestOrganizations.ORGANIZATION_ID, Set.of("GESTOR"));

        CommunityRole role = service.resolveRole(cohortId, gestorUser);

        assertThat(role).isEqualTo(CommunityRole.GESTOR);
        verify(cohortMembershipPort, never()).findRole(any(), any());
        final ArgumentCaptor<String[]> legacyRoles = ArgumentCaptor.forClass(String[].class);
        verify(permissionEvaluator).require(any(AuthzIdentity.class),
                eq(CohortPermissionService.COHORT_OVERSIGHT_PERMISSION), legacyRoles.capture());
        assertThat(legacyRoles.getValue()).containsExactly("ADMIN", "GESTOR");
    }

    @Test
    @DisplayName("Should return NONE when membership returns empty")
    void resolveRole_membershipEmpty_returnsNone() {
        UserIdentity user = new UserIdentity(userId, TestOrganizations.ORGANIZATION_ID, Set.of("STUDENT"));
        when(cohortMembershipPort.findRole(cohortId, userId)).thenReturn(Optional.empty());

        CommunityRole role = service.resolveRole(cohortId, user);

        assertThat(role).isEqualTo(CommunityRole.NONE);
    }

    @Test
    @DisplayName("Should return ADMIN when membership returns ADMIN")
    void resolveRole_membershipAdmin_returnsAdmin() {
        UserIdentity user = new UserIdentity(userId, TestOrganizations.ORGANIZATION_ID, Set.of("STUDENT"));
        when(cohortMembershipPort.findRole(cohortId, userId)).thenReturn(Optional.of("ADMIN"));

        CommunityRole role = service.resolveRole(cohortId, user);

        assertThat(role).isEqualTo(CommunityRole.ADMIN);
    }

    @Test
    @DisplayName("Should return GESTOR when membership returns GESTOR")
    void resolveRole_membershipGestor_returnsGestor() {
        UserIdentity user = new UserIdentity(userId, TestOrganizations.ORGANIZATION_ID, Set.of("STUDENT"));
        when(cohortMembershipPort.findRole(cohortId, userId)).thenReturn(Optional.of("GESTOR"));

        CommunityRole role = service.resolveRole(cohortId, user);

        assertThat(role).isEqualTo(CommunityRole.GESTOR);
    }

    @Test
    @DisplayName("Should return PROFESSOR when membership returns PROFESSOR")
    void resolveRole_membershipProfessor_returnsProfessor() {
        UserIdentity user = new UserIdentity(userId, TestOrganizations.ORGANIZATION_ID, Set.of("STUDENT"));
        when(cohortMembershipPort.findRole(cohortId, userId)).thenReturn(Optional.of("PROFESSOR"));

        CommunityRole role = service.resolveRole(cohortId, user);

        assertThat(role).isEqualTo(CommunityRole.PROFESSOR);
    }

    @Test
    @DisplayName("Should return PROFESSOR_READ_ONLY when membership returns PROFESSOR_READ_ONLY")
    void resolveRole_membershipProfessorReadOnly_returnsProfessorReadOnly() {
        UserIdentity user = new UserIdentity(userId, TestOrganizations.ORGANIZATION_ID, Set.of("STUDENT"));
        when(cohortMembershipPort.findRole(cohortId, userId)).thenReturn(Optional.of("PROFESSOR_READ_ONLY"));

        CommunityRole role = service.resolveRole(cohortId, user);

        assertThat(role).isEqualTo(CommunityRole.PROFESSOR_READ_ONLY);
    }

    @Test
    @DisplayName("Should return STUDENT when membership returns STUDENT and no active moderator assignment")
    void resolveRole_membershipStudent_noModerator_returnsStudent() {
        UserIdentity user = new UserIdentity(userId, TestOrganizations.ORGANIZATION_ID, Set.of("STUDENT"));
        when(cohortMembershipPort.findRole(cohortId, userId)).thenReturn(Optional.of("STUDENT"));
        when(moderatorRepository.existsActiveModeratorAssignment(eq(cohortId), eq(userId), any(Instant.class)))
                .thenReturn(false);

        CommunityRole role = service.resolveRole(cohortId, user);

        assertThat(role).isEqualTo(CommunityRole.STUDENT);
    }

    @Test
    @DisplayName("Should return STUDENT_MODERATOR when membership is STUDENT and active moderator assignment exists")
    void resolveRole_membershipStudent_withModerator_returnsStudentModerator() {
        UserIdentity user = new UserIdentity(userId, TestOrganizations.ORGANIZATION_ID, Set.of("STUDENT"));
        when(cohortMembershipPort.findRole(cohortId, userId)).thenReturn(Optional.of("STUDENT"));
        when(moderatorRepository.existsActiveModeratorAssignment(eq(cohortId), eq(userId), any(Instant.class)))
                .thenReturn(true);

        CommunityRole role = service.resolveRole(cohortId, user);

        assertThat(role).isEqualTo(CommunityRole.STUDENT_MODERATOR);
    }

    @Test
    @DisplayName("Should return NONE when membership returns an unexpected role")
    void resolveRole_membershipUnknown_returnsNone() {
        UserIdentity user = new UserIdentity(userId, TestOrganizations.ORGANIZATION_ID, Set.of("STUDENT"));
        when(cohortMembershipPort.findRole(cohortId, userId)).thenReturn(Optional.of("UNKNOWN_ROLE"));

        CommunityRole role = service.resolveRole(cohortId, user);

        assertThat(role).isEqualTo(CommunityRole.NONE);
    }

    @Test
    @DisplayName("checkCommunityNotReadOnly should throw NotFound when community does not exist")
    void checkCommunityNotReadOnly_communityNotFound_throwsNotFound() {
        when(cohortCommunityJpaRepository.findByCohortId(cohortId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.checkCommunityNotReadOnly(cohortId))
                .isInstanceOf(CommunityException.class)
                .hasMessageContaining("Resource not found");
    }

    @Test
    @DisplayName("checkCommunityNotReadOnly should throw CommunityReadOnly when community is READ_ONLY")
    void checkCommunityNotReadOnly_readOnly_throwsConflict() {
        CohortCommunityEntity community = new CohortCommunityEntity();
        community.setStatus("READ_ONLY");
        community.setOrganizationId(TestOrganizations.ORGANIZATION_ID);
        when(cohortCommunityJpaRepository.findByCohortId(cohortId)).thenReturn(Optional.of(community));

        assertThatThrownBy(() -> service.checkCommunityNotReadOnly(cohortId))
                .isInstanceOf(CommunityException.class)
                .hasMessageContaining("La comunidad es de solo lectura");
    }

    @Test
    @DisplayName("checkCommunityNotReadOnly should succeed when community is ACTIVE")
    void checkCommunityNotReadOnly_active_succeeds() {
        CohortCommunityEntity community = new CohortCommunityEntity();
        community.setStatus("ACTIVE");
        community.setOrganizationId(TestOrganizations.ORGANIZATION_ID);
        when(cohortCommunityJpaRepository.findByCohortId(cohortId)).thenReturn(Optional.of(community));

        service.checkCommunityNotReadOnly(cohortId);
    }

    @Test
    @DisplayName("requireSameCohort accepts the cohort the caller was authorized against")
    void requireSameCohort_sameCohort_succeeds() {
        CohortPermissionService.requireSameCohort(cohortId, cohortId);
    }

    @Test
    @DisplayName("requireSameCohort rejects content that moved to another cohort")
    void requireSameCohort_otherCohort_throwsConflict() {
        assertThatThrownBy(() -> CohortPermissionService.requireSameCohort(cohortId, UUID.randomUUID()))
                .isInstanceOf(CommunityException.class)
                .hasMessageContaining("cambio de cohorte");
    }

    @Test
    @DisplayName("revokeActiveModerators delegates to repository with given parameters")
    void revokeActiveModerators_delegatesToRepository() {
        final Instant now = Instant.now();
        when(moderatorRepository.revokeActiveAssignments(cohortId, userId, now, "STUDENT_UNENROLLED"))
                .thenReturn(1);

        final int revoked = service.revokeActiveModerators(cohortId, userId, now, "STUDENT_UNENROLLED");

        assertThat(revoked).isEqualTo(1);
        verify(moderatorRepository).revokeActiveAssignments(cohortId, userId, now, "STUDENT_UNENROLLED");
    }

    @Test
    @DisplayName("revokeActiveModerators with null revokedAt defaults to now")
    void revokeActiveModerators_nullRevokedAt_defaultsToNow() {
        when(moderatorRepository.revokeActiveAssignments(eq(cohortId), eq(userId), any(Instant.class), eq("STUDENT_UNENROLLED")))
                .thenReturn(1);

        final int revoked = service.revokeActiveModerators(cohortId, userId, null, "STUDENT_UNENROLLED");

        assertThat(revoked).isEqualTo(1);
        verify(moderatorRepository).revokeActiveAssignments(eq(cohortId), eq(userId), any(Instant.class), eq("STUDENT_UNENROLLED"));
    }
}
