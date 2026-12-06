package com.utn.socialnotifications.notifications.integration.profile;

import com.utn.socialnotifications.notifications.model.StudentProfileStatus;
import com.utn.socialnotifications.notifications.repository.StudentProfileStatusRepository;
import java.util.List;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Service;

/**
 * Real database-backed implementation of {@link PerfilStatusProvider} querying the local
 * projection table fed by user lifecycle events.
 */
@Service
@Primary
@SuppressWarnings("PMD.CommentSize")
public final class JpaPerfilStatusProvider implements PerfilStatusProvider {

    /** Logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(JpaPerfilStatusProvider.class);

    /** Repository for student profile status projections. */
    private final StudentProfileStatusRepository studentProfileStatusRepository;

    /**
     * Constructs the provider with required repository.
     *
     * @param repository student profile status repository.
     */
    public JpaPerfilStatusProvider(final StudentProfileStatusRepository repository) {
        this.studentProfileStatusRepository = Objects.requireNonNull(
                repository, "repository must not be null");
    }

    @Override
    public List<StudentAccountStatus> findActiveStudentsStatus() {
        LOGGER.debug("Fetching active student statuses from local projection");
        final List<StudentProfileStatus> activeStudents = studentProfileStatusRepository.findByActiveTrue();

        return activeStudents.stream()
                .map(this::toDto)
                .toList();
    }

    private StudentAccountStatus toDto(final StudentProfileStatus entity) {
        return new StudentAccountStatus(
                entity.getStudentId(),
                entity.getOrganizationId(),
                entity.getFirstLoginAt(),
                entity.isProfileCompleted(),
                entity.getTourCompletedAt()
        );
    }
}
