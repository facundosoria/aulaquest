package ar.edu.utn.frc.tup.p4.services.courseCohort;

import ar.edu.utn.frc.tup.p4.entities.Enrollment;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.StudentGroupChanged;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

/** Builds the group-change payload and hands it to the after-commit dispatcher. */
@Service
public class StudentGroupChangedEventPublisher {

    /** Carries the payload to the after-commit dispatcher. */
    private final ApplicationEventPublisher applicationEvents;

    /**
     * Creates the publisher.
     * @param events Spring application event publisher
     */
    public StudentGroupChangedEventPublisher(ApplicationEventPublisher events) {
        this.applicationEvents = events;
    }

    /**
     * Announces a completed student move between cohort groups.
     * @param enrollment student enrollment that moved
     * @param previousGroupIds active group ids before the replacement
     * @param targetGroupId active group id after the replacement
     * @param actorUserId user who made the change
     * @param changedAt wall-clock time of the persisted membership changes
     */
    public void studentGroupChanged(Enrollment enrollment, List<UUID> previousGroupIds,
                                    UUID targetGroupId, UUID actorUserId, LocalDateTime changedAt) {
        applicationEvents.publishEvent(new StudentGroupChanged(
                enrollment.getId(),
                enrollment.getCourseCohort().getId(),
                enrollment.getStudentId(),
                List.copyOf(previousGroupIds),
                targetGroupId,
                actorUserId,
                changedAt.atZone(ZoneId.systemDefault()).toInstant()));
    }
}
