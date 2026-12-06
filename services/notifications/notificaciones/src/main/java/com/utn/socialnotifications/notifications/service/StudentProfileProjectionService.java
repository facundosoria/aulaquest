package com.utn.socialnotifications.notifications.service;

import com.utn.socialnotifications.notifications.model.StudentProfileStatus;
import com.utn.socialnotifications.notifications.repository.StudentProfileStatusRepository;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Domain service managing the local projection of student profile and onboarding status.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class StudentProfileProjectionService {

    /** Logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(StudentProfileProjectionService.class);

    /** Repository for projection persistence. */
    private final StudentProfileStatusRepository studentProfileStatusRepository;

    /**
     * Constructs the projection service with required repository.
     *
     * @param repository student profile status repository.
     */
    public StudentProfileProjectionService(final StudentProfileStatusRepository repository) {
        this.studentProfileStatusRepository = Objects.requireNonNull(
                repository, "repository must not be null");
    }

    /**
     * Handles student registered event, initializing or activating the projection.
     *
     * @param studentId target student UUID.
     * @param organizationId organization the event named.
     * @param registeredAt registration timestamp.
     */
    @Transactional
    public void onStudentRegistered(final UUID studentId, final UUID organizationId, final Instant registeredAt) {
        final Instant timestamp = registeredAt != null ? registeredAt : Instant.now();
        final Optional<StudentProfileStatus> existing = studentProfileStatusRepository.findById(studentId);

        if (existing.isPresent()) {
            final StudentProfileStatus entity = existing.get();
            final StudentProfileStatus updated = new StudentProfileStatus(
                    entity.getStudentId(),
                    entity.getOrganizationId(),
                    entity.getFirstLoginAt() != null ? entity.getFirstLoginAt() : timestamp,
                    entity.isProfileCompleted(),
                    entity.getTourCompletedAt(),
                    true,
                    timestamp
            );
            studentProfileStatusRepository.save(updated);
        } else {
            final StudentProfileStatus created = new StudentProfileStatus(
                    studentId,
                    organizationId,
                    timestamp,
                    false,
                    null,
                    true,
                    timestamp
            );
            studentProfileStatusRepository.save(created);
        }

        LOGGER.info("Projected STUDENT-REGISTERED for student {}", studentId);
    }

    /**
     * Handles profile completed event.
     *
     * @param studentId target student UUID.
     * @param organizationId organization the event named.
     * @param completedAt completion timestamp.
     */
    @Transactional
    public void onProfileCompleted(final UUID studentId, final UUID organizationId, final Instant completedAt) {
        final Instant timestamp = completedAt != null ? completedAt : Instant.now();
        final Optional<StudentProfileStatus> existing = studentProfileStatusRepository.findById(studentId);

        if (existing.isPresent()) {
            final StudentProfileStatus entity = existing.get();
            entity.markProfileCompleted(timestamp);
            studentProfileStatusRepository.save(entity);
        } else {
            final StudentProfileStatus created = new StudentProfileStatus(
                    studentId,
                    organizationId,
                    timestamp,
                    true,
                    null,
                    true,
                    timestamp
            );
            studentProfileStatusRepository.save(created);
        }

        LOGGER.info("Projected PROFILE-COMPLETED for student {}", studentId);
    }

    /**
     * Handles guided tour completed event.
     *
     * @param studentId target student UUID.
     * @param organizationId organization the event named.
     * @param completedAt completion timestamp.
     */
    @Transactional
    public void onTourCompleted(final UUID studentId, final UUID organizationId, final Instant completedAt) {
        final Instant timestamp = completedAt != null ? completedAt : Instant.now();
        final Optional<StudentProfileStatus> existing = studentProfileStatusRepository.findById(studentId);

        if (existing.isPresent()) {
            final StudentProfileStatus entity = existing.get();
            entity.markTourCompleted(timestamp);
            studentProfileStatusRepository.save(entity);
        } else {
            final StudentProfileStatus created = new StudentProfileStatus(
                    studentId,
                    organizationId,
                    timestamp,
                    false,
                    timestamp,
                    true,
                    timestamp
            );
            studentProfileStatusRepository.save(created);
        }

        LOGGER.info("Projected TOUR-COMPLETED for student {}", studentId);
    }

    /**
     * Handles account deactivated event.
     *
     * @param studentId target student UUID.
     * @param organizationId organization the event named.
     * @param deactivatedAt deactivation timestamp.
     */
    @Transactional
    public void onAccountDeactivated(final UUID studentId, final UUID organizationId, final Instant deactivatedAt) {
        final Instant timestamp = deactivatedAt != null ? deactivatedAt : Instant.now();
        final Optional<StudentProfileStatus> existing = studentProfileStatusRepository.findById(studentId);

        if (existing.isPresent()) {
            final StudentProfileStatus entity = existing.get();
            entity.deactivate(timestamp);
            studentProfileStatusRepository.save(entity);
        } else {
            final StudentProfileStatus created = new StudentProfileStatus(
                    studentId,
                    organizationId,
                    null,
                    false,
                    null,
                    false,
                    timestamp
            );
            studentProfileStatusRepository.save(created);
        }

        LOGGER.info("Projected ACCOUNT-DEACTIVATED for student {}", studentId);
    }
}
