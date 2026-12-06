package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.assessment.access.domain.exception.TeachingMembershipUnavailableException;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort.TeachingRole;
import ar.edu.utn.frc.tup.p4.config.CohortOwnershipPort;
import ar.edu.utn.frc.tup.p4.config.OrganizationAccess;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeEditForbiddenException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeNotFoundException;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

class ChallengeAccessPolicyTest {

    private static final String COHORT = "cohort-1";
    private static final String CREATOR = "creator";

    private final FakeMemberships memberships = new FakeMemberships();
    private final ChallengeAccessPolicy policy =
            new ChallengeAccessPolicy(new RequestTeachingMemberships(memberships));

    @AfterEach
    void endAnyRequest() {
        RequestContextHolder.resetRequestAttributes();
        SecurityContextHolder.clearContext();
    }

    @Test
    void theProfessorAndTheCoordinatorEditTheCohortChallengeAndTheReadOnlyTeacherOnlySeesIt() {
        memberships.grant("professor", TeachingRole.PROFESSOR);
        memberships.grant("coordinator", TeachingRole.GESTOR);
        memberships.grant("reader", TeachingRole.PROFESSOR_READ_ONLY);
        PracticalChallengeEntity challenge = cohortChallenge();

        assertTrue(policy.canView(challenge, "professor"));
        assertTrue(policy.canEdit(challenge, "professor"));
        assertTrue(policy.canView(challenge, "coordinator"));
        assertTrue(policy.canEdit(challenge, "coordinator"));
        assertTrue(policy.canView(challenge, "reader"));
        assertFalse(policy.canEdit(challenge, "reader"));
    }

    @Test
    void theAdministratorEditsEveryChallengeOfTheOrganizationWithoutAskingTheCourseSource() {
        authenticateAs("ROLE_ADMIN");
        PracticalChallengeEntity cohort = cohortChallenge();
        PracticalChallengeEntity personal = challenge(null);

        assertTrue(policy.canView(cohort, "admin"));
        assertTrue(policy.canEditChallenge(cohort, "admin"));
        assertTrue(policy.canView(personal, "admin"));
        assertTrue(policy.canEdit(personal, "admin"));
        assertTrue(policy.canViewCohort(COHORT, "admin"));
        assertTrue(policy.canEditCohort(COHORT, "admin"));
        policy.requireEdit(cohort, "admin");
        assertEquals(0, memberships.calls());
    }

    @Test
    void theAdministratorDoesNotSeeOrEditAChallengeOfAnotherOrganization() {
        authenticateAs("ROLE_ADMIN");
        var access = mock(OrganizationAccess.class);
        PracticalChallengeEntity foreign = cohortChallenge();
        org.mockito.Mockito.doThrow(new ar.edu.utn.frc.tup.p4.authz.ResourceNotFoundException())
                .when(access).requireChallenge(foreign);
        policy.setOrganizationAccess(access);

        assertFalse(policy.canView(foreign, "admin"));
        assertFalse(policy.canEdit(foreign, "admin"));
        assertTrue(policy.canView(challenge(null), "admin"));
    }

    @Test
    void theAdministratorOnlyAdministersTheCohortsOfItsOwnOrganization() {
        authenticateAs("ROLE_ADMIN");
        var access = mock(OrganizationAccess.class);
        var ownership = mock(CohortOwnershipPort.class);
        java.util.UUID organization = java.util.UUID.randomUUID();
        org.mockito.Mockito.when(access.isMultiOrgMode()).thenReturn(true);
        org.mockito.Mockito.when(access.currentPersonOrganization()).thenReturn(organization);
        org.mockito.Mockito.doThrow(new ar.edu.utn.frc.tup.p4.authz.ResourceNotFoundException())
                .when(ownership).requireOwnedBy("foreign-cohort", organization);
        policy.setOrganizationAccess(access);
        policy.setCohortOwnership(ownership);

        assertTrue(policy.canViewCohort(COHORT, "admin"));
        assertTrue(policy.canEditCohort(COHORT, "admin"));
        assertFalse(policy.canViewCohort("foreign-cohort", "admin"));
        assertFalse(policy.canEditCohort("foreign-cohort", "admin"));
    }

    @Test
    void anAdministratorIsNotGrantedAnyCohortWhenTheCourseSourceIsNotWired() {
        authenticateAs("ROLE_ADMIN");
        var access = mock(OrganizationAccess.class);
        org.mockito.Mockito.when(access.isMultiOrgMode()).thenReturn(true);
        policy.setOrganizationAccess(access);

        assertFalse(policy.canViewCohort(COHORT, "admin"));
        assertFalse(policy.canEditCohort(COHORT, "admin"));
    }

