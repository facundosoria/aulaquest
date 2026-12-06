package ar.edu.utn.frc.tup.p4.reporting.services.practice;

import ar.edu.utn.frc.tup.p4.reporting.dtos.practice.PracticeSummaryResponse;
import ar.edu.utn.frc.tup.p4.reporting.entities.CourseOrganization;
import ar.edu.utn.frc.tup.p4.reporting.entities.PracticeCourseSummary;
import ar.edu.utn.frc.tup.p4.reporting.repositories.CourseOrganizationRepository;
import ar.edu.utn.frc.tup.p4.reporting.repositories.PracticeCourseSummaryRepository;
import ar.edu.utn.frc.tup.p4.reporting.services.access.TenantContext;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

// Each course is stored in a transaction of its own and with the SYSTEM
// scope, the one of the maintenance jobs: the refresh has no caller. The
// call to Practicals is never inside one of these transactions.
/**
 * Writes the attempt counts that the refresh reads from Practicals (T05),
 * one course at a time, and lists the courses it has to ask for.
 */
@Component
@RequiredArgsConstructor
public class PracticeSummaryStore {

    /** Organization each course was registered under, from the events of Courses. */
    private final CourseOrganizationRepository courseOrganizationRepository;

    /** Stored counts of the courses. */
    private final PracticeCourseSummaryRepository summaryRepository;

    /** Internal organization-wide scope for maintenance. */
    private final TenantContext tenantContext;

    /**
     * Lists the courses whose organization is known, sorted by course id.
     * It is not read-only on purpose: a read-only transaction switches to the
     * restricted read role, and this maintenance listing keeps the application user.
     *
     * @return the courses to ask Practicals for, empty when none is known
     */
    @Transactional
    public List<CourseOrganization> coursesToRefresh() {
        tenantContext.applySystemScope();
        return courseOrganizationRepository.findAll(Sort.by("courseId"));
    }

    /**
     * Stores the counters of a course, replacing the previous ones.
     *
     * @param courseId course cohort
     * @param organizationId organization that owns the course
     * @param attempts coherent counters Practicals answered
     * @param syncedAt moment of the answer
     */
    @Transactional
    public void save(String courseId, UUID organizationId, PracticeSummaryResponse.Attempts attempts,
                     OffsetDateTime syncedAt) {
        tenantContext.applySystemScope();
        summaryRepository.save(new PracticeCourseSummary(courseId, organizationId, attempts.getTotal(),
                attempts.getSubmitted(), attempts.getLate(), syncedAt));
    }

    /**
     * Forgets the counters of a course that has no attempts any more.
     *
     * @param courseId course cohort
     */
    @Transactional
    public void remove(String courseId) {
        tenantContext.applySystemScope();
        summaryRepository.deleteById(courseId);
    }
}
