package ar.edu.utn.frc.tup.p4.services.invitation;

import ar.edu.utn.frc.tup.p4.configs.InvitationProperties;
import ar.edu.utn.frc.tup.p4.entities.CohortStatus;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.InvitationStatus;
import ar.edu.utn.frc.tup.p4.entities.StudentRoster;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.repositories.EnrollmentRepository;
import ar.edu.utn.frc.tup.p4.repositories.StudentRosterRepository;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

/**
 * Turns roster entries into invitation batches. The entries are marked
 * PENDING_SEND in the same transaction that asks for the invitation, and the
 * request is published once that transaction commits, so a rollback never
 * invites anybody. The state is the queue: if the publication fails, the job
 * finds the entries still PENDING_SEND and publishes the same batch again.
 */
@Service
public class InvitationService {

    /** Roster persistence access. */
    private final StudentRosterRepository rosterRepository;

    /** Course Cohort persistence access. */
    private final CourseCohortRepository cohortRepository;

    /** Enrollment persistence access, to leave out students already enrolled. */
    private final EnrollmentRepository enrollmentRepository;

    /** Carries each batch request to the after-commit dispatcher. */
    private final ApplicationEventPublisher events;

    /** Batch size. */
    private final InvitationProperties properties;

    /**
     * Creates the invitation service.
     * @param rosters roster persistence access
     * @param cohorts Course Cohort persistence access
     * @param enrollments Enrollment persistence access
     * @param applicationEvents Spring application event publisher
     * @param invitationProperties invitation settings
     */
    public InvitationService(StudentRosterRepository rosters, CourseCohortRepository cohorts,
                             EnrollmentRepository enrollments, ApplicationEventPublisher applicationEvents,
                             InvitationProperties invitationProperties) {
        this.rosterRepository = rosters;
        this.cohortRepository = cohorts;
        this.enrollmentRepository = enrollments;
        this.events = applicationEvents;
        this.properties = invitationProperties;
    }

    /**
     * Invites every entry of an ACTIVE cohort that nobody invited yet: the
     * whole roster on activation, or what a cohort active before the feature
     * still holds.
     * @param courseCohortId cohort to invite
     * @return number of entries that were invited
     * @throws IllegalStateException when the cohort is not ACTIVE
     */
    @Transactional
    public int inviteNotInvited(UUID courseCohortId) {
        CourseCohort cohort = cohortRepository.findById(courseCohortId).orElseThrow();
        if (cohort.getStatus() != CohortStatus.ACTIVE) {
            throw new IllegalStateException("Cannot invite a Course Cohort that is not ACTIVE");
        }
        return invite(cohort, rosterRepository
                .findByCourseCohortIdAndInvitationStatusAndActiveTrueOrderByCreatedDatetimeAscIdAsc(
                        courseCohortId, InvitationStatus.NOT_INVITED), false);
    }

    /**
     * Invites the entries just loaded when the cohort is already ACTIVE. In a
     * draft cohort they wait for the activation, which invites the whole roster.
     * @param courseCohortId cohort the entries were loaded into
     * @param loaded entries just stored
     * @return number of entries that were invited
     */
    @Transactional
    public int inviteLoaded(UUID courseCohortId, Collection<StudentRoster> loaded) {
        CourseCohort cohort = cohortRepository.findById(courseCohortId).orElseThrow();
        if (cohort.getStatus() != CohortStatus.ACTIVE) {
            return 0;
        }
        return invite(cohort, new ArrayList<>(loaded), false);
    }

    /**
     * Invites the given entries again, replacing the links already sent.
     * @param cohort cohort the entries belong to
     * @param rows entries to invite again
     * @return number of entries that were invited
     */
    @Transactional
    public int resend(CourseCohort cohort, Collection<StudentRoster> rows) {
        return invite(cohort, new ArrayList<>(rows), true);
    }

    private int invite(CourseCohort cohort, List<StudentRoster> candidates, boolean resend) {
        List<StudentRoster> toInvite = new ArrayList<>();
        for (StudentRoster row : candidates) {
            if (isEnrolled(cohort, row)) {
                InvitationTransitions.enrolled(row);
            } else {
                toInvite.add(row);
            }
        }
        Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
        int batchSize = Math.max(1, properties.getBatchSize());
        for (int from = 0; from < toInvite.size(); from += batchSize) {
            List<StudentRoster> batch = toInvite.subList(from, Math.min(from + batchSize, toInvite.size()));
            UUID batchId = UUID.randomUUID();
            batch.forEach(row -> markPending(row, batchId, resend, now));
            events.publishEvent(InvitationRequests.create(cohort, batchId, resend, batch));
        }
        rosterRepository.saveAll(candidates);
        return toInvite.size();
    }

    /**
     * A student who already has an active enrollment in the cohort is not
     * invited again: the entry is simply marked as enrolled.
     * @param cohort cohort being invited
     * @param row entry to check
     * @return true when the entry's student already has an active enrollment
     */
    private boolean isEnrolled(CourseCohort cohort, StudentRoster row) {
        return row.getStudentId() != null && enrollmentRepository
                .existsByCourseCohortIdAndStudentIdAndActiveTrue(cohort.getId(), row.getStudentId());
    }

    private void markPending(StudentRoster row, UUID batchId, boolean resend, Instant now) {
        row.setInvitationStatus(InvitationStatus.PENDING_SEND);
        row.setInvitedAt(now);
        row.setLastAttemptAt(now);
        row.setSendAttempts(1);
        row.setLastBatchId(batchId);
        row.setLastBatchResend(resend);
        row.setAlertedAt(null);
        row.setBouncedAt(null);
        row.setBounceReason(null);
    }
}
