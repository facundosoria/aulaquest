package com.utn.socialnotifications.chat.channel;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.utn.socialnotifications.chat.conversation.ArchiveEffect;
import com.utn.socialnotifications.chat.conversation.ConversationKeys;
import com.utn.socialnotifications.chat.conversation.ConversationNotFoundException;
import com.utn.socialnotifications.chat.conversation.DirectPlan;
import com.utn.socialnotifications.chat.conversation.ParticipantRole;
import com.utn.socialnotifications.chat.conversation.RoomAccess;
import com.utn.socialnotifications.chat.conversation.RoomKind;
import com.utn.socialnotifications.chat.incident.model.ChatIncident;
import com.utn.socialnotifications.chat.incident.model.ChatIncidentReason;
import com.utn.socialnotifications.chat.incident.model.ChatIncidentStatus;
import com.utn.socialnotifications.chat.incident.model.ReportReason;
import com.utn.socialnotifications.chat.incident.repository.ChatIncidentRepository;
import com.utn.socialnotifications.chat.model.AuthorRole;
import com.utn.socialnotifications.chat.model.ChatChannel;
import com.utn.socialnotifications.chat.model.ChatChannelMember;
import com.utn.socialnotifications.chat.model.ChatMessage;
import com.utn.socialnotifications.chat.model.ChatMessageMention;
import com.utn.socialnotifications.chat.model.ModerationCopy;
import com.utn.socialnotifications.chat.model.ModerationStatus;
import com.utn.socialnotifications.chat.model.ReplyReference;
import com.utn.socialnotifications.chat.model.ReplyType;
import com.utn.socialnotifications.chat.repository.ChatChannelMemberRepository;
import com.utn.socialnotifications.chat.repository.ChatChannelRepository;
import com.utn.socialnotifications.chat.repository.ChatMessageMentionRepository;
import com.utn.socialnotifications.chat.repository.ChatMessageRepository;
import com.utn.socialnotifications.support.Organizations;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

/**
 * Metadata and paginated history of the course group channel (HU3/1, T06).
 */
@SpringBootTest
@Transactional
@DisplayName("HU3/1 / T06 — Course channel reads")
class CourseChannelServiceTest {

    @Autowired
    private CourseChannelService channelService;

    @Autowired
    private ChatChannelRepository channelRepository;

    @Autowired
    private ChatChannelMemberRepository memberRepository;

    @Autowired
    private ChatMessageRepository messageRepository;

    @Autowired
    private ChatMessageMentionRepository mentionRepository;

    @Autowired
    private ChatIncidentRepository incidentRepository;

    @Test
    @DisplayName("A member reads the metadata, including the participants and their roles")
    void aMemberReadsTheMetadata() {
        UUID courseId = UUID.randomUUID();
        ChatChannel channel = seedGroupChannel(courseId);
        UUID student = join(channel.getId(), ParticipantRole.STUDENT);
        UUID professor = join(channel.getId(), ParticipantRole.PROFESSOR);

        CourseChannelResponse response = channelService.metadata(courseId, student);

        assertThat(response.id()).isEqualTo(channel.getId());
        assertThat(response.courseId()).isEqualTo(courseId);
        assertThat(response.members()).extracting(CourseChannelMemberResponse::userId)
                .containsExactlyInAnyOrder(student, professor);
    }

    @Test
    @DisplayName("An outsider is refused the metadata")
    void anOutsiderIsRefused() {
        UUID courseId = UUID.randomUUID();
        seedGroupChannel(courseId);

        assertThatThrownBy(() -> channelService.metadata(courseId, UUID.randomUUID()))
                .isInstanceOf(ChannelAccessDeniedException.class);
    }

    @Test
    @DisplayName("A course without a channel is a not-found")
    void aCourseWithoutAChannelIsNotFound() {
        assertThatThrownBy(() -> channelService.metadata(UUID.randomUUID(), UUID.randomUUID()))
                .isInstanceOf(ConversationNotFoundException.class);
    }

