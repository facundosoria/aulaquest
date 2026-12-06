package com.utn.socialnotifications.chat.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.utn.socialnotifications.chat.repository.ChatChannelMemberRepository;
import com.utn.socialnotifications.common.text.HtmlSanitizer;
import com.utn.socialnotifications.notifications.model.UserNotification;
import com.utn.socialnotifications.notifications.repository.UserNotificationRepository;
import com.utn.socialnotifications.notifications.service.UserNotificationService;
import com.utn.socialnotifications.support.Organizations;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.PlatformTransactionManager;

class ChatBellNotifierTypeTest {

    private final ChatChannelMemberRepository members = mock(ChatChannelMemberRepository.class);
    private final UserNotificationRepository repository = mock(UserNotificationRepository.class);
    private final UserNotificationService service = mock(UserNotificationService.class);
    private final ChatBellNotifier notifier = new ChatBellNotifier(members, repository, service, new HtmlSanitizer(),
            mock(PlatformTransactionManager.class));

    @Test
    void aMentionSaysWhereButNeverWhatAndLinksToTheMessage() {
        String link = "/chat/courses/" + UUID.randomUUID() + "?message=" + UUID.randomUUID();

        notifier.notifyMention(Organizations.ORG_A, UUID.randomUUID(), UUID.randomUUID(), "Ana Alumno", link);

        UserNotification saved = saved();
        assertEquals(ChatBellNotifier.MENTION_TYPE, saved.getNotificationType());
        assertEquals("Ana Alumno te mencionó en el chat grupal", saved.getTitle());
        assertEquals("", saved.getBody());
        assertEquals(link, saved.getTargetUrl());
        assertEquals(Organizations.ORG_A, saved.getOrganizationId());
    }

    @Test
    void aMentionBySomebodyUsersCannotNameSaysAlguien() {
        notifier.notifyMention(Organizations.ORG_A, UUID.randomUUID(), UUID.randomUUID(), null, "/chat/courses/x");

        assertEquals("Alguien te mencionó en el chat grupal", saved().getTitle());
    }

    @Test
    void mentioningOneselfTellsNobody() {
        UUID ana = UUID.randomUUID();

        notifier.notifyMention(Organizations.ORG_A, ana, ana, "Ana Alumno", "/chat/courses/x");

        verifyNoInteractions(repository, service);
    }

    @Test
    void aMentionPushThatFailsKeepsTheRowAndDoesNotReachTheCaller() {
        doThrow(new IllegalStateException("redis down")).when(service).publishReceived(any(UserNotification.class));

        notifier.notifyMention(Organizations.ORG_A, UUID.randomUUID(), UUID.randomUUID(), "Ana Alumno", "/chat/courses/x");

        saved();
        verify(service).publishReceived(any(UserNotification.class));
    }

    @Test
    void aMessageRequestBodyWithManyCoursesFitsTheBellBody() {
        notifier.notifyMessageRequest(Organizations.ORG_A, UUID.randomUUID(), "Ana",
                List.of("a".repeat(UserNotification.BODY_LENGTH)));

        String body = saved().getBody();
        assertEquals(UserNotification.BODY_LENGTH, body.length());
        assertTrue(body.startsWith("Cursos en común: "));
    }

    @Test
    void directNotificationStoresTheGivenType() {
        notifier.notify(Organizations.ORG_A, UUID.randomUUID(), UUID.randomUUID(), ChatBellNotifier.PLACE_DIRECT, "Mensaje",
                "/chat/room", ChatBellNotifier.MENTION_TYPE);

        assertEquals(ChatBellNotifier.MENTION_TYPE, saved().getNotificationType());
    }

    private UserNotification saved() {
        ArgumentCaptor<UserNotification> captor = ArgumentCaptor.forClass(UserNotification.class);
        verify(repository).save(captor.capture());
        return captor.getValue();
    }
}
