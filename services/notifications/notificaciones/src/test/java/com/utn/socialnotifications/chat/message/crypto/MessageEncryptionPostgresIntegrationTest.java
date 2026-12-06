package com.utn.socialnotifications.chat.message.crypto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.utn.socialnotifications.chat.conversation.ParticipantRole;
import com.utn.socialnotifications.chat.directory.global.DirectoryPerson;
import com.utn.socialnotifications.chat.directory.global.DirectoryPersonRepository;
import com.utn.socialnotifications.chat.message.SendMessageCommand;
import com.utn.socialnotifications.chat.message.SendMessageUseCase;
import com.utn.socialnotifications.chat.model.ChatMessage;
import com.utn.socialnotifications.chat.repository.ChatMessageRepository;
import com.utn.socialnotifications.chat.request.MessageRequestOutcome;
import com.utn.socialnotifications.chat.request.MessageRequestRepository;
import com.utn.socialnotifications.chat.request.MessageRequestService;
import com.utn.socialnotifications.chat.support.ChatPostgresIntegrationTest;
import com.utn.socialnotifications.support.RequestIdentityScope;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Message encryption against PostgreSQL with the Flyway chain: the table never holds the text, the
 * application reads it back, unrelated updates still pass the immutability trigger, and the
 * backfill encrypts old rows and re-encrypts them after a key rotation.
 */
class MessageEncryptionPostgresIntegrationTest extends ChatPostgresIntegrationTest {

    /** The test key of application.properties plus a second one to rotate to. */
    private static final String BOTH_KEYS = "test:dGVzdC1rZXktZm9yLWNoYXQtZW5jcnlwdGlvbi0zMmI=,"
            + "next:bmV4dC1rZXktZm9yLWNoYXQtZW5jcnlwdGlvbi0zMmI=";

    private final UUID ana = UUID.randomUUID();
    private final UUID bruno = UUID.randomUUID();

    @Autowired
    private MessageRequestService requests;

    @Autowired
    private MessageRequestRepository requestRepository;

    @Autowired
    private SendMessageUseCase sender;

    @Autowired
    private ChatMessageRepository messages;

    @Autowired
    private DirectoryPersonRepository directory;

    @Autowired
    private MessageCipher cipher;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @BeforeEach
    void setUp() {
        RequestIdentityScope.install();
        for (final UUID person : List.of(ana, bruno)) {
            final DirectoryPerson row = new DirectoryPerson(person);
            row.apply("Nombre", "Apellido", "STUDENT", DirectoryPerson.ACTIVE, Instant.now());
            directory.save(row);
        }
    }

    @AfterEach
    void cleanUp() {
        RequestIdentityScope.clear();
        requestRepository.deleteAll();
        directory.deleteAllById(List.of(ana, bruno));
    }

    @Test
    void theTableHoldsCiphertextAndTheApplicationReadsTheText() {
        final MessageRequestOutcome room = requests.write(ana, ParticipantRole.STUDENT, bruno, "Mi DNI es 40.123.456", null);

        final String stored = storedContent(room.messageId());

        assertThat(stored).startsWith("enc:v1:test:").doesNotContain("40.123.456");
        assertThat(messages.findById(room.messageId())).get().extracting(ChatMessage::getContent)
                .isEqualTo("Mi DNI es 40.123.456");
    }