    @Test
    void anAdministratorIsNotGrantedACohortTheCourseSourceCannotConfirm() {
        authenticateAs("ROLE_ADMIN");
        var access = mock(OrganizationAccess.class);
        var ownership = mock(CohortOwnershipPort.class);
        org.mockito.Mockito.when(access.isMultiOrgMode()).thenReturn(true);
        org.mockito.Mockito.when(access.currentPersonOrganization()).thenReturn(java.util.UUID.randomUUID());
        org.mockito.Mockito.doThrow(new ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderTransientException(
                "Courses could not confirm the cohort", new RuntimeException("down")))
                .when(ownership).requireOwnedBy(org.mockito.ArgumentMatchers.anyString(),
                        org.mockito.ArgumentMatchers.any());
        policy.setOrganizationAccess(access);
        policy.setCohortOwnership(ownership);

        assertFalse(policy.canViewCohort(COHORT, "admin"));
        assertFalse(policy.canEditCohort(COHORT, "admin"));
    }

    @Test
    void aCallerWithoutTheAdministrationAuthorityKeepsTheCohortRule() {
        authenticateAs("ROLE_PROFESSOR");

        assertFalse(policy.canEdit(cohortChallenge(), "professor-without-assignment"));
        assertEquals(1, memberships.calls());
    }

    @Test
    void aCallerOutsideTheCohortGetsNotFoundForViewAndEdit() {
        PracticalChallengeEntity challenge = cohortChallenge();

        assertFalse(policy.canView(challenge, "stranger"));
        assertFalse(policy.canEdit(challenge, "stranger"));
        assertThrows(PracticalChallengeNotFoundException.class, () -> policy.requireView(challenge, "stranger"));
        assertThrows(PracticalChallengeNotFoundException.class, () -> policy.requireEdit(challenge, "stranger"));
    }

    @Test
    void aReadOnlyTeacherIsForbiddenToEditButNotHiddenFromTheChallenge() {
        memberships.grant("reader", TeachingRole.PROFESSOR_READ_ONLY);
        PracticalChallengeEntity challenge = cohortChallenge();

        policy.requireView(challenge, "reader");
        assertThrows(PracticalChallengeEditForbiddenException.class,
                () -> policy.requireEdit(challenge, "reader"));
    }

    @Test
    void theCreatorHasNoPrivilegeOfItsOwnInsideTheCohort() {
        PracticalChallengeEntity challenge = cohortChallenge();

        assertFalse(policy.canView(challenge, CREATOR));
        assertFalse(policy.canEdit(challenge, CREATOR));
        assertThrows(PracticalChallengeNotFoundException.class, () -> policy.requireEdit(challenge, CREATOR));
    }

    @Test
    void theCreatorKeepsItsChallengeWhileItStillTeachesTheCohort() {
        memberships.grant(CREATOR, TeachingRole.PROFESSOR);

        assertTrue(policy.canEdit(cohortChallenge(), CREATOR));
    }

    @Test
    void withoutACohortOnlyTheCreatorSeesAndEditsTheChallenge() {
        PracticalChallengeEntity challenge = challenge(null);

        assertTrue(policy.canView(challenge, CREATOR));
        assertTrue(policy.canEdit(challenge, CREATOR));
        policy.requireEdit(challenge, CREATOR);
        assertFalse(policy.canView(challenge, "teacher-2"));
        assertThrows(PracticalChallengeNotFoundException.class,
                () -> policy.requireEdit(challenge, "teacher-2"));
        assertEquals(0, memberships.calls());
    }

    @Test
    void aBlankCohortFallsBackToTheCreatorRule() {
        PracticalChallengeEntity challenge = challenge("  ");

        assertTrue(policy.canEdit(challenge, CREATOR));
        assertFalse(policy.canEdit(challenge, "teacher-2"));
    }

    @Test
    void aMissingCallerOrCohortIsNeverGranted() {
        memberships.grant("professor", TeachingRole.PROFESSOR);

        assertFalse(policy.canView(cohortChallenge(), null));
        assertFalse(policy.canViewCohort(" ", "professor"));
        assertFalse(policy.canEditCohort(null, "professor"));
        assertEquals(0, memberships.calls());
    }