    @Test
    @DisplayName("A member reads the history newest first, and an outsider is refused")
    void historyIsNewestFirstAndRefusedToOutsiders() {
        UUID courseId = UUID.randomUUID();
        ChatChannel channel = seedGroupChannel(courseId);
        UUID member = join(channel.getId(), ParticipantRole.STUDENT);
        Instant base = Instant.now().truncatedTo(ChronoUnit.MILLIS).minusSeconds(10);
        message(channel.getId(), member, "one", base);
        message(channel.getId(), member, "two", base.plusSeconds(1));

        ChannelMessagePage page = channelService.history(channel.getId(), member, null, 50);

        assertThat(page.messages()).extracting(ChannelMessageResponse::content).containsExactly("two", "one");
        assertThatThrownBy(() -> channelService.history(channel.getId(), UUID.randomUUID(), null, 50))
                .isInstanceOf(ChannelAccessDeniedException.class);
    }

    @Test
    @DisplayName("HU3/16: around a message 200 lines old, the page is the 15 before, it and the 15 after")
    void aroundAnOldMessageReturnsItsSurroundingsNewestFirst() {
        UUID courseId = UUID.randomUUID();
        ChatChannel channel = seedGroupChannel(courseId);
        UUID member = join(channel.getId(), ParticipantRole.STUDENT);
        Instant base = Instant.now().truncatedTo(ChronoUnit.MILLIS).minusSeconds(1_000);
        List<UUID> ids = new ArrayList<>();
        for (int index = 0; index < 230; index++) {
            ids.add(message(channel.getId(), member, "m" + index, base.plusSeconds(index)));
        }

        ChannelMessagePage page = channelService.around(channel.getId(), member, null, ids.get(29), 31);

        assertThat(page.messages()).hasSize(31);
        assertThat(page.messages().get(0).content()).isEqualTo("m44");
        assertThat(page.messages().get(15).id()).isEqualTo(ids.get(29));
        assertThat(page.messages().get(30).content()).isEqualTo("m14");
        assertThat(page.nextCursor()).isEqualTo(base.plusSeconds(14));
    }

    @Test
    @DisplayName("HU3/16: near the start of the channel the page has fewer older lines")
    void aroundTheFirstMessageHasNothingOlder() {
        ChatChannel channel = seedGroupChannel(UUID.randomUUID());
        UUID member = join(channel.getId(), ParticipantRole.STUDENT);
        Instant base = Instant.now().truncatedTo(ChronoUnit.MILLIS).minusSeconds(100);
        UUID first = message(channel.getId(), member, "first", base);
        message(channel.getId(), member, "second", base.plusSeconds(1));

        ChannelMessagePage page = channelService.around(channel.getId(), member, null, first, 31);

        assertThat(page.messages()).extracting(ChannelMessageResponse::content).containsExactly("second", "first");
    }

    @Test
    @DisplayName("HU3/16: a message of another channel is a not-found, and an outsider is refused")
    void aroundRefusesOtherChannelsAndOutsiders() {
        ChatChannel channel = seedGroupChannel(UUID.randomUUID());
        ChatChannel other = seedGroupChannel(UUID.randomUUID());
        UUID member = join(channel.getId(), ParticipantRole.STUDENT);
        UUID elsewhere = message(other.getId(), member, "elsewhere", Instant.now());
        UUID here = message(channel.getId(), member, "here", Instant.now());

        assertThatThrownBy(() -> channelService.around(channel.getId(), member, null, elsewhere, 31))
                .isInstanceOf(ChannelMessageNotFoundException.class);
        assertThatThrownBy(() -> channelService.around(channel.getId(), UUID.randomUUID(), null, here, 31))
                .isInstanceOf(ChannelAccessDeniedException.class);
    }

    @Test
    @DisplayName("HU3/16: each line of the history carries the people it mentions")
    void historyCarriesTheMentions() {
        ChatChannel channel = seedGroupChannel(UUID.randomUUID());
        UUID member = join(channel.getId(), ParticipantRole.STUDENT);
        UUID bruno = join(channel.getId(), ParticipantRole.STUDENT);
        UUID mentioning = message(channel.getId(), member, "@Bruno mirá", Instant.now().minusSeconds(5));
        message(channel.getId(), member, "sin menciones", Instant.now());
        mentionRepository.saveAndFlush(new ChatMessageMention(mentioning, bruno));

        ChannelMessagePage page = channelService.history(channel.getId(), member, null, 50);

        assertThat(page.messages()).extracting(ChannelMessageResponse::mentions)
                .containsExactly(List.of(), List.of(bruno));
    }

