package com.utn.socialnotifications.notifications.externalgroup;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Answers of the students to the invites of their course groups.
 */
@SuppressWarnings("PMD.CommentSize")
public interface ExternalInvitationDecisionRepository extends JpaRepository<ExternalInvitationDecision, UUID> {

    /**
     * Answers of one student in some courses.
     *
     * @param userId student.
     * @param courseIds courses to look in.
     * @return the answers, whatever invite they were for.
     */
    List<ExternalInvitationDecision> findByUserIdAndCourseIdIn(UUID userId, Collection<UUID> courseIds);

    /**
     * Answers given to one invite of a course group, by any student.
     *
     * @param courseId course.
     * @param channel group.
     * @param inviteUrl invite.
     * @return the answers.
     */
    List<ExternalInvitationDecision> findByCourseIdAndChannelAndInviteUrl(UUID courseId,
                                                                         ExternalGroupChannel channel,
                                                                         String inviteUrl);

    /**
     * The answer of one student to one invite, if they gave one.
     *
     * @param userId student.
     * @param courseId course.
     * @param channel group.
     * @param inviteUrl invite.
     * @return the answer.
     */
    Optional<ExternalInvitationDecision> findByUserIdAndCourseIdAndChannelAndInviteUrl(
            UUID userId, UUID courseId, ExternalGroupChannel channel, String inviteUrl);
}
