package com.utn.socialnotifications.chat.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.support.Organizations;
import com.utn.socialnotifications.chat.conversation.CoursePhase;
import com.utn.socialnotifications.chat.conversation.CourseSnapshot;
import com.utn.socialnotifications.chat.message.ModerationPort;
import com.utn.socialnotifications.chat.message.ModerationVerdict;
import com.utn.socialnotifications.chat.message.SendMessageCommand;
import com.utn.socialnotifications.chat.message.SendMessageUseCase;
import com.utn.socialnotifications.chat.message.ratelimit.SendRateLimiter;
import com.utn.socialnotifications.chat.model.ChatMessage;
import com.utn.socialnotifications.chat.repository.ChatMessageRepository;
import com.utn.socialnotifications.chat.support.ChatFixtures;
import com.utn.socialnotifications.chat.support.ChatPostgresIntegrationTest;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The unread window never blocks or breaks a send, proved on a real PostgreSQL with the whole send path:
 * the outbox row is written inside the send transaction, and the window is recorded after it commits, in
 * a transaction of its own, so two concurrent first messages cannot duplicate a window and a failing
 * window cannot take the message down with it.
 */
@DisplayName("Unread window isolation on PostgreSQL")
@SuppressWarnings({"PMD.CommentSize", "PMD.TooManyMethods"})
class UnreadWindowIsolationPostgresIntegrationTest extends ChatPostgresIntegrationTest {

    /** How many times the race is repeated, each round with a fresh channel and recipient. */
    private static final int ROUNDS = 8;

    /** How many messages each sender posts per round. */
    private static final int MESSAGES_PER_SENDER = 3;

    /** Seconds a round may take; a deadlock or lock timeout would blow far past it. */
    private static final long ROUND_TIMEOUT_SECONDS = 20L;

    /** Seconds the whole contended scenarios may take together. */
    private static final long WELL_INSIDE_SECONDS = 30L;

    /** The send use case under test. */
    @Autowired
    private SendMessageUseCase sendMessage;

    /** Creates the group channel and its roster. */
    @Autowired
    private ConversationService conversations;

    /** Stored messages. */
    @Autowired
    private ChatMessageRepository messages;

    /** The publisher, driven directly for the rollback scenario. */
    @Autowired
    private ChatMessageEventPublisher publisher;

    /** Transaction manager, to drive the publisher inside a transaction that fails. */
    @Autowired
    private PlatformTransactionManager transactionManager;

    /** Plain JDBC, so every assertion reads committed state from a connection of its own. */
    @Autowired
    private JdbcTemplate jdbc;

    /** The real window service, spied so one test can make it fail. */
    @MockitoSpyBean
    private UnreadWindowService windows;

    /** Moderation always lets the text through. */
    @MockitoBean
    private ModerationPort moderation;

    /** The limiter never refuses. */
    @MockitoBean
    private SendRateLimiter limiter;

    /** Channels opened by the running test, removed afterwards. */
    private List<UUID> openedChannels;

    @BeforeEach
    void setUp() {
        openedChannels = new ArrayList<>();
        when(moderation.moderate(any(), any(), any())).thenReturn(ModerationVerdict.PASS);
    }

    @AfterEach
    void cleanUp() {
        for (UUID channelId : openedChannels) {
            jdbc.update("DELETE FROM chat_unread_window WHERE channel_id = ?", channelId);
            jdbc.update("DELETE FROM chat_outbox_event WHERE aggregate_id = ?", channelId);
            jdbc.update("DELETE FROM chat_message WHERE channel_id = ?", channelId);
            jdbc.update("DELETE FROM chat_channel WHERE id = ?", channelId);
        }
    }

    @Test
    @DisplayName("two senders posting at once leave one window with the summed counter and no client error")
    void concurrentFirstMessagesLeaveOneWindowWithTheSummedCounter() throws Exception {
        final long startedAt = System.nanoTime();
        for (int round = 0; round < ROUNDS; round++) {
            final UUID first = UUID.randomUUID();
            final UUID second = UUID.randomUUID();
            final UUID recipient = UUID.randomUUID();
            final UUID channelId = openGroup(first, second, recipient);

            final List<UUID> sent = raceTwoSenders(channelId, first, second);

            assertThat(sent).hasSize(2 * MESSAGES_PER_SENDER);
            assertThat(windowCounts(recipient, channelId)).containsExactly(2 * MESSAGES_PER_SENDER);
            for (UUID messageId : sent) {
                assertThat(outboxRowsFor(messageId, recipient)).isEqualTo(1);
            }
        }
        assertThat(Duration.ofNanos(System.nanoTime() - startedAt))
                .isLessThan(Duration.ofSeconds(WELL_INSIDE_SECONDS));
    }