    @Test
    void anUnrelatedUpdateDoesNotRewriteTheContent() {
        final MessageRequestOutcome room = requests.write(ana, ParticipantRole.STUDENT, bruno, "hola", null);
        final String before = storedContent(room.messageId());

        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            final ChatMessage message = messages.findById(room.messageId()).orElseThrow();
            message.applyRetention(true);
            messages.save(message);
        });

        assertThat(storedContent(room.messageId())).isEqualTo(before);
    }

    @Test
    void outsideTheBackfillTheContentStaysImmutable() {
        final MessageRequestOutcome room = requests.write(ana, ParticipantRole.STUDENT, bruno, "hola", null);

        assertThatThrownBy(() -> jdbc.update("UPDATE chat_message SET content = ? WHERE id = ?",
                cipher.encrypt("otra cosa", contextOf(room)), room.messageId())).hasMessageContaining("immutable");
    }

    @Test
    void evenWithTheBackfillFlagACiphertextCannotBeSwappedForAnotherOfTheSameKey() {
        final MessageRequestOutcome room = requests.write(ana, ParticipantRole.STUDENT, bruno, "hola", null);

        assertThatThrownBy(() -> new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            jdbc.queryForObject("SELECT set_config('chat.content_encryption', 'true', true)", String.class);
            jdbc.update("UPDATE chat_message SET content = ? WHERE id = ?",
                    cipher.encrypt("otra cosa", contextOf(room)), room.messageId());
        })).hasMessageContaining("immutable");
    }

    @Test
    void aCiphertextCopiedFromAnotherMessageReadsAsUnavailable() {
        final MessageRequestOutcome room = requests.write(ana, ParticipantRole.STUDENT, bruno, "secreto", null);
        final UUID copy = copyWithStoredContent(room.messageId(), storedContent(room.messageId()));

        assertThat(messages.findById(copy)).get().extracting(ChatMessage::getContent)
                .isEqualTo(MessageContentEncryption.UNAVAILABLE);
    }

    @Test
    void theBackfillEncryptsOldRowsAndReEncryptsAfterARotation() {
        final MessageRequestOutcome room = requests.write(ana, ParticipantRole.STUDENT, bruno, "hola", null);
        requests.accept(bruno, room.requestId());
        final UUID legacy = copyAsPlainText(room.messageId(), "mensaje de antes del cifrado");

        assertThat(backfill(cipher).rewriteAll().rewritten()).isGreaterThanOrEqualTo(1);
        assertThat(storedContent(legacy)).startsWith("enc:v1:test:");
        assertThat(messages.findById(legacy)).get().extracting(ChatMessage::getContent)
                .isEqualTo("mensaje de antes del cifrado");

        sender.submit(new SendMessageCommand(room.channelId(), bruno, "después"));
        final MessageCipher rotated = new MessageCipher(BOTH_KEYS, "next");
        try {
            backfill(rotated).rewriteAll();

            final List<String> all = jdbc.queryForList("SELECT content FROM chat_message WHERE channel_id = ?",
                    String.class, room.channelId());
            assertThat(all).isNotEmpty().allSatisfy(value -> assertThat(value).startsWith("enc:v1:next:"));
            assertThat(rotated.decrypt(storedContent(legacy), MessageContentEncryption.contextOf(legacy, room.channelId()))).isEqualTo("mensaje de antes del cifrado");
        } finally {
            // The other suites share this database and only know the test key: rotate back.
            backfill(new MessageCipher(BOTH_KEYS, "test")).rewriteAll();
        }
    }

    private MessageEncryptionBackfill backfill(final MessageCipher using) {
        return new MessageEncryptionBackfill(using, jdbc, transactionManager, true, 2);
    }

    private static String contextOf(final MessageRequestOutcome room) {
        return MessageContentEncryption.contextOf(room.messageId(), room.channelId());
    }

    private String storedContent(final UUID messageId) {
        return jdbc.queryForObject("SELECT content FROM chat_message WHERE id = ?", String.class, messageId);
    }

    /**
     * Stores a copy of a message with plain text, the way rows were written before encryption.
     */
    private UUID copyAsPlainText(final UUID sourceId, final String text) {
        return copyWithStoredContent(sourceId, text);
    }

    /**
     * Stores a copy of a message with the given stored value, written below the application.
     */
    private UUID copyWithStoredContent(final UUID sourceId, final String text) {
        final UUID copy = UUID.randomUUID();
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            jdbc.execute("CREATE TEMP TABLE legacy_copy ON COMMIT DROP AS SELECT * FROM chat_message WHERE id = '"
                    + sourceId + "'");
            jdbc.update("UPDATE legacy_copy SET id = ?, content = ?, client_message_id = NULL", copy, text);
            jdbc.execute("INSERT INTO chat_message SELECT * FROM legacy_copy");
        });
        return copy;
    }
}
