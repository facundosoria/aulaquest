package ar.edu.utn.frc.tup.p4.services.restrictions;

import ar.edu.utn.frc.tup.p4.entities.CohortProfessorRole;
import ar.edu.utn.frc.tup.p4.entities.CohortStatus;
import ar.edu.utn.frc.tup.p4.entities.ContentRestrictionCondition;
import ar.edu.utn.frc.tup.p4.entities.ContentRestrictionSet;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.CourseSection;
import ar.edu.utn.frc.tup.p4.entities.RestrictionConditionType;
import ar.edu.utn.frc.tup.p4.events.CourseEventMessageKeys;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.CourseSectionAvailabilityChanged;
import ar.edu.utn.frc.tup.p4.events.CourseEventTypes;
import ar.edu.utn.frc.tup.p4.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.repositories.ContentRestrictionSetRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortProfessorRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.security.CurrentUserProvider;
import ar.edu.utn.frc.tup.p4.security.OrganizationScope;
import ar.edu.utn.frc.tup.p4.services.SectionAccessPolicy;
import ar.edu.utn.frc.tup.p4.services.outbox.OutboxEventPublisher;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Republishes current section availability windows so downstream services (such as llm-service RAG)
 * can rebuild their index filtering state.
 */
@Service
@SuppressWarnings({"PMD.AvoidInstantiatingObjectsInLoops", "PMD.CommentSize", "PMD.CognitiveComplexity"})
public class SectionAvailabilityReplayService {

    /** Roles authorized to write and manage cohort sections. */
    private static final List<CohortProfessorRole> WRITE_ROLES =
            List.of(CohortProfessorRole.GESTOR, CohortProfessorRole.PROFESSOR);

    /** Cohorts repository. */
    private final CourseCohortRepository cohortRepository;

    /** Restriction sets repository. */
    private final ContentRestrictionSetRepository restrictionSetRepository;

    /** Durable publisher of replayed events. */
    private final OutboxEventPublisher outbox;

    /** Shared cohort authorization policy. */
    private final SectionAccessPolicy accessPolicy;

    /** Authenticated identity supplier. */
    private final CurrentUserProvider currentUserProvider;

    /** Professor assignment repository. */
    private final CourseCohortProfessorRepository professorRepository;

    /**
     * Creates the replay service.
     *
     * @param cohortRepo course cohorts repository
     * @param restrictionSetRepo restriction sets repository
     * @param outboxPublisher durable publisher of replayed events
     * @param policy shared cohort authorization policy
     * @param userProvider authenticated identity supplier
     * @param professorRepo professor assignment repository
     */
    public SectionAvailabilityReplayService(CourseCohortRepository cohortRepo,
                                           ContentRestrictionSetRepository restrictionSetRepo,
                                           OutboxEventPublisher outboxPublisher,
                                           SectionAccessPolicy policy,
                                           CurrentUserProvider userProvider,
                                           CourseCohortProfessorRepository professorRepo) {
        this.cohortRepository = cohortRepo;
        this.restrictionSetRepository = restrictionSetRepo;
        this.outbox = outboxPublisher;
        this.accessPolicy = policy;
        this.currentUserProvider = userProvider;
        this.professorRepository = professorRepo;
    }

    /**
     * Emits one section availability snapshot per active section that has an active date condition.
     * Platform administrators replay all active cohorts; teaching staff only replay cohorts where
     * they hold an active write assignment.
     *
     * @return count of emitted snapshots
     */
    public int replayActiveSectionAvailabilities() {
        int count = 0;
        UUID organizationId = OrganizationScope.current();
        List<CourseCohort> activeCohorts;
        if (accessPolicy.canReplayAnyCohortAvailability()) {
            activeCohorts = organizationId == null
                    ? cohortRepository.findAllByActiveTrueAndStatus(CohortStatus.ACTIVE)
                    : cohortRepository.findAllByActiveTrueAndStatusAndCourseBaseOrganizationId(
                            CohortStatus.ACTIVE, organizationId);
        } else {
            activeCohorts = professorRepository.findActiveCohortsByProfessorIdAndRoles(
                    currentUserProvider.getUserId(), WRITE_ROLES, CohortStatus.ACTIVE, organizationId);
        }
        for (CourseCohort cohort : activeCohorts) {
            count += replayCohortSections(cohort);
        }
        return count;
    }

    /**
     * Emits section availability snapshots for a single cohort after verifying access.
     *
     * @param courseCohortId target cohort identifier
     * @return count of emitted snapshots
     */
    public int replayForCohort(UUID courseCohortId) {
        CourseCohort cohort = accessPolicy.requireActiveCohort(courseCohortId);
        OrganizationScope.requireVisible(cohort.getCourseBase().getOrganizationId());
        accessPolicy.assertCanWrite(courseCohortId, currentUserProvider.getUserId());
        return replayCohortSections(cohort);
    }

    private int replayCohortSections(CourseCohort cohort) {
        int count = 0;
        List<ContentRestrictionSet> sets = restrictionSetRepository
                .findByCourseSectionCourseCohortIdAndActiveTrue(cohort.getId());
        for (ContentRestrictionSet set : sets) {
            count += replaySet(cohort, set);
        }
        return count;
    }

    private int replaySet(CourseCohort cohort, ContentRestrictionSet set) {
        CourseSection section = set.getCourseSection();
        if (section == null || !section.isActive()) {
            return 0;
        }
        int count = 0;
        for (ContentRestrictionCondition cond : set.getActiveConditions()) {
            if (replayCondition(cohort, section, cond)) {
                count++;
            }
        }
        return count;
    }

    private boolean replayCondition(CourseCohort cohort, CourseSection section,
                                    ContentRestrictionCondition cond) {
        if (!cond.isActive() || cond.getType() != RestrictionConditionType.DATE) {
            return false;
        }
        Instant from = cond.getAvailableFrom() != null ? cond.getAvailableFrom().toInstant() : null;
        Instant until = cond.getAvailableUntil() != null ? cond.getAvailableUntil().toInstant() : null;
        if (from == null && until == null) {
            return false;
        }
        Instant changedAt = cond.getLastUpdatedDatetime() != null
                ? cond.getLastUpdatedDatetime().toInstant()
                : Instant.now();
        CourseSectionAvailabilityChanged payload = new CourseSectionAvailabilityChanged(
                cohort.getId(), section.getId(), from, until, changedAt);
        EventEnvelope<CourseSectionAvailabilityChanged> event = new EventEnvelope<>(
                UUID.randomUUID(),
                CourseEventTypes.COURSE_SECTION_AVAILABILITY_CHANGED,
                CourseEventTypes.COURSE_SECTION_AVAILABILITY_CHANGED_VERSION,
                Instant.now(),
                CourseEventTypes.EVENT_PRODUCER,
                payload);
        outbox.publish(CourseEventMessageKeys.forCohort(cohort.getId()), event);
        return true;
    }
}
