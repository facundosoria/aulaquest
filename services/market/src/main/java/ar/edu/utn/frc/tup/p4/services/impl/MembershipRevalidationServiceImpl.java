package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.clients.CourseCohortClient;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.models.CohortMembership;
import ar.edu.utn.frc.tup.p4.models.enums.CourseMembership;
import ar.edu.utn.frc.tup.p4.dtos.course.StudentCohortEnrollmentResponseDto;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.services.MembershipRevalidationService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

/**
 * Default {@link MembershipRevalidationService} (US-8403, DEC-021). Loads the
 * order, then asks Cursos for the student's current membership and validated
 * enrollments. The remote lookups run with the caller's transaction
 * suspended ({@link Propagation#NOT_SUPPORTED}) so no database transaction is
 * held while the Gateway answers, mirroring the saga's rule for remote calls.
 */
@Service
@RequiredArgsConstructor
public class MembershipRevalidationServiceImpl implements MembershipRevalidationService {

    /**
     * Orders store, used only to read the cohort and student ids.
     */
    private final OrderRepository orderRepository;

    /**
     * Cursos client answering the membership and the student enrollments.
     */
    private final CourseCohortClient courseCohortClient;

    /**
     * {@inheritDoc}
     *
     * <p>The remote Cursos lookups run with the caller's database
     * transaction suspended ({@link Propagation#NOT_SUPPORTED}), so no
     * transaction is held while the Gateway answers.</p>
     */
    @Override
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public boolean isNoLongerValid(Long orderId) {
        OrderEntity order = orderRepository.findByIdAndDeletedFalse(orderId).orElse(null);
        if (order == null) {
            return false;
        }
        String cohortId = order.getCourseId();
        String studentId = order.getStudentId();
        if (isBlank(cohortId) || isBlank(studentId)) {
            return true;
        }
        UUID organizationId = order.getOrganizationId();
        CohortMembership membership = courseCohortClient.findMembership(organizationId, cohortId, studentId);
        if (!membership.isCohortActive()) {
            return true;
        }
        boolean enrolled = membership.access().map(CourseMembership::isEnrolled).orElse(false);
        if (!enrolled) {
            return true;
        }
        List<StudentCohortEnrollmentResponseDto> enrollments =
                courseCohortClient.listStudentEnrollments(organizationId, studentId);
        return !hasValidatedEnrollment(enrollments, cohortId);
    }

    /**
     * Tells whether the student still holds a validated enrollment in the
     * order's cohort.
     *
     * @param enrollments validated enrollments returned by Cursos, possibly
     *     null for a misbehaving client
     * @param cohortId    cohort of the order
     * @return {@code true} when a validated enrollment matches the cohort
     */
    private static boolean hasValidatedEnrollment(
            List<StudentCohortEnrollmentResponseDto> enrollments, String cohortId) {
        if (enrollments == null) {
            return false;
        }
        for (StudentCohortEnrollmentResponseDto enrollment : enrollments) {
            if (enrollment != null && cohortId.equals(enrollment.cohortId())) {
                return true;
            }
        }
        return false;
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
