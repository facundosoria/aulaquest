package ar.edu.utn.frc.tup.p4.services.courseCohort;

import ar.edu.utn.frc.tup.p4.dtos.CohortArchiveConflictCodeDto;
import ar.edu.utn.frc.tup.p4.entities.CohortMembership;
import ar.edu.utn.frc.tup.p4.entities.CohortStatus;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.EnrollmentStatus;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.CourseCohortArchived;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.repositories.EnrollmentRepository;
import ar.edu.utn.frc.tup.p4.security.CurrentUserProvider;
import ar.edu.utn.frc.tup.p4.services.survey.CohortSurveyActivationService;
import org.hibernate.Hibernate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Archives a Course Cohort (US-06): closes the course formally once
 * {@link CohortArchiveRules} confirms nothing academic is left pending, and
 * announces it with COURSE_COHORT_ARCHIVED once the archive commits.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class CourseCohortArchiveService {

    /** Records who was blocked from archiving and who archived, with the instant. */
    private static final Logger LOG = LoggerFactory.getLogger(CourseCohortArchiveService.class);

    /** Persistence repository for Course Cohort entities. */
    private final CourseCohortRepository courseCohortRepository;

    /** Counts the denominator independently from the grouped status query. */
    private final EnrollmentRepository enrollmentRepository;

    /** Resolves cohort membership and write access for the authenticated user. */
    private final CourseCohortService courseCohortService;

    /** Checks that nothing academic is left pending. */
    private final CohortArchiveRules archiveRules;

    /** Supplies the authenticated user performing the request. */
    private final CurrentUserProvider currentUserProvider;

    /** Hands the archive event to {@link CohortArchivedDispatcher}. */
    private final ApplicationEventPublisher applicationEvents;

    /** Activates an academic evaluation survey for the archived cohort. */
    private final CohortSurveyActivationService surveyActivationService;

    /** Who the Notifications bell addresses the archive to. */
    private final CohortNoticeRecipients noticeRecipients;

    /**
     * @param cohorts persistence for Course Cohorts
     * @param enrollments repository for managing enrollments
     * @param cohortService resolves cohort membership and write access
     * @param rules archive preconditions
     * @param userProvider authenticated user supplier
     * @param events Spring application event publisher
     * @param surveyActivator academic evaluation survey activator
     * @param recipients resolves who the archive notice is for
     */
    public CourseCohortArchiveService(CourseCohortRepository cohorts,
                                      EnrollmentRepository enrollments,
                                      CourseCohortService cohortService,
                                      CohortArchiveRules rules,
                                      CurrentUserProvider userProvider,
                                      ApplicationEventPublisher events,
                                      CohortSurveyActivationService surveyActivator,
                                      CohortNoticeRecipients recipients) {
        this.courseCohortRepository = cohorts;
        this.enrollmentRepository = enrollments;
        this.courseCohortService = cohortService;
        this.archiveRules = rules;
        this.currentUserProvider = userProvider;
        this.applicationEvents = events;
        this.surveyActivationService = surveyActivator;
        this.noticeRecipients = recipients;
    }

    /**
     * Archives an ACTIVE cohort. Only a GESTOR or a professor assigned with
     * write permission can archive.
     *
     * @param cohortId Course Cohort identifier
     * @return the archived Course Cohort
     */
    @Transactional
    public CourseCohort archive(UUID cohortId) {
        CourseCohort cohort = courseCohortRepository.findByIdAndActiveTrueForUpdate(cohortId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Course Cohort not found"));

        CohortMembership membership = courseCohortService.getMembership(cohortId);
        UUID actorId = currentUserProvider.getUserId();
        boolean hasAssignment = courseCohortService.hasTeachingAssignment(cohortId, actorId);
        boolean authorized = hasAssignment ? membership.isCanWrite() : courseCohortService.canArchiveAnyCohort();
        if (!authorized) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, CourseCohortService.FORBIDDEN_MESSAGE);
        }
        try {
            archiveRules.assertCanArchive(cohort);
        } catch (CohortArchiveConflictException blocked) {
            LOG.warn("Archive of Course Cohort {} blocked for {} at {} by user {}: {}", cohortId,
                    blocked.getConflictCode().getValue(), Instant.now(), currentUserProvider.getUserId(),
                    blocked.getReason());
            throw blocked;
        }

        Instant archivedAt = Instant.now();
        cohort.setStatus(CohortStatus.ARCHIVED);
        // El codigo ya no sirve: se libera para que otra cohorte lo reutilice.
        cohort.setInvitationCode(null);
        cohort.setLastUpdatedUser(currentUserProvider.getUserId());
        cohort.setLastUpdatedDatetime(LocalDateTime.ofInstant(archivedAt, ZoneId.systemDefault()));
        CourseCohort archived = courseCohortRepository.save(cohort);
        Hibernate.initialize(archived.getCourseBase());
        Hibernate.initialize(archived.getProfessors());
        surveyActivationService.activateSurveyForCohort(archived, actorId);

        Map<String, Long> finalAcademicStatusCounts = buildFinalAcademicStatusCounts(archived.getId());
        long validatedEnrollments = enrollmentRepository.countByCourseCohortIdAndStatusAndActiveTrue(
                archived.getId(), EnrollmentStatus.VALIDATED);
        long countedEnrollments = finalAcademicStatusCounts.values().stream().mapToLong(Long::longValue).sum();
        if (countedEnrollments != validatedEnrollments) {
            // A student validated between the rules check and this count has no final status yet:
            // the same conflict the rules report, so the transaction rolls back with a 409.
            throw new CohortArchiveConflictException(CohortArchiveConflictCodeDto.MISSING_FINAL_ACADEMIC_STATUS,
                    (validatedEnrollments - countedEnrollments) + " enrollment(s) have no final academic status");
        }
        applicationEvents.publishEvent(new CourseCohortArchived(
                archived.getId(), archived.getCourseBase().getId(), actorId,
                noticeRecipients.staffAndStudents(archived.getId(), actorId), archivedAt,
                finalAcademicStatusCounts, validatedEnrollments));
        LOG.info("Course Cohort {} archived at {} by user {}", archived.getId(), archivedAt, actorId);
        return archived;
    }

    /**
     * Builds the aggregate final academic status counts for validated active enrollments.
     *
     * @param cohortId cohort identifier
     * @return ordered status counts, keyed by the stored final academic status code
     */
    private Map<String, Long> buildFinalAcademicStatusCounts(UUID cohortId) {
        Map<String, Long> counts = new LinkedHashMap<>();
        for (EnrollmentRepository.AcademicStatusCount row : enrollmentRepository.countFinalAcademicStatusByCohort(
                cohortId, EnrollmentStatus.VALIDATED)) {
            String status = row.getFinalAcademicStatus();
            Long count = row.getCount();
            if (status != null && count != null) {
                counts.put(status, count);
            }
        }
        return counts;
    }
}
