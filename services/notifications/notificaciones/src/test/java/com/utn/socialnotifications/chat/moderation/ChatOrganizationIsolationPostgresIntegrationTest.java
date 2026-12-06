package com.utn.socialnotifications.chat.moderation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.utn.socialnotifications.chat.channel.ChannelAccessDeniedException;
import com.utn.socialnotifications.chat.conversation.ArchiveEffect;
import com.utn.socialnotifications.chat.conversation.CoursePhase;
import com.utn.socialnotifications.chat.conversation.CourseSnapshot;
import com.utn.socialnotifications.chat.conversation.ConversationNotFoundException;
import com.utn.socialnotifications.chat.conversation.DirectPlan;
import com.utn.socialnotifications.chat.conversation.ParticipantRole;
import com.utn.socialnotifications.chat.conversation.RoomAccess;
import com.utn.socialnotifications.chat.conversation.RoomKind;
import com.utn.socialnotifications.chat.model.ChatChannel;
import com.utn.socialnotifications.chat.model.ChatChannelMember;
import com.utn.socialnotifications.chat.model.ChatMessage;
import com.utn.socialnotifications.chat.moderation.model.ChatModerationIncident;
import com.utn.socialnotifications.chat.moderation.model.ModerationSeverity;
import com.utn.socialnotifications.chat.moderation.repository.ChatModerationIncidentRepository;
import com.utn.socialnotifications.chat.moderation.service.ChatModerationIncidentService;
import com.utn.socialnotifications.chat.repository.ChatChannelMemberRepository;
import com.utn.socialnotifications.chat.repository.ChatChannelRepository;
import com.utn.socialnotifications.chat.repository.ChatMessageRepository;
import com.utn.socialnotifications.chat.service.ConversationService;
import com.utn.socialnotifications.chat.support.ChatFixtures;
import com.utn.socialnotifications.chat.support.ChatPostgresIntegrationTest;
import com.utn.socialnotifications.support.Organizations;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Organization isolation of the chat module (A4 N-1, N-3), proved on a real PostgreSQL with the whole
 * Flyway chain: an organization never reads, reshapes or inherits the incidents and channels of
 * another, and the database itself files each incident under the organization of its message.
 */
@DisplayName("Chat organization isolation on PostgreSQL")
@SuppressWarnings({"PMD.CommentSize", "PMD.TooManyMethods"})
class ChatOrganizationIsolationPostgresIntegrationTest extends ChatPostgresIntegrationTest {

    private static final UUID ADMIN = UUID.fromString("77777777-7777-7777-7777-777777777777");

    private static final UUID TEACHER = UUID.fromString("66666666-6666-6666-6666-666666666666");

    private static final PageRequest PAGE = PageRequest.of(0, 20);

    @Autowired
    private ChatChannelRepository channels;

    @Autowired
    private ChatChannelMemberRepository members;

    @Autowired
    private ChatMessageRepository messages;

    @Autowired
    private ChatModerationIncidentService incidents;

    @Autowired
    private ChatModerationIncidentRepository incidentRepository;

    @Autowired
    private ConversationService conversations;

    @Autowired
    private JdbcTemplate jdbc;

    private UUID tupCourse;

    private UUID otherCourse;

    private UUID tupIncidentMessage;

    private UUID otherIncidentMessage;

    @BeforeEach
    void seedTwoOrganizations() {
        tupCourse = UUID.randomUUID();
        otherCourse = UUID.randomUUID();
        tupIncidentMessage = seedIncident(tupCourse, Organizations.ORG_A);
        otherIncidentMessage = seedIncident(otherCourse, Organizations.ORG_B);
        members.saveAndFlush(new ChatChannelMember(UUID.randomUUID(), channelOf(tupCourse), TEACHER,
                ParticipantRole.PROFESSOR, Instant.now()));
    }

    @AfterEach
    void cleanUp() {
        for (UUID course : List.of(tupCourse, otherCourse)) {
            UUID channelId = channelOf(course);
            jdbc.update("DELETE FROM chat_moderation_incident WHERE course_id = ?", course);
            jdbc.update("DELETE FROM chat_channel_member WHERE channel_id = ?", channelId);
            jdbc.update("DELETE FROM chat_message WHERE channel_id = ?", channelId);
            jdbc.update("DELETE FROM chat_channel WHERE id = ?", channelId);
        }
    }

    @Test
    @DisplayName("The database files each incident under the organization and course of its message")
    void theDatabaseDerivesTheScopeOfEachIncident() {
        ChatModerationIncident tup = incidentOf(tupIncidentMessage);
        ChatModerationIncident other = incidentOf(otherIncidentMessage);

        assertThat(tup.getOrganizationId()).isEqualTo(Organizations.ORG_A);
        assertThat(tup.getCourseId()).isEqualTo(tupCourse);
        assertThat(other.getOrganizationId()).isEqualTo(Organizations.ORG_B);
        assertThat(other.getCourseId()).isEqualTo(otherCourse);
    }

