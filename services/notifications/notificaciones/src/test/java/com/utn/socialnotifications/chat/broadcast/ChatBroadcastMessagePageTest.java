package com.utn.socialnotifications.chat.broadcast;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.chat.course.repository.CourseMembershipProjectionRepository;
import com.utn.socialnotifications.chat.course.repository.CourseProjectionRepository;
import com.utn.socialnotifications.chat.message.SendMessageUseCase;
import com.utn.socialnotifications.chat.message.crypto.MessageCipher;
import com.utn.socialnotifications.chat.request.RequestAudience;
import com.utn.socialnotifications.chat.service.ConversationService;
import com.utn.socialnotifications.chat.teacher.broadcast.BroadcastBatchService;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;

/** The messages of one campaign, decrypted, paged and only for its sender. */
class ChatBroadcastMessagePageTest {

    private static final Instant NOW = Instant.parse("2026-10-25T12:00:00Z");

    private final ChatBroadcastRepository campaigns = mock(ChatBroadcastRepository.class);
    private final ChatBroadcastMessageRepository messages = mock(ChatBroadcastMessageRepository.class);
    private final MessageCipher cipher = mock(MessageCipher.class);
    private final ChatBroadcastService service = new ChatBroadcastService(campaigns, messages,
            mock(ChatBroadcastRecipientRepository.class), mock(CourseProjectionRepository.class),
            mock(CourseMembershipProjectionRepository.class), mock(RequestAudience.class),
            mock(ConversationService.class), mock(SendMessageUseCase.class), mock(BroadcastBatchService.class),
            cipher, Clock.fixed(NOW, ZoneOffset.UTC));

    private final UUID sender = UUID.randomUUID();
    private final ChatBroadcast campaign = new ChatBroadcast(UUID.randomUUID(), sender, "Aviso", NOW);

    @Test
    void listsTheDecryptedMessagesWithTheirCountsAndCapsThePage() {
        final ChatBroadcastMessage message = new ChatBroadcastMessage(UUID.randomUUID(), campaign.getId(), "enc",
                NOW, 3);
        message.updateCounts(2, 1);
        when(campaigns.findById(campaign.getId())).thenReturn(Optional.of(campaign));
        when(messages.findByBroadcastIdOrderBySentAtDescIdDesc(eq(campaign.getId()), any()))
                .thenReturn(new PageImpl<>(List.of(message), PageRequest.of(0, 50), 1));
        when(cipher.decrypt(eq("enc"), any())).thenReturn("Hola a todos");

        final BroadcastMessagePage page = service.messagePage(sender, campaign.getId(), -1, 500);

        assertThat(page.content()).singleElement().satisfies(row -> {
            assertThat(row.body()).isEqualTo("Hola a todos");
            assertThat(row.recipientCount()).isEqualTo(3);
            assertThat(row.sentCount()).isEqualTo(2);
            assertThat(row.failedCount()).isEqualTo(1);
        });
        assertThat(page.totalElements()).isEqualTo(1);
    }

    @Test
    void anotherSendersCampaignIsNotFound() {
        when(campaigns.findById(campaign.getId())).thenReturn(Optional.of(campaign));

        assertThrows(BroadcastNotFoundException.class,
                () -> service.messagePage(UUID.randomUUID(), campaign.getId(), 0, 20));
    }
}
