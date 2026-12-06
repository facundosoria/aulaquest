package ar.edu.utn.frc.tup.p4.community.moderation.services;

import ar.edu.utn.frc.tup.p4.community.cohorts.repositories.CohortModeratorAssignmentJpaRepository;
import ar.edu.utn.frc.tup.p4.community.integration.courses.CourseClient;
import ar.edu.utn.frc.tup.p4.community.integration.kafka.CommunityEventPublisher;
import ar.edu.utn.frc.tup.p4.community.moderation.entities.ContentReportEntity;
import ar.edu.utn.frc.tup.p4.community.moderation.repositories.ContentReportJpaRepository;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Decides who hears about a new report. Only the report that makes the pending
 * queue of a cohort stop being empty notifies, so a burst of reports does not
 * fill the bell of every moderator.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public class ReportCreatedNotices {

    /** Component logger. */
    private static final Logger LOG = LoggerFactory.getLogger(ReportCreatedNotices.class);

    /** Content reports repository, used to read the pending queue. */
    private final ContentReportJpaRepository reports;

    /** Student moderator assignments of the community. */
    private final CohortModeratorAssignmentJpaRepository assignments;

    /** Client that knows the teaching staff of a cohort. */
    private final CourseClient courseClient;

    /** Publisher that records the event on the outbox. */
    private final CommunityEventPublisher publisher;

    /**
     * Creates the component.
     *
     * @param pReports content reports repository
     * @param pAssignments student moderator assignments repository
     * @param pCourseClient client that knows the teaching staff
     * @param pPublisher community event publisher
     */
    public ReportCreatedNotices(final ContentReportJpaRepository pReports,
                                final CohortModeratorAssignmentJpaRepository pAssignments,
                                final CourseClient pCourseClient,
                                final CommunityEventPublisher pPublisher) {
        this.reports = pReports;
        this.assignments = pAssignments;
        this.courseClient = pCourseClient;
        this.publisher = pPublisher;
    }

    /**
     * Resolves who must hear about the report about to be created. It calls
     * tpi-course, so it runs before the write transaction opens.
     *
     * @param cohortId cohort of the report
     * @param organizationId organization persisted on the cohort community
     * @return the moderators to notify; empty when the queue already had reports
     */
    public Set<UUID> recipientsOfNextReport(final UUID cohortId, final UUID organizationId) {
        if (reports.existsByCohortIdAndStatus(cohortId, ContentReportEntity.STATUS_PENDING)) {
            return Set.of();
        }
        final Set<UUID> recipients = new LinkedHashSet<>(
                assignments.findActiveStudentUserIds(cohortId, Instant.now()));
        recipients.addAll(teachingStaff(cohortId, organizationId));
        return recipients;
    }

    // A report must not fail because the notice cannot reach everyone: the moderation tray still shows it.
    private Set<UUID> teachingStaff(final UUID cohortId, final UUID organizationId) {
        try {
            return courseClient.getActiveReportManagers(cohortId, organizationId);
        } catch (final CommunityException e) {
            LOG.warn("Se avisa del reporte sin el staff de la cohorte {}: {}", cohortId, e.getMessage());
            return Set.of();
        }
    }

    /**
     * Records the notices in the transaction that creates the report.
     *
     * @param report newly created report
     * @param recipients moderators resolved before the transaction
     */
    public void publish(final ContentReportEntity report, final Set<UUID> recipients) {
        recipients.forEach(recipient -> publisher.reportCreated(report, recipient));
    }
}