    @Test
    @DisplayName("a window that fails keeps the message and its outbox row and reports success")
    void aFailingWindowNeverBreaksTheSend() {
        final UUID author = UUID.randomUUID();
        final UUID recipient = UUID.randomUUID();
        final UUID channelId = openGroup(author, recipient);
        doThrow(new IllegalStateException("window store is down")).when(windows)
                .record(eq(recipient), any(ChatMessage.class));

        final ChatMessage sent = sendMessage.send(new SendMessageCommand(channelId, author, "hola"));

        assertThat(sent).isNotNull();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM chat_message WHERE id = ?",
                Integer.class, sent.getId())).isEqualTo(1);
        assertThat(outboxRowsFor(sent.getId(), recipient)).isEqualTo(1);
        assertThat(windowCounts(recipient, channelId)).isEmpty();
    }

    @Test
    @DisplayName("a send that rolls back leaves no message, no outbox row and no window")
    void aRolledBackSendLeavesNothingBehind() {
        final UUID author = UUID.randomUUID();
        final UUID recipient = UUID.randomUUID();
        final UUID channelId = openGroup(author, recipient);
        final UUID messageId = UUID.randomUUID();
        final TransactionTemplate send = new TransactionTemplate(transactionManager);

        try {
            send.executeWithoutResult(status -> {
                final ChatMessage stored = messages.saveAndFlush(
                        ChatFixtures.message(messageId, channelId, author, "hola", false, Instant.now()));
                publisher.publish(stored);
                throw new IllegalStateException("the send fails after publishing");
            });
        } catch (IllegalStateException expected) {
            assertThat(expected).hasMessageContaining("after publishing");
        }

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM chat_message WHERE id = ?",
                Integer.class, messageId)).isZero();
        assertThat(outboxRowsFor(messageId, recipient)).isZero();
        assertThat(windowCounts(recipient, channelId)).isEmpty();
    }

    @Test
    @DisplayName("the window is committed by its own transaction as soon as the send returns")
    void theWindowIsVisibleFromAnotherConnectionRightAfterTheSend() {
        final UUID author = UUID.randomUUID();
        final UUID recipient = UUID.randomUUID();
        final UUID channelId = openGroup(author, recipient);
        final long startedAt = System.nanoTime();

        final ChatMessage sent = sendMessage.send(new SendMessageCommand(channelId, author, "hola"));

        assertThat(windowCounts(recipient, channelId)).containsExactly(1);
        assertThat(outboxRowsFor(sent.getId(), recipient)).isEqualTo(1);
        assertThat(Duration.ofNanos(System.nanoTime() - startedAt))
                .isLessThan(Duration.ofSeconds(ROUND_TIMEOUT_SECONDS));
    }

    private List<UUID> raceTwoSenders(final UUID channelId, final UUID first, final UUID second)
            throws Exception {
        final ExecutorService pool = Executors.newFixedThreadPool(2);
        final CountDownLatch gate = new CountDownLatch(1);
        try {
            final List<Future<List<UUID>>> futures = List.of(
                    pool.submit(() -> postMany(gate, channelId, first)),
                    pool.submit(() -> postMany(gate, channelId, second)));
            gate.countDown();
            final List<UUID> sent = new ArrayList<>();
            for (Future<List<UUID>> future : futures) {
                sent.addAll(future.get(ROUND_TIMEOUT_SECONDS, TimeUnit.SECONDS));
            }
            return sent;
        } finally {
            pool.shutdownNow();
        }
    }

    private List<UUID> postMany(final CountDownLatch gate, final UUID channelId, final UUID sender)
            throws InterruptedException {
        gate.await();
        final List<UUID> sent = new ArrayList<>();
        for (int i = 0; i < MESSAGES_PER_SENDER; i++) {
            sent.add(sendMessage.send(new SendMessageCommand(channelId, sender, "hola " + i)).getId());
        }
        return sent;
    }

    private UUID openGroup(final UUID... students) {
        final CourseSnapshot course = new CourseSnapshot(UUID.randomUUID(), CoursePhase.ACTIVE,
                Set.of(students), Set.of());
        final UUID channelId = conversations.provisionCourseGroup(course, false, Organizations.ORG_A).id();
        openedChannels.add(channelId);
        return channelId;
    }

    private List<Integer> windowCounts(final UUID recipient, final UUID channelId) {
        return jdbc.queryForList("SELECT unread_count FROM chat_unread_window "
                + "WHERE recipient_id = ? AND channel_id = ?", Integer.class, recipient, channelId);
    }

    private int outboxRowsFor(final UUID messageId, final UUID recipient) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM chat_outbox_event WHERE event_type = ? "
                + "AND payload LIKE ? AND payload LIKE ?", Integer.class,
                ChatMessageEventPublisher.EVENT_TYPE, "%" + messageId + "%", "%" + recipient + "%");
    }
}
