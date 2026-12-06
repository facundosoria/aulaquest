package ar.edu.utn.frc.tup.p4.services.courseCohort;

import ar.edu.utn.frc.tup.p4.entities.CohortMembership;
import ar.edu.utn.frc.tup.p4.entities.CohortMembershipRole;
import ar.edu.utn.frc.tup.p4.entities.CohortProfessorRole;
import ar.edu.utn.frc.tup.p4.entities.CohortStatus;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.CourseCohortProfessor;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortProfessorRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.repositories.EnrollmentRepository;
import ar.edu.utn.frc.tup.p4.security.CurrentUserProvider;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * Unit tests for the ADMIN boundary of CohortMembershipResolver.
 */
@ExtendWith(MockitoExtension.class)
@SuppressWarnings("PMD.CommentSize")
class CohortMembershipResolverTest {

    @Mock
    private CourseCohortRepository cohortRepository;

    @Mock
    private CourseCohortProfessorRepository professorRepository;

    @Mock
    private EnrollmentRepository enrollmentRepository;

    @Mock
    private CurrentUserProvider currentUserProvider;

    @Mock
    private CourseCohortScopeAuthorization scopeAuthorization;

    private CohortMembershipResolver resolver;

    @BeforeEach
    void setUp() {
        resolver = new CohortMembershipResolver(
                cohortRepository, professorRepository, enrollmentRepository, currentUserProvider, scopeAuthorization);
    }

    @Test
    void getMembershipRejectsUserWithoutAssignment() {
        UUID cohortId = UUID.randomUUID();
        CourseCohort cohort = CourseCohort.builder()
                .id(cohortId)
                .status(CohortStatus.ACTIVE)
                .active(true)
                .build();
        when(cohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.of(cohort));
        when(currentUserProvider.getUserId()).thenReturn(UUID.randomUUID());

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> resolver.getMembership(cohortId));

        assertEquals(HttpStatus.FORBIDDEN, ex.getStatusCode());
    }

    @Test
    void getMembershipResolvesAdminUsingTheGlobalReadScope() {
        UUID cohortId = UUID.randomUUID();
        CourseCohort cohort = CourseCohort.builder()
                .id(cohortId)
                .status(CohortStatus.ACTIVE)
                .active(true)
                .build();
        when(cohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.of(cohort));
        when(currentUserProvider.getUserId()).thenReturn(UUID.randomUUID());
        when(scopeAuthorization.canReadAnyCohort()).thenReturn(true);

        ar.edu.utn.frc.tup.p4.entities.CohortMembership membership = resolver.getMembership(cohortId);

        assertEquals(CohortMembershipRole.PROFESSOR_READ_ONLY, membership.getRole());
        assertTrue(membership.isCanRead());
        assertFalse(membership.isCanWrite());
    }

    @Test
    void adminGlobalContentScopeEnablesWritingCapabilityWithoutAnAssignment() {
        UUID cohortId = UUID.randomUUID();
        CourseCohort cohort = CourseCohort.builder()
                .id(cohortId)
                .status(CohortStatus.ACTIVE)
                .active(true)
                .build();
        when(cohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.of(cohort));
        when(currentUserProvider.getUserId()).thenReturn(UUID.randomUUID());
        when(scopeAuthorization.canReadAnyCohort()).thenReturn(true);
        when(scopeAuthorization.canWriteAnyCohortContent()).thenReturn(true);

        CohortMembership membership = resolver.getMembership(cohortId);

        assertEquals(CohortMembershipRole.PROFESSOR_READ_ONLY, membership.getRole());
        assertTrue(membership.isCanRead());
        assertTrue(membership.isCanWrite());
    }

    @Test
    void isPlatformAdminReflectsTheAdminRole() {
        when(currentUserProvider.isAdmin()).thenReturn(true, false);

        assertTrue(resolver.isPlatformAdmin());
        assertFalse(resolver.isPlatformAdmin());
    }

    @Test
    void getMembershipResolvesAssignedGestor() {
        UUID cohortId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        CourseCohort cohort = CourseCohort.builder()
                .id(cohortId)
                .status(CohortStatus.ACTIVE)
                .active(true)
                .build();
        CourseCohortProfessor assignment = CourseCohortProfessor.builder()
                .courseCohort(cohort)
                .professorId(userId)
                .role(CohortProfessorRole.GESTOR)
                .active(true)
                .build();
        when(cohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.of(cohort));
        when(currentUserProvider.getUserId()).thenReturn(userId);
        when(professorRepository.findFirstByCourseCohortIdAndProfessorIdAndActiveTrue(cohortId, userId))
                .thenReturn(Optional.of(assignment));

        CohortMembership membership = resolver.getMembership(cohortId);

        assertEquals(CohortMembershipRole.GESTOR, membership.getRole());
        assertTrue(membership.isCanRead());
        assertTrue(membership.isCanWrite());
    }

    @Test
    void globalReadScopeDoesNotReplaceAnExistingTeachingAssignment() {
        UUID cohortId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        CourseCohort cohort = CourseCohort.builder()
                .id(cohortId)
                .status(CohortStatus.ACTIVE)
                .active(true)
                .build();
        CourseCohortProfessor assignment = CourseCohortProfessor.builder()
                .courseCohort(cohort)
                .professorId(userId)
                .role(CohortProfessorRole.PROFESSOR)
                .active(true)
                .build();
        when(cohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.of(cohort));
        when(currentUserProvider.getUserId()).thenReturn(userId);
        when(professorRepository.findFirstByCourseCohortIdAndProfessorIdAndActiveTrue(cohortId, userId))
                .thenReturn(Optional.of(assignment));
        CohortMembership membership = resolver.getMembership(cohortId);

        assertEquals(CohortMembershipRole.PROFESSOR, membership.getRole());
        assertTrue(membership.isCanRead());
        assertTrue(membership.isCanWrite());
        verify(scopeAuthorization, never()).canReadAnyCohort();
    }

    @Test
    void managerAndLifecycleScopesDoNotElevateAnAssignedReadOnlyProfessor() {
        UUID cohortId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        CourseCohort cohort = CourseCohort.builder()
                .id(cohortId)
                .status(CohortStatus.ACTIVE)
                .active(true)
                .build();
        CourseCohortProfessor assignment = CourseCohortProfessor.builder()
                .courseCohort(cohort)
                .professorId(userId)
                .role(CohortProfessorRole.PROFESSOR_READ_ONLY)
                .active(true)
                .build();
        when(cohortRepository.findByIdAndActiveTrue(cohortId)).thenReturn(Optional.of(cohort));
        when(currentUserProvider.getUserId()).thenReturn(userId);
        when(professorRepository.findFirstByCourseCohortIdAndProfessorIdAndActiveTrue(cohortId, userId))
                .thenReturn(Optional.of(assignment));
        org.mockito.Mockito.lenient().when(scopeAuthorization.canManageAnyCohort()).thenReturn(true);
        org.mockito.Mockito.lenient().when(scopeAuthorization.canChangeAnyCohortLifecycle()).thenReturn(true);

        CohortMembership membership = resolver.getMembership(cohortId);

        assertEquals(CohortMembershipRole.PROFESSOR_READ_ONLY, membership.getRole());
        assertFalse(membership.isCanWrite());
    }
}
