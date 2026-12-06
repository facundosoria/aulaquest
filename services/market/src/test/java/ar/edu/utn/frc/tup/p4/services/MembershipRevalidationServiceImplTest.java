package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.clients.CourseCohortClient;
import ar.edu.utn.frc.tup.p4.dtos.course.StudentCohortEnrollmentResponseDto;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.exceptions.CourseServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.models.CohortMembership;
import ar.edu.utn.frc.tup.p4.models.enums.CohortStatus;
import ar.edu.utn.frc.tup.p4.models.enums.MembershipRole;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.services.impl.MembershipRevalidationServiceImpl;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Unit coverage for {@link MembershipRevalidationServiceImpl} (US-8403,
 * DEC-021): the membership is valid only for an {@code ACTIVE} cohort with a
 * {@code STUDENT} member that still holds a validated enrollment; an
 * unavailable Cursos never decides, it propagates.
 */
@ExtendWith(MockitoExtension.class)
class MembershipRevalidationServiceImplTest {

    private static final Long ORDER_ID = 42L;
    private static final String COHORT_ID = "COURSE_8403";
    private static final String STUDENT_ID = "usr-student-8403";

    @Mock
    private OrderRepository orderRepository;

    @Mock
    private CourseCohortClient courseCohortClient;

    private MembershipRevalidationServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new MembershipRevalidationServiceImpl(orderRepository, courseCohortClient);
    }

    private OrderEntity order(String courseId, String studentId) {
        return OrderEntity.builder().organizationId(TestOrganizations.ORG_A).id(ORDER_ID).courseId(courseId).studentId(studentId).build();
    }

    private StudentCohortEnrollmentResponseDto enrollment(String cohortId) {
        return new StudentCohortEnrollmentResponseDto("enr-1", cohortId, "Base", "Desc",
                "ACTIVE", "2026-01-01", "2026-12-31", "VALIDATED", "2026-01-01T00:00:00Z");
    }

    private void stubMembership(CohortMembership membership) {
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order(COHORT_ID, STUDENT_ID)));
        when(courseCohortClient.findMembership(TestOrganizations.ORG_A, COHORT_ID, STUDENT_ID)).thenReturn(membership);
    }

    @Test
    void isNoLongerValid_shouldBeFalse_whenActiveCohortAndValidatedEnrollment() {
        stubMembership(new CohortMembership(CohortStatus.ACTIVE, MembershipRole.STUDENT, true, false));
        when(courseCohortClient.listStudentEnrollments(TestOrganizations.ORG_A, STUDENT_ID)).thenReturn(List.of(enrollment(COHORT_ID)));

        assertThat(service.isNoLongerValid(ORDER_ID)).isFalse();
    }

    @Test
    void isNoLongerValid_shouldBeTrue_whenCohortIsNotActive() {
        stubMembership(new CohortMembership(CohortStatus.ARCHIVED, MembershipRole.STUDENT, true, false));

        assertThat(service.isNoLongerValid(ORDER_ID)).isTrue();
        verify(courseCohortClient, never()).listStudentEnrollments(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
    }

    @Test
    void isNoLongerValid_shouldBeTrue_whenStudentIsNoLongerAStudentMember() {
        stubMembership(new CohortMembership(CohortStatus.ACTIVE, MembershipRole.PROFESSOR, true, true));

        assertThat(service.isNoLongerValid(ORDER_ID)).isTrue();
        verify(courseCohortClient, never()).listStudentEnrollments(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
    }

    @Test
    void isNoLongerValid_shouldBeTrue_whenMembershipReplyHasNoRole() {
        stubMembership(CohortMembership.none());

        assertThat(service.isNoLongerValid(ORDER_ID)).isTrue();
    }

    @Test
    void isNoLongerValid_shouldBeTrue_whenNoValidatedEnrollmentMatchesTheCohort() {
        stubMembership(new CohortMembership(CohortStatus.ACTIVE, MembershipRole.STUDENT, true, false));
        when(courseCohortClient.listStudentEnrollments(TestOrganizations.ORG_A, STUDENT_ID))
                .thenReturn(List.of(enrollment("OTHER_COHORT")));

        assertThat(service.isNoLongerValid(ORDER_ID)).isTrue();
    }

    @Test
    void isNoLongerValid_shouldBeTrue_whenEnrollmentListIsEmpty() {
        stubMembership(new CohortMembership(CohortStatus.ACTIVE, MembershipRole.STUDENT, true, false));
        when(courseCohortClient.listStudentEnrollments(TestOrganizations.ORG_A, STUDENT_ID)).thenReturn(List.of());

        assertThat(service.isNoLongerValid(ORDER_ID)).isTrue();
    }

    @Test
    void isNoLongerValid_shouldBeTrue_whenTheOrderHasNoCohortOrStudent() {
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID))
                .thenReturn(Optional.of(order(null, STUDENT_ID)));

        assertThat(service.isNoLongerValid(ORDER_ID)).isTrue();
        verifyNoInteractions(courseCohortClient);
    }

    @Test
    void isNoLongerValid_shouldBeFalse_whenTheOrderIsMissing() {
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.empty());

        assertThat(service.isNoLongerValid(ORDER_ID)).isFalse();
        verifyNoInteractions(courseCohortClient);
    }

    @Test
    void isNoLongerValid_shouldPropagate_whenCursosIsUnavailable() {
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order(COHORT_ID, STUDENT_ID)));
        when(courseCohortClient.findMembership(TestOrganizations.ORG_A, COHORT_ID, STUDENT_ID))
                .thenThrow(new CourseServiceUnavailableException());

        assertThatThrownBy(() -> service.isNoLongerValid(ORDER_ID))
                .isInstanceOf(CourseServiceUnavailableException.class);
    }

    @Test
    void isNoLongerValid_shouldBeTrue_whenEnrollmentListIsNull() {
        stubMembership(new CohortMembership(CohortStatus.ACTIVE, MembershipRole.STUDENT, true, false));
        when(courseCohortClient.listStudentEnrollments(TestOrganizations.ORG_A, STUDENT_ID)).thenReturn(null);

        assertThat(service.isNoLongerValid(ORDER_ID)).isTrue();
    }

    @Test
    void isNoLongerValid_shouldBeFalse_whenANullEnrollmentEntryIsSkipped() {
        stubMembership(new CohortMembership(CohortStatus.ACTIVE, MembershipRole.STUDENT, true, false));
        when(courseCohortClient.listStudentEnrollments(TestOrganizations.ORG_A, STUDENT_ID))
                .thenReturn(Arrays.asList(null, enrollment(COHORT_ID)));

        assertThat(service.isNoLongerValid(ORDER_ID)).isFalse();
    }

    @Test
    void isNoLongerValid_shouldBeTrue_whenTheStudentIdIsNull() {
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID))
                .thenReturn(Optional.of(order(COHORT_ID, null)));

        assertThat(service.isNoLongerValid(ORDER_ID)).isTrue();
        verifyNoInteractions(courseCohortClient);
    }

    @Test
    void isNoLongerValid_shouldBeTrue_whenTheStudentIdIsBlank() {
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID))
                .thenReturn(Optional.of(order(COHORT_ID, "   ")));

        assertThat(service.isNoLongerValid(ORDER_ID)).isTrue();
        verifyNoInteractions(courseCohortClient);
    }

    @Test
    void isNoLongerValid_shouldBeIdempotent_onRepeatedQueries() {
        stubMembership(new CohortMembership(CohortStatus.ACTIVE, MembershipRole.STUDENT, true, false));
        when(courseCohortClient.listStudentEnrollments(TestOrganizations.ORG_A, STUDENT_ID)).thenReturn(List.of(enrollment(COHORT_ID)));
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID))
                .thenReturn(Optional.of(order(COHORT_ID, STUDENT_ID)));

        assertThat(service.isNoLongerValid(ORDER_ID)).isFalse();
        assertThat(service.isNoLongerValid(ORDER_ID)).isFalse();
    }
}
