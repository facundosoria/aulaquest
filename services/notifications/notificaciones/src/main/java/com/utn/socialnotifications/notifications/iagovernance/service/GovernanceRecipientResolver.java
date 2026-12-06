package com.utn.socialnotifications.notifications.iagovernance.service;

import com.utn.socialnotifications.notifications.iagovernance.model.AlertRecipient;
import com.utn.socialnotifications.notifications.iagovernance.model.CourseIaCalibration;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Resolves who must be alerted about a course's governance condition (G02 HU2/6).
 *
 * <p>The preventive scan (T03) and the deviation processor share this one resolver instead of each
 * keeping its own copy of the rule. The recipient is the titular docente of the course, who belongs to
 * the organization that owns it; no account outside that organization is alerted.
 */
@Component
@SuppressWarnings({"PMD.CommentSize", "PMD.AtLeastOneConstructor"})
public class GovernanceRecipientResolver {

    /** Logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(GovernanceRecipientResolver.class);

    /**
     * Resolves the recipients of an alert about a course.
     *
     * <p>A course whose titular is unknown has no recipient: it is logged, and the alert is not
     * addressed to anybody outside the organization.
     *
     * @param course projected course.
     * @return the recipients, possibly empty.
     */
    public List<AlertRecipient> resolve(final CourseIaCalibration course) {
        if (course.getTitularDocenteId() == null) {
            LOGGER.warn("Course {} has no titular docente in the projection; no one to alert",
                    course.getCourseId());
            return List.of();
        }
        return List.of(AlertRecipient.docente(course.getTitularDocenteId()));
    }
}
