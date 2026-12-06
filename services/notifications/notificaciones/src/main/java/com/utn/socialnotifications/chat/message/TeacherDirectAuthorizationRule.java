package com.utn.socialnotifications.chat.message;

import com.utn.socialnotifications.chat.conversation.ParticipantRole;
import com.utn.socialnotifications.chat.conversation.RoomKind;
import com.utn.socialnotifications.chat.course.model.CourseStatus;
import com.utn.socialnotifications.chat.course.service.CourseProjectionService;
import com.utn.socialnotifications.chat.dto.ConversationResponse;
import com.utn.socialnotifications.chat.model.AuthorRole;
import com.utn.socialnotifications.chat.model.ChatChannelMember;
import com.utn.socialnotifications.chat.repository.ChatChannelMemberRepository;
import com.utn.socialnotifications.chat.repository.ChatMessageRepository;
import com.utn.socialnotifications.chat.teacher.TeacherStudentRelationshipService;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * Teacher-student rule (HU3/4, T02 and T04).
 *
 * <p>It runs before the generic {@link RoomWriteRule}. For a TEACHER_DIRECT room it requires the
 * historical link (a teacher may only reach a student they taught), and it enforces the asymmetry: in
 * a course that ended or was disabled a student may only reply once the teacher opened the
 * conversation. A refusal is 403, which is what the story fixes for both cases.</p>
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 1)
@SuppressWarnings({"PMD.AtLeastOneConstructor", "PMD.CommentSize"})
public final class TeacherDirectAuthorizationRule implements AuthorizationRule {

    /** Channel memberships, to read the roles of both sides. */
    private final ChatChannelMemberRepository memberRepository;

    /** Messages, to know whether the teacher already wrote. */
    private final ChatMessageRepository messageRepository;

    /** Local course projection, for the course state. */
    private final CourseProjectionService projections;

    /** Historical teacher-student link. */
    private final TeacherStudentRelationshipService relationship;

    /**
     * Creates the rule.
     *
     * @param members membership repository.
     * @param messages message repository.
     * @param projectionService local course projection.
     * @param relationshipService historical teacher-student link.
     */
    public TeacherDirectAuthorizationRule(final ChatChannelMemberRepository members,
                                          final ChatMessageRepository messages,
                                          final CourseProjectionService projectionService,
                                          final TeacherStudentRelationshipService relationshipService) {
        this.memberRepository = members;
        this.messageRepository = messages;
        this.projections = projectionService;
        this.relationship = relationshipService;
    }

    @Override
    public Optional<DenialReason> check(final SendContext context) {
        final ConversationResponse room = context.room();
        if (room.kind() != RoomKind.STUDENT_TEACHER) {
            return Optional.empty();
        }
        if (!room.memberIds().contains(context.senderId())) {
            return Optional.of(DenialReason.NOT_A_MEMBER);
        }
        final List<ChatChannelMember> members = memberRepository.findByChannelIdAndLeftAtIsNull(room.id());
        final UUID teacherId = idWithRole(members, ParticipantRole.PROFESSOR);
        final UUID studentId = idWithRole(members, ParticipantRole.STUDENT);
        if (teacherId == null || studentId == null || !relationship.linked(teacherId, studentId)) {
            return Optional.of(DenialReason.NOT_ALLOWED);
        }
        if (isEnded(room) && isStudent(members, context.senderId())
                && !messageRepository.existsByChannelIdAndAuthorRole(room.id(), AuthorRole.PROFESSOR)) {
            return Optional.of(DenialReason.NOT_ALLOWED);
        }
        return Optional.empty();
    }

    /**
     * Returns whether the course that links the pair already ended or was disabled.
     *
     * @param room the room as the sender sees it.
     * @return true for ARCHIVED or DISABLED.
     */
    private boolean isEnded(final ConversationResponse room) {
        if (room.courseId() == null) {
            return false;
        }
        final CourseStatus status = projections.courseStatus(room.courseId());
        return status == CourseStatus.ARCHIVED || status == CourseStatus.DISABLED;
    }

    /**
     * Finds the identifier of the member holding a role.
     *
     * @param members active members.
     * @param role role to match.
     * @return the identifier, or null when nobody holds that role.
     */
    private UUID idWithRole(final List<ChatChannelMember> members, final ParticipantRole role) {
        return members.stream()
                .filter(member -> member.getMemberRole() == role)
                .map(ChatChannelMember::getUserId)
                .findFirst()
                .orElse(null);
    }

    /**
     * Returns whether the sender holds the student role in the room.
     *
     * @param members active members.
     * @param senderId sender identifier.
     * @return true when the sender is the student side.
     */
    private boolean isStudent(final List<ChatChannelMember> members, final UUID senderId) {
        return members.stream().anyMatch(member -> member.getUserId().equals(senderId)
                && member.getMemberRole() == ParticipantRole.STUDENT);
    }
}
