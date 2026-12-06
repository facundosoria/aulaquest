package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.clients.CourseCohortClient;
import ar.edu.utn.frc.tup.p4.exceptions.CourseMarketDisabledException;
import ar.edu.utn.frc.tup.p4.models.CohortMembership;
import ar.edu.utn.frc.tup.p4.services.CourseMarketAvailabilityService;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Implementation of {@link CourseMarketAvailabilityService} (US-7362).
 *
 * <p>Consults Cursos via {@link CourseCohortClient} to evaluate if the cohort
 * is active. Any status other than {@code ACTIVE} disables the market.</p>
 */
@Service
@RequiredArgsConstructor
public class CourseMarketAvailabilityServiceImpl implements CourseMarketAvailabilityService {

    /**
     * Logger instance.
     */
    private static final Logger LOGGER = LoggerFactory.getLogger(CourseMarketAvailabilityServiceImpl.class);

    /**
     * Client to query cohort membership and status in Cursos.
     */
    private final CourseCohortClient courseCohortClient;

    /**
     * {@inheritDoc}
     */
    @Override
    public CohortMembership requireEnabled(String courseId, String userId) {
        CohortMembership membership = courseCohortClient.findMembership(courseId, userId);
        if (!membership.isCohortActive()) {
            LOGGER.warn("Rejected: course market disabled: courseId={}, cohortStatus={}",
                    courseId, membership.cohortStatus() == null ? "unavailable" : membership.cohortStatus());
            throw new CourseMarketDisabledException(courseId);
        }
        return membership;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean isEnabled(String courseId, String userId) {
        return courseCohortClient.findMembership(courseId, userId).isCohortActive();
    }
}