    @Test
    @DisplayName("An admin of one organization lists only the incidents of that organization")
    void anAdminListsOnlyTheirOrganization() {
        assertThat(incidents.query(Organizations.ORG_A, ADMIN, true, null, null, null, PAGE).getContent())
                .extracting(ChatModerationIncident::getMessageId)
                .contains(tupIncidentMessage).doesNotContain(otherIncidentMessage);
        assertThat(incidents.query(Organizations.ORG_B, ADMIN, true, null, null, null, PAGE).getContent())
                .extracting(ChatModerationIncident::getMessageId)
                .contains(otherIncidentMessage).doesNotContain(tupIncidentMessage);
    }

    @Test
    @DisplayName("Asking for a course of another organization returns nothing, not its incidents")
    void aForeignCourseReturnsNothing() {
        assertThat(incidents.query(Organizations.ORG_B, ADMIN, true, tupCourse, null, null, PAGE).getContent())
                .isEmpty();
        assertThat(incidents.query(Organizations.ORG_A, ADMIN, true, otherCourse, null, null, PAGE).getContent())
                .isEmpty();
    }

    @Test
    @DisplayName("The course filter is honoured: the courseId of the route is no longer ignored")
    void theCourseFilterNarrowsTheResult() {
        UUID secondCourse = UUID.randomUUID();
        UUID secondMessage = seedIncident(secondCourse, Organizations.ORG_A);
        try {
            assertThat(incidents.query(Organizations.ORG_A, ADMIN, true, tupCourse, null, null, PAGE).getContent())
                    .extracting(ChatModerationIncident::getMessageId).containsExactly(tupIncidentMessage);
            assertThat(incidents.query(Organizations.ORG_A, ADMIN, true, secondCourse, null, null, PAGE).getContent())
                    .extracting(ChatModerationIncident::getMessageId).containsExactly(secondMessage);
        } finally {
            jdbc.update("DELETE FROM chat_moderation_incident WHERE course_id = ?", secondCourse);
            jdbc.update("DELETE FROM chat_message WHERE channel_id = ?", channelOf(secondCourse));
            jdbc.update("DELETE FROM chat_channel WHERE id = ?", channelOf(secondCourse));
        }
    }

    @Test
    @DisplayName("A docente reads the course they teach, only inside their organization, and nothing else")
    void aDocenteIsLimitedToTheirCourseAndOrganization() {
        assertThat(incidents.query(Organizations.ORG_A, TEACHER, false, tupCourse, null, null, PAGE).getContent())
                .hasSize(1);
        assertThat(incidents.query(Organizations.ORG_B, TEACHER, false, tupCourse, null, null, PAGE).getContent())
                .isEmpty();
        assertThrows(ChannelAccessDeniedException.class,
                () -> incidents.query(Organizations.ORG_B, TEACHER, false, otherCourse, null, null, PAGE));
        assertThrows(ChannelAccessDeniedException.class,
                () -> incidents.query(Organizations.ORG_A, TEACHER, false, null, null, null, PAGE));
    }

    @Test
    @DisplayName("A group channel found by its key belongs to one organization; another one gets 404")
    void aGroupChannelCannotBeTakenOverByAnotherOrganization() {
        UUID sharedCourse = UUID.randomUUID();
        CourseSnapshot course = new CourseSnapshot(sharedCourse, CoursePhase.ACTIVE, Set.of(), Set.of());
        try {
            conversations.provisionCourseGroup(course, false, Organizations.ORG_A);

            assertThrows(ConversationNotFoundException.class,
                    () -> conversations.provisionCourseGroup(course, false, Organizations.ORG_B));
            assertThat(channels.findByCourseId(sharedCourse))
                    .extracting(ChatChannel::getOrganizationId).containsOnly(Organizations.ORG_A);
        } finally {
            channels.findByCourseId(sharedCourse).forEach(channel -> {
                jdbc.update("DELETE FROM chat_channel_member WHERE channel_id = ?", channel.getId());
                jdbc.update("DELETE FROM chat_channel WHERE id = ?", channel.getId());
            });
        }
    }

    private UUID seedIncident(final UUID courseId, final UUID organizationId) {
        final DirectPlan plan = new DirectPlan(RoomKind.GROUP, courseId, RoomAccess.OPEN,
                ArchiveEffect.UNTOUCHED, true, true, true);
        final ChatChannel channel = channels.saveAndFlush(ChatChannel.fromPlan(UUID.randomUUID(), "group", plan,
                "iso-" + courseId, Instant.now(), organizationId));
        final UUID messageId = UUID.randomUUID();
        final ChatMessage message = ChatFixtures.message(messageId, channel.getId(), UUID.randomUUID(), "texto",
                true, Instant.now());
        messages.saveAndFlush(message);
        incidents.recordDeferredBlock(messageId, ModerationSeverity.HIGH, "THREAT", true, UUID.randomUUID());
        return messageId;
    }

    private UUID channelOf(final UUID courseId) {
        return channels.findByCourseId(courseId).get(0).getId();
    }

    private ChatModerationIncident incidentOf(final UUID messageId) {
        return incidentRepository.findByMessageId(messageId).orElseThrow();
    }
}
