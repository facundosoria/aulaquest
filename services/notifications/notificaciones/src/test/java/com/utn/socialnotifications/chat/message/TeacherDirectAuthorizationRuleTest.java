package com.utn.socialnotifications.chat.message;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.chat.conversation.ParticipantRole;
import com.utn.socialnotifications.chat.conversation.RoomAccess;
import com.utn.socialnotifications.chat.conversation.RoomKind;
import com.utn.socialnotifications.chat.course.model.CourseStatus;
import com.utn.socialnotifications.chat.course.service.CourseProjectionService;
import com.utn.socialnotifications.chat.dto.ConversationResponse;
import com.utn.socialnotifications.chat.model.AuthorRole;
import com.utn.socialnotifications.chat.model.ChatChannelMember;
import com.utn.socialnotifications.chat.repository.ChatChannelMemberRepository;
import com.utn.socialnotifications.chat.repository.ChatMessageRepository;
import com.utn.socialnotifications.chat.teacher.TeacherStudentRelationshipService;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * Unit tests of {@link TeacherDirectAuthorizationRule} (HU3/4, T02 and T04).
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("HU3/4 / T02 — Teacher direct authorization rule")
class TeacherDirectAuthorizationRuleTest {

    private static final UUID CHANNEL = UUID.randomUUID();
    private static final UUID COURSE = UUID.randomUUID();
    private static final UUID TEACHER = UUID.randomUUID();
    private static final UUID STUDENT = UUID.randomUUID();

    @Mock
    private ChatChannelMemberRepository memberRepository;

    @Mock
    private ChatMessageRepository messageRepository;

    @Mock
    private CourseProjectionService projections;

    @Mock
    private TeacherStudentRelationshipService relationship;

    @InjectMocks
    private TeacherDirectAuthorizationRule rule;

    @BeforeEach
    void setUp() {
        final List<ChatChannelMember> members = List.of(
                member(TEACHER, ParticipantRole.PROFESSOR),
                member(STUDENT, ParticipantRole.STUDENT));
        lenient().when(memberRepository.findByChannelIdAndLeftAtIsNull(CHANNEL)).thenReturn(members);
        lenient().when(relationship.linked(TEACHER, STUDENT)).thenReturn(true);
        lenient().when(projections.courseStatus(COURSE)).thenReturn(CourseStatus.ACTIVE);
    }

    @Test
    @DisplayName("The rule only acts on teacher-direct rooms")
    void onlyTeacherDirectRooms() {
        ConversationResponse direct = room(RoomKind.STUDENT_PAIR, RoomAccess.OPEN, List.of(TEACHER, STUDENT));
        assertTrue(rule.check(new SendContext(STUDENT, direct)).isEmpty());
    }

    @Test
    @DisplayName("An outsider is refused as not a member")
    void anOutsiderIsRefused() {
        assertEquals(Optional.of(DenialReason.NOT_A_MEMBER),
                rule.check(new SendContext(UUID.randomUUID(), room(RoomKind.STUDENT_TEACHER, RoomAccess.OPEN,
                        List.of(TEACHER, STUDENT)))));
    }

    @Test
    @DisplayName("Without a historical link the send is refused")
    void withoutALinkItIsRefused() {
        when(relationship.linked(TEACHER, STUDENT)).thenReturn(false);

        assertEquals(Optional.of(DenialReason.NOT_ALLOWED),
                rule.check(new SendContext(STUDENT, room(RoomKind.STUDENT_TEACHER, RoomAccess.OPEN,
                        List.of(TEACHER, STUDENT)))));
    }

    @Test
    @DisplayName("In an active course a linked member passes")
    void inAnActiveCourseItPasses() {
        assertTrue(rule.check(new SendContext(STUDENT, room(RoomKind.STUDENT_TEACHER, RoomAccess.OPEN,
                List.of(TEACHER, STUDENT)))).isEmpty());
    }

    @Test
    @DisplayName("In an ended course a student cannot start the thread")
    void aStudentCannotStartInAnEndedCourse() {
        when(projections.courseStatus(COURSE)).thenReturn(CourseStatus.ARCHIVED);
        when(messageRepository.existsByChannelIdAndAuthorRole(CHANNEL, AuthorRole.PROFESSOR)).thenReturn(false);

        assertEquals(Optional.of(DenialReason.NOT_ALLOWED),
                rule.check(new SendContext(STUDENT, room(RoomKind.STUDENT_TEACHER, RoomAccess.OPEN,
                        List.of(TEACHER, STUDENT)))));
    }

    @Test
    @DisplayName("A disabled course also gates the student")
    void aDisabledCourseGatesTheStudent() {
        when(projections.courseStatus(COURSE)).thenReturn(CourseStatus.DISABLED);
        when(messageRepository.existsByChannelIdAndAuthorRole(CHANNEL, AuthorRole.PROFESSOR)).thenReturn(false);

        assertEquals(Optional.of(DenialReason.NOT_ALLOWED),
                rule.check(new SendContext(STUDENT, room(RoomKind.STUDENT_TEACHER, RoomAccess.OPEN,
                        List.of(TEACHER, STUDENT)))));
    }

    @Test
    @DisplayName("A student may reply once the teacher wrote")
    void aStudentMayReplyAfterTheTeacher() {
        when(projections.courseStatus(COURSE)).thenReturn(CourseStatus.ARCHIVED);
        when(messageRepository.existsByChannelIdAndAuthorRole(CHANNEL, AuthorRole.PROFESSOR)).thenReturn(true);

        assertTrue(rule.check(new SendContext(STUDENT, room(RoomKind.STUDENT_TEACHER, RoomAccess.OPEN,
                List.of(TEACHER, STUDENT)))).isEmpty());
    }

    @Test
    @DisplayName("The teacher writes in an ended course without any prior message")
    void theTeacherWritesInAnEndedCourse() {
        when(projections.courseStatus(COURSE)).thenReturn(CourseStatus.ARCHIVED);

        assertTrue(rule.check(new SendContext(TEACHER, room(RoomKind.STUDENT_TEACHER, RoomAccess.OPEN,
                List.of(TEACHER, STUDENT)))).isEmpty());
    }

    private static ChatChannelMember member(final UUID userId, final ParticipantRole role) {
        return new ChatChannelMember(UUID.randomUUID(), CHANNEL, userId, role, Instant.now());
    }

    private static ConversationResponse room(final RoomKind kind, final RoomAccess access,
                                             final List<UUID> members) {
        return new ConversationResponse(CHANNEL, kind, COURSE, access, true, null, members);
    }
}