    @Test
    @DisplayName("HU3/22: each reply of the history carries who it answers and the first words of the parent")
    void historyCarriesWhoEachReplyAnswers() {
        ChatChannel channel = seedGroupChannel(UUID.randomUUID());
        UUID member = join(channel.getId(), ParticipantRole.STUDENT);
        UUID bruno = join(channel.getId(), ParticipantRole.STUDENT);
        Instant base = Instant.now().truncatedTo(ChronoUnit.MILLIS).minusSeconds(10);
        UUID parent = message(channel.getId(), bruno, "prueba", base);
        reply(channel.getId(), member, "probando", base.plusSeconds(1), parent, ModerationStatus.ALLOWED);
        message(channel.getId(), member, "suelto", base.plusSeconds(2));

        ChannelMessagePage page = channelService.history(channel.getId(), member, null, 50);

        assertThat(page.messages()).extracting(ChannelMessageResponse::replyTo).containsExactly(
                null, new ReplyReference(parent, "QUOTE", bruno, "prueba", true), null);
    }

    @Test
    @DisplayName("A message a teacher broadcast delivered is marked in the history, the rest are not")
    void historyMarksTheMessagesABroadcastDelivered() {
        ChatChannel channel = seedGroupChannel(UUID.randomUUID());
        UUID member = join(channel.getId(), ParticipantRole.STUDENT);
        Instant base = Instant.now().truncatedTo(ChronoUnit.MILLIS).minusSeconds(10);
        message(channel.getId(), member, "suelto", base);
        messageRepository.saveAndFlush(ChatMessage.builder()
                .id(UUID.randomUUID())
                .channelId(channel.getId())
                .author(member, AuthorRole.STUDENT)
                .content("aviso")
                .broadcastId(UUID.randomUUID())
                .moderationStatus(ModerationStatus.ALLOWED)
                .createdAt(base.plusSeconds(1))
                .build());

        ChannelMessagePage page = channelService.history(channel.getId(), member, null, 50);

        assertThat(page.messages()).extracting(ChannelMessageResponse::broadcast).containsExactly(true, false);
    }

    @Test
    @DisplayName("HU3/22: the quote does not reveal a parent that moderation kept out of the room")
    void historyDoesNotRevealAHiddenParent() {
        ChatChannel channel = seedGroupChannel(UUID.randomUUID());
        UUID member = join(channel.getId(), ParticipantRole.STUDENT);
        UUID bruno = join(channel.getId(), ParticipantRole.STUDENT);
        Instant base = Instant.now().truncatedTo(ChronoUnit.MILLIS).minusSeconds(10);
        UUID parent = message(channel.getId(), bruno, "insulto", base, ModerationStatus.BLOCKED);
        reply(channel.getId(), member, "no estoy de acuerdo", base.plusSeconds(1), parent, ModerationStatus.ALLOWED);

        ChannelMessagePage page = channelService.history(channel.getId(), member, null, 50);

        assertThat(page.messages()).extracting(ChannelMessageResponse::replyTo)
                .containsExactly(new ReplyReference(parent, "QUOTE", null, null, false));
    }

    @Test
    @DisplayName("HU3/22: around a reply, the quote travels with it")
    void aroundCarriesTheQuote() {
        ChatChannel channel = seedGroupChannel(UUID.randomUUID());
        UUID member = join(channel.getId(), ParticipantRole.STUDENT);
        Instant base = Instant.now().truncatedTo(ChronoUnit.MILLIS).minusSeconds(10);
        UUID parent = message(channel.getId(), member, "original", base);
        UUID reply = reply(channel.getId(), member, "respuesta", base.plusSeconds(1), parent, ModerationStatus.ALLOWED);

        ChannelMessagePage page = channelService.around(channel.getId(), member, null, reply, 31);

        assertThat(page.messages()).first().extracting(ChannelMessageResponse::replyTo)
                .isEqualTo(new ReplyReference(parent, "QUOTE", member, "original", true));
    }

    private ChatChannel seedGroupChannel(final UUID courseId) {
        DirectPlan plan = new DirectPlan(RoomKind.GROUP, courseId, RoomAccess.OPEN,
                ArchiveEffect.UNTOUCHED, true, true, true);
        ChatChannel channel = ChatChannel.fromPlan(UUID.randomUUID(), "group", plan,
                ConversationKeys.group(courseId), Instant.now(), Organizations.ORG_A);
        return channelRepository.saveAndFlush(channel);
    }

