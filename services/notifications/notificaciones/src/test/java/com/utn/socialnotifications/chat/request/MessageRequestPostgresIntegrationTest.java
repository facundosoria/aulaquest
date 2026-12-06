package com.utn.socialnotifications.chat.request;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.utn.socialnotifications.chat.conversation.ParticipantRole;
import com.utn.socialnotifications.chat.course.model.CourseMembershipProjection;
import com.utn.socialnotifications.chat.course.model.CourseProjection;
import com.utn.socialnotifications.chat.course.model.CourseStatus;
import com.utn.socialnotifications.chat.course.repository.CourseMembershipProjectionRepository;
import com.utn.socialnotifications.chat.course.repository.CourseProjectionRepository;
import com.utn.socialnotifications.chat.directory.global.DirectoryPerson;
import com.utn.socialnotifications.chat.directory.global.DirectoryPersonRepository;
import com.utn.socialnotifications.chat.directory.global.DirectoryPersonResponse;
import com.utn.socialnotifications.chat.directory.global.GlobalDirectoryService;
import com.utn.socialnotifications.chat.message.SendMessageCommand;
import com.utn.socialnotifications.chat.message.SendMessageUseCase;
import com.utn.socialnotifications.chat.support.ChatPostgresIntegrationTest;
import com.utn.socialnotifications.support.RequestIdentityScope;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Message requests against PostgreSQL with the Flyway chain: the DIRECT room passes the V79
 * constraints, the folders join the first message, and an accepted room behaves like any other.
 */
class MessageRequestPostgresIntegrationTest extends ChatPostgresIntegrationTest {

    /** Page size wide enough to hold every person the shared container may carry. */
    private static final int DIRECTORY_SCAN = 1000;

    private final UUID ana = UUID.randomUUID();
    private final UUID bruno = UUID.randomUUID();
    private final UUID carla = UUID.randomUUID();
    private final UUID course = UUID.randomUUID();

    @Autowired
    private MessageRequestService service;

    @Autowired
    private MessageRequestQueries queries;

    @Autowired
    private MessageRequestRepository requests;

    @Autowired
    private SendMessageUseCase sender;

    @Autowired
    private DirectoryPersonRepository directory;

    @Autowired
    private CourseProjectionRepository courses;

    @Autowired
    private CourseMembershipProjectionRepository memberships;

    @Autowired
    private GlobalDirectoryService people;

    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void setUp() {
        RequestIdentityScope.install();
        list(ana, "Ana", "Gómez", "STUDENT");
        list(bruno, "Bruno", "Díaz", "STUDENT");
        list(carla, "Carla", "Ruiz", "PROFESSOR");
        courses.save(new CourseProjection(course, UUID.randomUUID(), CourseStatus.ACTIVE, Instant.now()));
        memberships.save(new CourseMembershipProjection(course, ana, ParticipantRole.STUDENT, Instant.now()));
        memberships.save(new CourseMembershipProjection(course, bruno, ParticipantRole.STUDENT, Instant.now()));
    }

    @AfterEach
    void cleanUp() {
        RequestIdentityScope.clear();
        requests.deleteAll();
        memberships.deleteAll(memberships.findByCourseIdAndActiveTrue(course));
        courses.deleteById(course);
        directory.deleteAllById(List.of(ana, bruno, carla));
    }

    @Test
    void aRequestOpensADirectRoomAndShowsInTheRightFolder() {
        final MessageRequestOutcome toClassmate = service.write(ana, ParticipantRole.STUDENT, bruno, "Hola Bruno", null);
        service.write(carla, ParticipantRole.PROFESSOR, bruno, "Hola, soy Carla", null);

        assertThat(jdbc.queryForObject("SELECT room_kind || '/' || type FROM chat_channel WHERE id = ?", String.class,
                toClassmate.channelId())).isEqualTo("DIRECT/DIRECT");
        final RequestPage<ReceivedRequestResponse> inbox = queries.received(bruno, MessageRequestFolder.INBOX, 0, 20);
        assertThat(inbox.content()).extracting(ReceivedRequestResponse::preview).containsExactly("Hola Bruno");
        assertThat(queries.received(bruno, MessageRequestFolder.SPAM, 0, 20).content())
                .extracting(ReceivedRequestResponse::requesterName).containsExactly("Carla Ruiz");
        assertThat(queries.counts(bruno)).isEqualTo(new RequestCountsResponse(1, 1));
        assertThat(queries.sent(ana, 0, 20).content()).extracting(SentRequestResponse::recipientName)
                .containsExactly("Bruno Díaz");
    }

