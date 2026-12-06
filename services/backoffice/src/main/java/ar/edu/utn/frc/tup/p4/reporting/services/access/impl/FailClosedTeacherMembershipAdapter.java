package ar.edu.utn.frc.tup.p4.reporting.services.access.impl;

import ar.edu.utn.frc.tup.p4.reporting.services.access.TeacherMembershipPort;
import jakarta.annotation.PostConstruct;
import lombok.NoArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Teacher membership while the T02 contract (C3) is not signed: nobody is a
 * member, so a professor gets 403 and only ADMIN reads the reports (D-04).
 */
@Slf4j
@Component
@NoArgsConstructor
@ConditionalOnProperty(name = "reporting.access.t02-membership-enabled", havingValue = "false",
        matchIfMissing = true)
public class FailClosedTeacherMembershipAdapter implements TeacherMembershipPort {

    /**
     * Warns at startup: with the integration off, no teacher membership is
     * confirmed, so the reads that need it are denied (#385).
     */
    @PostConstruct
    void warnFailClosed() {
        log.warn("reporting.access.t02-membership-enabled=false: no teacher membership is confirmed, so the "
                + "report reads that require it are denied; set REPORTING_T02_MEMBERSHIP_ENABLED=true to ask T02");
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean isMember(String courseId, String teacherId, String organizationId) {
        log.debug("Teacher membership of {} in {} denied: T02 integration is disabled", teacherId, courseId);
        return false;
    }
}