    @Test
    void theCohortChecksFollowTheSameRoles() {
        memberships.grant("professor", TeachingRole.PROFESSOR);
        memberships.grant("reader", TeachingRole.PROFESSOR_READ_ONLY);

        assertTrue(policy.canViewCohort(COHORT, "professor"));
        assertTrue(policy.canEditCohort(COHORT, "professor"));
        assertTrue(policy.canViewCohort(COHORT, "reader"));
        assertFalse(policy.canEditCohort(COHORT, "reader"));
    }

    @Test
    void anOutageIsNotAPermissionAndTheNextCheckAsksAgain() {
        beginRequest();
        memberships.failNextCall(new TeachingMembershipUnavailableException(new IllegalStateException("timeout")));
        PracticalChallengeEntity challenge = cohortChallenge();

        assertThrows(TeachingMembershipUnavailableException.class, () -> policy.canView(challenge, "professor"));
        memberships.grant("professor", TeachingRole.PROFESSOR);

        assertTrue(policy.canView(challenge, "professor"));
        assertEquals(2, memberships.calls());
    }

    @Test
    void aRequestAsksTheCourseSourceOncePerUserAndCohort() {
        beginRequest();
        memberships.grant("professor", TeachingRole.PROFESSOR);
        PracticalChallengeEntity challenge = cohortChallenge();

        policy.requireView(challenge, "professor");
        assertTrue(policy.canEdit(challenge, "professor"));
        policy.requireEdit(challenge, "professor");

        assertEquals(1, memberships.calls());
    }

    @Test
    void aDenialIsMemoizedWithinTheRequestToo() {
        beginRequest();
        PracticalChallengeEntity challenge = cohortChallenge();

        assertFalse(policy.canView(challenge, "stranger"));
        assertFalse(policy.canEdit(challenge, "stranger"));

        assertEquals(1, memberships.calls());
    }

    @Test
    void aDifferentUserOrCohortIsAskedSeparately() {
        beginRequest();
        memberships.grant("professor", TeachingRole.PROFESSOR);
        PracticalChallengeEntity challenge = cohortChallenge();

        policy.canView(challenge, "professor");
        policy.canView(challenge, "stranger");
        policy.canViewCohort("another-cohort", "professor");

        assertEquals(3, memberships.calls());
    }

    @Test
    void theAnswerOfOneRequestDoesNotSurviveIntoTheNextOne() {
        beginRequest();
        memberships.grant("professor", TeachingRole.PROFESSOR);
        PracticalChallengeEntity challenge = cohortChallenge();
        assertTrue(policy.canView(challenge, "professor"));
        RequestContextHolder.resetRequestAttributes();

        memberships.revoke("professor");
        beginRequest();

        assertFalse(policy.canView(challenge, "professor"));
        assertEquals(2, memberships.calls());
    }

    @Test
    void outsideARequestEveryCheckGoesStraightToTheCourseSource() {
        memberships.grant("professor", TeachingRole.PROFESSOR);
        PracticalChallengeEntity challenge = cohortChallenge();

        policy.canView(challenge, "professor");
        policy.canEdit(challenge, "professor");

        assertEquals(2, memberships.calls());
    }

    private static void beginRequest() {
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(new MockHttpServletRequest()));
    }

    private static void authenticateAs(String authority) {
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated("caller", null,
                        List.of(new SimpleGrantedAuthority(authority))));
    }

    private static PracticalChallengeEntity cohortChallenge() {
        return challenge(COHORT);
    }

    private static PracticalChallengeEntity challenge(String courseCohortId) {
        return PracticalChallengeEntity.builder()
                .id("challenge-1")
                .userCreatorId(CREATOR)
                .courseCohortId(courseCohortId)
                .build();
    }

    /** Course source fake that counts the questions it is asked. */
    private static final class FakeMemberships implements TeachingMembershipPort {

        private final Map<String, TeachingRole> roles = new HashMap<>();
        private RuntimeException nextFailure;
        private int calls;

        void grant(String userId, TeachingRole role) {
            roles.put(userId, role);
        }

        void revoke(String userId) {
            roles.remove(userId);
        }

        void failNextCall(RuntimeException failure) {
            nextFailure = failure;
        }

        int calls() {
            return calls;
        }

        @Override
        public Optional<TeachingMembership> teachingMembershipOf(String courseCohortId, String userId) {
            calls++;
            if (nextFailure != null) {
                RuntimeException failure = nextFailure;
                nextFailure = null;
                throw failure;
            }
            if (!COHORT.equals(courseCohortId)) {
                return Optional.empty();
            }
            return Optional.ofNullable(roles.get(userId))
                    .map(role -> new TeachingMembership(courseCohortId, userId, role));
        }
    }
}
