package com.utn.socialnotifications.bienestar.repository;

import com.utn.socialnotifications.bienestar.model.WellbeingMessageSent;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Repository for the messages already shown, used by the variant rotation.
 */
@SuppressWarnings("PMD.CommentSize")
public interface WellbeingMessageSentRepository extends JpaRepository<WellbeingMessageSent, Long> {

    /**
     * Finds the most recently shown messages of one key, newest first.
     *
     * @param studentId student identifier.
     * @param courseId course identifier.
     * @param templateKey template key.
     * @param pageable window size.
     * @return shown messages, newest first.
     */
    List<WellbeingMessageSent> findByStudentIdAndCourseIdAndTemplateKeyOrderByShownAtDesc(
            UUID studentId, UUID courseId, String templateKey, Pageable pageable);
}