    @Test
    void anAcceptedRoomTakesMessagesFromBothSides() {
        final MessageRequestOutcome sent = service.write(ana, ParticipantRole.STUDENT, bruno, "Hola", null);
        service.accept(bruno, sent.requestId());

        sender.submit(new SendMessageCommand(sent.channelId(), bruno, "¡Hola Ana!"));

        assertThat(jdbc.queryForObject("SELECT count(*) FROM chat_message WHERE channel_id = ?", Integer.class,
                sent.channelId())).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM chat_channel_member WHERE channel_id = ?", Integer.class,
                sent.channelId())).isEqualTo(2);
        assertThat(queries.counts(bruno)).isEqualTo(new RequestCountsResponse(0, 0));
    }

    @Test
    void thePairHasASingleRequest() {
        final MessageRequestOutcome sent = service.write(ana, ParticipantRole.STUDENT, bruno, "Hola", null);

        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO chat_message_request (id, channel_id, requester_id, recipient_id, status, folder, requested_at)
                VALUES (?, ?, ?, ?, 'PENDING', 'INBOX', now())
                """, UUID.randomUUID(), sent.channelId(), bruno, ana))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void theSearchTellsTheRecipientWhichFolderHoldsARequest() {
        service.write(ana, ParticipantRole.STUDENT, bruno, "Hola Bruno", null);
        service.write(carla, ParticipantRole.PROFESSOR, bruno, "Hola, soy Carla", null);

        assertThat(rowOf(bruno, ana).incomingRequestFolder()).isEqualTo(MessageRequestFolder.INBOX);
        assertThat(rowOf(bruno, carla).incomingRequestFolder()).isEqualTo(MessageRequestFolder.SPAM);
        assertThat(rowOf(bruno, ana).conversationId()).isNull();
        assertThat(rowOf(ana, bruno).incomingRequestFolder()).isNull();
        assertThat(rowOf(ana, bruno).requestStatus()).isEqualTo(MessageRequestStatus.PENDING);
    }

    @Test
    void theSearchHidesARequestWhoseFirstMessageIsNotVisible() {
        service.write(ana, ParticipantRole.STUDENT, bruno, "Hola Bruno", null);
        jdbc.update("UPDATE chat_message SET moderation_status = 'BLOCKED' WHERE id = "
                + "(SELECT first_message_id FROM chat_message_request WHERE requester_id = ?)", ana);

        assertThat(rowOf(bruno, ana).incomingRequestFolder()).isNull();
    }

    @Test
    void theSearchStopsTellingOnceTheRequestIsAnswered() {
        final MessageRequestOutcome declined = service.write(ana, ParticipantRole.STUDENT, bruno, "Hola", null);
        final MessageRequestOutcome accepted = service.write(carla, ParticipantRole.PROFESSOR, bruno, "Hola", null);

        service.decline(bruno, declined.requestId());
        service.accept(bruno, accepted.requestId());

        assertThat(rowOf(bruno, ana).incomingRequestFolder()).isNull();
        assertThat(rowOf(bruno, carla).incomingRequestFolder()).isNull();
    }

    private DirectoryPersonResponse rowOf(final UUID viewer, final UUID person) {
        // The Postgres container is shared with other suites that leave people behind, so look past the first 20.
        return people.list(viewer, null, null, 0, DIRECTORY_SCAN).content().stream()
                .filter(row -> row.userId().equals(person)).findFirst().orElseThrow();
    }

    private void list(final UUID id, final String first, final String last, final String role) {
        final DirectoryPerson person = new DirectoryPerson(id);
        person.apply(first, last, role, DirectoryPerson.ACTIVE, Instant.now());
        directory.save(person);
    }
}
