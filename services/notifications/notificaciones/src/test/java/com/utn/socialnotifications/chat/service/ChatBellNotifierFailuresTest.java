package com.utn.socialnotifications.chat.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.chat.repository.ChatChannelMemberRepository;
import com.utn.socialnotifications.common.text.HtmlSanitizer;
import com.utn.socialnotifications.notifications.model.UserNotification;
import com.utn.socialnotifications.notifications.repository.UserNotificationRepository;
import com.utn.socialnotifications.notifications.service.UserNotificationService;
import com.utn.socialnotifications.support.Organizations;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.PlatformTransactionManager;

/** The bell never fails the chat: a row that cannot be stored or pushed is logged and dropped. */
class ChatBellNotifierFailuresTest {

    private final UserNotificationRepository repository = mock(UserNotificationRepository.class);
    private final UserNotificationService service = mock(UserNotificationService.class);
    private final ChatBellNotifier notifier = new ChatBellNotifier(mock(ChatChannelMemberRepository.class),
            repository, service, new HtmlSanitizer(), mock(PlatformTransactionManager.class));

    @Test
    void aMessageWithoutTextStillRingsWithAPlaceholder() {
        notifier.notify(Organizations.ORG_A, UUID.randomUUID(), UUID.randomUUID(), "direct", "<b></b>", "/chat/x",
                "CHAT_MESSAGE");

        assertEquals(".", saved().getBody());
    }

    @Test
    void writingToOneselfOrWithoutAnAuthorRingsNothing() {
        final UUID ana = UUID.randomUUID();

        notifier.notify(Organizations.ORG_A, ana, ana, "direct", "hola", "/chat/x", "CHAT_MESSAGE");
        notifier.notify(Organizations.ORG_A, ana, null, "direct", "hola", "/chat/x", "CHAT_MESSAGE");
        notifier.notify(Organizations.ORG_A, null, ana, "direct", null, "/chat/x", "CHAT_MESSAGE");

        verifyNoInteractions(repository, service);
    }

    @Test
    void aRowThatCannotBeStoredIsNeverPushed() {
        when(repository.save(any())).thenThrow(new IllegalStateException("db down"));

        notifier.notifyMention(Organizations.ORG_A, UUID.randomUUID(), UUID.randomUUID(), "Ana", "/chat/x");
        notifier.notifyMessageRequest(Organizations.ORG_A, UUID.randomUUID(), "Ana", List.of());
        notifier.notifyGroupInvitation(Organizations.ORG_A, UUID.randomUUID(), "Ana", "Grupo");

        verify(service, never()).publishReceived(any(UserNotification.class));
    }

    @Test
    void aPushThatFailsKeepsTheRow() {
        doThrow(new IllegalStateException("redis down")).when(service).publishReceived(any(UserNotification.class));

        notifier.notifyMessageRequest(Organizations.ORG_A, UUID.randomUUID(), " ", null);
        notifier.notifyGroupInvitation(Organizations.ORG_A, UUID.randomUUID(), null, " ");

        final ArgumentCaptor<UserNotification> rows = ArgumentCaptor.forClass(UserNotification.class);
        verify(repository, times(2)).save(rows.capture());
        assertTrue(rows.getAllValues().get(0).getTitle().startsWith("Alguien "));
        assertEquals(ChatBellNotifier.MESSAGE_REQUEST_BODY, rows.getAllValues().get(0).getBody());
        assertEquals("Alguien te invitó al grupo", rows.getAllValues().get(1).getTitle());
    }

    @Test
    void unnamedCoursesAreLeftOutOfTheRequestBody() {
        notifier.notifyMessageRequest(Organizations.ORG_A, UUID.randomUUID(), "Ana", Arrays.asList(" ", null));

        assertEquals(ChatBellNotifier.MESSAGE_REQUEST_BODY, saved().getBody());
    }

    @Test
    void anInvitationWithoutInviteeTellsNobody() {
        notifier.notifyGroupInvitation(Organizations.ORG_A, null, "Ana", "Grupo");
        notifier.notifyMessageRequest(Organizations.ORG_A, null, "Ana", List.of());

        verifyNoInteractions(repository, service);
    }

    private UserNotification saved() {
        final ArgumentCaptor<UserNotification> captor = ArgumentCaptor.forClass(UserNotification.class);
        verify(repository).save(captor.capture());
        return captor.getValue();
    }
}
