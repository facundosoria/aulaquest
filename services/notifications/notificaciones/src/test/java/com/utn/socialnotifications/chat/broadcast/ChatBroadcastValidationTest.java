package com.utn.socialnotifications.chat.broadcast;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.chat.conversation.ParticipantRole;
import com.utn.socialnotifications.chat.course.model.CourseMembershipProjection;
import com.utn.socialnotifications.chat.course.model.CourseProjection;
import com.utn.socialnotifications.chat.course.model.CourseStatus;
import com.utn.socialnotifications.chat.course.repository.CourseMembershipProjectionRepository;
import com.utn.socialnotifications.chat.course.repository.CourseProjectionRepository;
import com.utn.socialnotifications.chat.message.SendMessageUseCase;
import com.utn.socialnotifications.chat.message.crypto.MessageCipher;
import com.utn.socialnotifications.chat.request.RequestAudience;
import com.utn.socialnotifications.chat.service.ConversationService;
import com.utn.socialnotifications.chat.teacher.broadcast.BroadcastBatchService;
import com.utn.socialnotifications.chat.web.InvalidChatRequestException;
import com.utn.socialnotifications.support.Organizations;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** What a campaign must carry before anything is sent: a sender, a name, a body and reachable people. */
class ChatBroadcastValidationTest {

    private static final Instant NOW = Instant.parse("2026-10-25T12:00:00Z");

    private final ChatBroadcastRepository campaigns = mock(ChatBroadcastRepository.class);
    private final CourseProjectionRepository courses = mock(CourseProjectionRepository.class);
    private final CourseMembershipProjectionRepository memberships = mock(CourseMembershipProjectionRepository.class);
    private final SendMessageUseCase send = mock(SendMessageUseCase.class);
    private final ChatBroadcastService service = new ChatBroadcastService(campaigns,
            mock(ChatBroadcastMessageRepository.class), mock(ChatBroadcastRecipientRepository.class), courses,
            memberships, mock(RequestAudience.class), mock(ConversationService.class), send,
            mock(BroadcastBatchService.class), mock(MessageCipher.class), Clock.fixed(NOW, ZoneOffset.UTC));

    private final UUID sender = UUID.randomUUID();
    private final UUID student = UUID.randomUUID();
    private final UUID course = UUID.randomUUID();

    @Test
    void aCampaignNeedsASenderARequestAndAName() {
        assertRefused(null, request("Aviso", "Hola", target(student, course)));
        assertRefused(sender, null);
        assertRefused(sender, request(" ", "Hola", target(student, course)));
        assertRefused(sender, request("x".repeat(121), "Hola", target(student, course)));
    }

    @Test
    void aCampaignNeedsABodyOfAllowedLength() {
        assertRefused(sender, request("Aviso", " ", target(student, course)));
        assertRefused(sender, request("Aviso", "x".repeat(2001), target(student, course)));
    }

    @Test
    void aCampaignNeedsBetweenOneAndFiveHundredRecipients() {
        assertRefused(sender, new CreateBroadcastRequest("Aviso", "Hola", List.of()));
        assertRefused(sender, new CreateBroadcastRequest("Aviso", "Hola",
                Collections.nCopies(501, target(student, course))));
    }

    @Test
    void everyRecipientNeedsAPersonACourseAndCannotBeTheSender() {
        assertRefused(sender, request("Aviso", "Hola", target(null, course)));
        assertRefused(sender, request("Aviso", "Hola", target(student, null)));
        assertRefused(sender, request("Aviso", "Hola", target(sender, course)));
    }

    @Test
    void theCourseMustBeActiveAndOfTheOrganization() {
        when(courses.findById(course)).thenReturn(Optional.empty());
        assertRefused(sender, request("Aviso", "Hola", target(student, course)));

        when(courses.findById(course)).thenReturn(Optional.of(new CourseProjection(course, Organizations.ORG_B,
                CourseStatus.ACTIVE, NOW, null, "Curso")));
        assertRefused(sender, request("Aviso", "Hola", target(student, course)));
    }

    @Test
    void theRecipientAndTheSenderMustBeActiveMembers() {
        when(courses.findById(course)).thenReturn(Optional.of(new CourseProjection(course, Organizations.ORG_A,
                CourseStatus.ACTIVE, NOW, null, "Curso")));
        when(memberships.findByCourseIdAndUserId(course, student)).thenReturn(Optional.empty());
        assertRefused(sender, request("Aviso", "Hola", target(student, course)));

        when(memberships.findByCourseIdAndUserId(course, student)).thenReturn(Optional.of(
                new CourseMembershipProjection(course, student, ParticipantRole.STUDENT, NOW)));
        when(memberships.findByCourseIdAndUserId(course, sender)).thenReturn(Optional.empty());
        assertRefused(sender, request("Aviso", "Hola", target(student, course)));
    }

    private void assertRefused(final UUID who, final CreateBroadcastRequest request) {
        assertThrows(InvalidChatRequestException.class,
                () -> service.broadcast(who, ParticipantRole.PROFESSOR, Organizations.ORG_A, request));
        verify(send, never()).send(any());
        verify(campaigns, never()).save(any());
    }

    private static CreateBroadcastRequest request(final String name, final String body,
                                                  final BroadcastRecipientRequest target) {
        return new CreateBroadcastRequest(name, body, List.of(target));
    }

    private static BroadcastRecipientRequest target(final UUID user, final UUID courseId) {
        return new BroadcastRecipientRequest(user, courseId);
    }
}
