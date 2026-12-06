package com.utn.socialnotifications.notifications.externalgroup;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * One-time Telegram bind codes.
 */
public interface CourseExternalBindCodeRepository extends JpaRepository<CourseExternalBindCode, UUID> {

    /**
     * Finds a code that has not been consumed.
     *
     * @param codeHash SHA-256 hex of the raw code.
     * @return the unused row, if any.
     */
    Optional<CourseExternalBindCode> findByCodeHashAndUsedAtIsNull(String codeHash);

    /**
     * Lists codes a professor can still use for a course.
     *
     * @param courseId course identifier.
     * @param professorUserId professor identifier.
     * @return unused codes.
     */
    List<CourseExternalBindCode> findByCourseIdAndProfessorUserIdAndUsedAtIsNull(UUID courseId,
                                                                                  UUID professorUserId);
}