    private UUID join(final UUID channelId, final ParticipantRole role) {
        ChatChannelMember member = new ChatChannelMember(UUID.randomUUID(), channelId, UUID.randomUUID(), role,
                Instant.now());
        memberRepository.saveAndFlush(member);
        return member.getUserId();
    }

    @Test
    @DisplayName("A reload keeps the review state of a reported line and the reported mark of its reporter")
    void historyCarriesTheModerationStateAndTheReporterMark() {
        ChatChannel channel = seedGroupChannel(UUID.randomUUID());
        UUID reporter = join(channel.getId(), ParticipantRole.STUDENT);
        UUID other = join(channel.getId(), ParticipantRole.STUDENT);
        UUID author = join(channel.getId(), ParticipantRole.STUDENT);
        Instant base = Instant.now().truncatedTo(ChronoUnit.MILLIS).minusSeconds(10);
        UUID standing = message(channel.getId(), author, "normal", base);
        UUID inReview = published(channel.getId(), author, "reportado", base.plusSeconds(1),
                ModerationStatus.PENDING);
        UUID takenDown = published(channel.getId(), author, "insulto", base.plusSeconds(2),
                ModerationStatus.BLOCKED);
        incidentRepository.saveAndFlush(ChatIncident.builder()
                .withId(UUID.randomUUID())
                .withCourseId(channel.getId())
                .withChannelId(channel.getId())
                .withOriginMessageId(inReview)
                .withReporterId(reporter)
                .withReason(ChatIncidentReason.USER_REPORT)
                .withReportReason(ReportReason.SPAM)
                .withStatus(ChatIncidentStatus.ABIERTO)
                .withOpenedAt(base.plusSeconds(3))
                .build());

        Map<UUID, ChannelMessageResponse> byId = channelService.history(channel.getId(), reporter, null, 50)
                .messages().stream().collect(Collectors.toMap(ChannelMessageResponse::id, line -> line));
        Map<UUID, ChannelMessageResponse> seenByOther = channelService.history(channel.getId(), other, null, 50)
                .messages().stream().collect(Collectors.toMap(ChannelMessageResponse::id, line -> line));

        assertThat(byId.get(standing).moderation()).isNull();
        assertThat(byId.get(standing).reported()).isFalse();
        assertThat(byId.get(inReview).moderation()).isEqualTo("PENDING");
        assertThat(byId.get(inReview).content()).isEqualTo(ModerationCopy.IN_REVIEW);
        assertThat(byId.get(inReview).reported()).isTrue();
        assertThat(byId.get(takenDown).moderation()).isEqualTo("BLOCKED");
        assertThat(byId.get(takenDown).content()).isEqualTo(ModerationCopy.DELETED);
        assertThat(seenByOther.get(inReview).moderation()).isEqualTo("PENDING");
        assertThat(seenByOther.get(inReview).reported()).isFalse();
    }

    private UUID published(final UUID channelId, final UUID authorId, final String content, final Instant createdAt,
                           final ModerationStatus status) {
        UUID id = UUID.randomUUID();
        messageRepository.saveAndFlush(ChatMessage.builder()
                .id(id)
                .channelId(channelId)
                .author(authorId, AuthorRole.STUDENT)
                .content(content)
                .moderationStatus(status)
                .publishedAt(createdAt)
                .createdAt(createdAt)
                .build());
        return id;
    }

    private UUID message(final UUID channelId, final UUID authorId, final String content, final Instant createdAt) {
        return message(channelId, authorId, content, createdAt, ModerationStatus.ALLOWED);
    }

    private UUID message(final UUID channelId, final UUID authorId, final String content, final Instant createdAt,
                         final ModerationStatus status) {
        UUID id = UUID.randomUUID();
        messageRepository.saveAndFlush(ChatMessage.builder()
                .id(id)
                .channelId(channelId)
                .author(authorId, AuthorRole.STUDENT)
                .content(content)
                .moderationStatus(status)
                .createdAt(createdAt)
                .build());
        return id;
    }

    private UUID reply(final UUID channelId, final UUID authorId, final String content, final Instant createdAt,
                       final UUID parent, final ModerationStatus status) {
        UUID id = UUID.randomUUID();
        messageRepository.saveAndFlush(ChatMessage.builder()
                .id(id)
                .channelId(channelId)
                .author(authorId, AuthorRole.STUDENT)
                .content(content)
                .replyTo(parent, ReplyType.QUOTE)
                .moderationStatus(status)
                .createdAt(createdAt)
                .build());
        return id;
    }
}
