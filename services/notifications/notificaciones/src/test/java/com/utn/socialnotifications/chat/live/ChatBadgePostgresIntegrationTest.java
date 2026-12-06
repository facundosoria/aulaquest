package com.utn.socialnotifications.chat.live;

import static org.assertj.core.api.Assertions.assertThat;

import com.utn.socialnotifications.chat.conversation.ParticipantRole;
import com.utn.socialnotifications.chat.course.model.CourseMembershipProjection;
import com.utn.socialnotifications.chat.course.model.CourseProjection;
import com.utn.socialnotifications.chat.course.model.CourseStatus;
import com.utn.socialnotifications.chat.course.repository.CourseMembershipProjectionRepository;
import com.utn.socialnotifications.chat.course.repository.CourseProjectionRepository;
import com.utn.socialnotifications.chat.directory.global.DirectoryPerson;
import com.utn.socialnotifications.chat.directory.global.DirectoryPersonRepository;
import com.utn.socialnotifications.chat.message.SendMessageCommand;
import com.utn.socialnotifications.chat.message.SendMessageUseCase;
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

/**
 * The chat badge against PostgreSQL: unread messages of the rooms the person can still read, plus
 * the requests waiting in their inbox; spam never counts.
 */
class ChatBadgePostgresIntegrationTest extends ChatPostgresIntegrationTest {

    private final UUID ana = UUID.randomUUID();
    private final UUID bruno = UUID.randomUUID();
    private final UUID carla = UUID.randomUUID();
    private final UUID dani = UUID.randomUUID();
    private final UUID course = UUID.randomUUID();

    @Autowired
    private ChatBadgeService badges;

    @Autowired
    private MessageRequestService requests;

    @Autowired
    private MessageRequestRepository requestRepository;

    @Autowired
    private SendMessageUseCase sender;

    @Autowired
    private DirectoryPersonRepository directory;

    @Autowired
    private CourseProjectionRepository courses;

    @Autowired
    private CourseMembershipProjectionRepository memberships;

    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void setUp() {
        RequestIdentityScope.install();
        for (final UUID person : List.of(ana, bruno, carla, dani)) {
            final DirectoryPerson row = new DirectoryPerson(person);
            row.apply("Nombre", "Apellido", "STUDENT", DirectoryPerson.ACTIVE, Instant.now());
            directory.save(row);
        }
        courses.save(new CourseProjection(course, UUID.randomUUID(), CourseStatus.ACTIVE, Instant.now()));
        for (final UUID person : List.of(ana, bruno, dani)) {
            memberships.save(new CourseMembershipProjection(course, person, ParticipantRole.STUDENT, Instant.now()));
        }
    }

    @AfterEach
    void cleanUp() {
        RequestIdentityScope.clear();
        requestRepository.deleteAll();
        memberships.deleteAll(memberships.findByCourseIdAndActiveTrue(course));
        courses.deleteById(course);
        directory.deleteAllById(List.of(ana, bruno, carla, dani));
    }

    @Test
    void theBadgeCountsUnreadMessagesAndInboxRequestsButNotSpam() {
        final MessageRequestOutcome room = requests.write(ana, ParticipantRole.STUDENT, bruno, "Hola", null);
        requests.accept(bruno, room.requestId());
        sender.submit(new SendMessageCommand(room.channelId(), ana, "¿Viste el parcial?"));
        sender.submit(new SendMessageCommand(room.channelId(), ana, "Avisame"));
        requests.write(dani, ParticipantRole.STUDENT, bruno, "Hola, soy Dani", null);
        requests.write(carla, ParticipantRole.STUDENT, bruno, "Hola, soy Carla", null);

        final ChatBadge badge = badges.badgeOf(bruno);

        assertThat(badge.messages()).isEqualTo(2);
        assertThat(badge.requestsInbox()).isEqualTo(1);
        assertThat(badge.requestsSpam()).isEqualTo(1);
        assertThat(badge.total()).isEqualTo(3);
        assertThat(badge.channels()).singleElement()
                .satisfies(row -> assertThat(row.channelId()).isEqualTo(room.channelId()));

        assertThat(badges.markRead(bruno, room.channelId())).hasValueSatisfying(left -> {
            assertThat(left.messages()).isZero();
            assertThat(left.total()).isEqualTo(1);
        });
    }

    @Test
    void anArchivedOrLeftRoomStopsCounting() {
        final MessageRequestOutcome room = requests.write(ana, ParticipantRole.STUDENT, bruno, "Hola", null);
        requests.accept(bruno, room.requestId());
        sender.submit(new SendMessageCommand(room.channelId(), ana, "uno"));
        assertThat(badges.badgeOf(bruno).messages()).isEqualTo(1);

        jdbc.update("UPDATE chat_channel SET archived_at = now() WHERE id = ?", room.channelId());
        assertThat(badges.badgeOf(bruno).messages()).isZero();

        jdbc.update("UPDATE chat_channel SET archived_at = NULL WHERE id = ?", room.channelId());
        jdbc.update("UPDATE chat_channel_member SET left_at = now() WHERE channel_id = ? AND user_id = ?",
                room.channelId(), bruno);
        assertThat(badges.badgeOf(bruno).messages()).isZero();
    }
}
