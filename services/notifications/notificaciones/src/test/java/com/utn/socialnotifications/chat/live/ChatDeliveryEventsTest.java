package com.utn.socialnotifications.chat.live;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.utn.socialnotifications.chat.repository.ChatChannelMemberRepository;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.messaging.MessagingException;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** Room events after commit, the per-user queues, and what a failed push leaves behind. */
class ChatDeliveryEventsTest {

    private final UUID channel = UUID.randomUUID();
    private final UUID user = UUID.randomUUID();
    private SimpMessagingTemplate messaging;
    private SimpleMeterRegistry meters;
    private ChatDelivery delivery;

    @BeforeEach
    void setUp() {
        messaging = mock(SimpMessagingTemplate.class);
        meters = new SimpleMeterRegistry();
        delivery = new ChatDelivery(messaging, meters, mock(ChatChannelMemberRepository.class), null);
    }

    @AfterEach
    void clear() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    void outsideATransactionTheRoomHearsAtOnce() {
        delivery.broadcastChannelEventAfterCommit(channel, "evento");

        verify(messaging).convertAndSend(ChatDelivery.TOPIC_PREFIX + channel + ChatDelivery.EVENTS_SUFFIX,
                (Object) "evento");
    }

    @Test
    void insideATransactionTheRoomHearsOnlyAfterTheCommit() {
        TransactionSynchronizationManager.initSynchronization();

        delivery.broadcastChannelEventAfterCommit(channel, "evento");
        verify(messaging, never()).convertAndSend(anyString(), any(Object.class));

        TransactionSynchronizationManager.getSynchronizations().forEach(TransactionSynchronization::afterCommit);
        verify(messaging).convertAndSend(ChatDelivery.TOPIC_PREFIX + channel + ChatDelivery.EVENTS_SUFFIX,
                (Object) "evento");
    }

    @Test
    void eachUserQueueGetsItsOwnNotice() {
        final ChannelAccessNotice notice = new ChannelAccessNotice(channel, "CLOSED");
        final AgentFeedback feedback = mock(AgentFeedback.class);
        final ChatMessageModeratedEvent moderated = ChatMessageModeratedEvent.blocked(UUID.randomUUID(), channel);

        delivery.notifyChannelStatus(user, notice);
        delivery.notifyAgentFeedback(user, feedback);
        delivery.broadcastModerated(channel, moderated);

        verify(messaging).convertAndSendToUser(user.toString(), ChatDelivery.STATUS_QUEUE, notice);
        verify(messaging).convertAndSendToUser(user.toString(), ChatDelivery.FEEDBACK_QUEUE, feedback);
        verify(messaging).convertAndSend(ChatDelivery.TOPIC_PREFIX + channel, (Object) moderated);
        assertThat(meters.counter("chat.delivery.sent").count()).isEqualTo(3.0);
    }

    @Test
    void aPushThatFailsIsCountedAndSwallowed() {
        doThrow(new MessagingException("broker down")).when(messaging)
                .convertAndSendToUser(anyString(), anyString(), any(Object.class));

        delivery.notifyChannelStatus(user, new ChannelAccessNotice(channel, "CLOSED"));

        assertThat(meters.counter("chat.delivery.failed").count()).isEqualTo(1.0);
    }
}
