package com.utn.socialnotifications.notifications.externalgroup;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * One-time Discord bot invite states.
 */
public interface CourseDiscordBotInviteRepository extends JpaRepository<CourseDiscordBotInvite, UUID> {

    /**
     * Finds a state that has not been consumed.
     *
     * @param stateHash SHA-256 hex of the raw state.
     * @return the unused row, if any.
     */
    Optional<CourseDiscordBotInvite> findByStateHashAndUsedAtIsNull(String stateHash);

    /**
     * Lists states a professor can still use for a course.
     *
     * @param courseId course identifier.
     * @param professorUserId professor identifier.
     * @return unused states.
     */
    List<CourseDiscordBotInvite> findByCourseIdAndProfessorUserIdAndUsedAtIsNull(UUID courseId,
                                                                                 UUID professorUserId);
}
