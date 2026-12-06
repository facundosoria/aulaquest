package com.utn.socialnotifications.chat.moderation.history;

import static org.assertj.core.api.Assertions.assertThat;

import com.utn.socialnotifications.chat.incident.model.ChatIncident;
import com.utn.socialnotifications.chat.incident.model.ChatIncidentReason;
import com.utn.socialnotifications.chat.incident.model.ChatIncidentStatus;
import com.utn.socialnotifications.chat.incident.repository.ChatIncidentRepository;
import com.utn.socialnotifications.chat.moderation.model.ChatModerationIncident;
import com.utn.socialnotifications.chat.moderation.model.IncidentStatus;
import com.utn.socialnotifications.chat.moderation.model.ModerationSeverity;
import com.utn.socialnotifications.chat.moderation.repository.ChatModerationIncidentRepository;
import com.utn.socialnotifications.chat.repository.ChatChannelRepository;
import com.utn.socialnotifications.chat.repository.ChatMessageRepository;
import com.utn.socialnotifications.chat.support.ChatFixtures;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.transaction.annotation.Transactional;

/**
 * Integration tests for the unified moderation history read model (HU 3/20 - T01).
 *
 * <p>The read model answers from three tables that each hold one half of the story: the incident
 * carries the course and the lifecycle, the message carries its author, and the appeal carries how
 * the complaint ended. These tests pin the join and, above all, that every filter is resolved in
 * the database rather than over an already paged result.</p>
 */
@SpringBootTest
@Transactional
@DisplayName("Unified moderation history read model (HU 3/20 - T01)")
@SuppressWarnings({"PMD.AtLeastOneConstructor", "PMD.AvoidDuplicateLiterals", "PMD.TooManyFields"})
class ModerationHistoryServiceTest {

    /** Reference instant every seeded row is positioned around. */
    private static final Instant T0 = Instant.parse("2026-10-01T00:00:00Z");

    @Autowired
    private ModerationHistoryService historyService;

    @Autowired
    private ChatChannelRepository channelRepository;

    @Autowired
    private ChatMessageRepository messageRepository;

    @Autowired
    private ChatIncidentRepository incidentRepository;

    @Autowired
    private ChatModerationIncidentRepository moderationIncidentRepository;

    private UUID courseA;
    private UUID courseB;
    private UUID channelA;
    private UUID channelB;
    private UUID ana;
    private UUID bruno;

    @BeforeEach
    void setUp() {
        courseA = UUID.randomUUID();
        courseB = UUID.randomUUID();
        channelA = UUID.randomUUID();
        channelB = UUID.randomUUID();
        ana = UUID.randomUUID();
        bruno = UUID.randomUUID();

        channelRepository.saveAndFlush(ChatFixtures.courseChannel(channelA, "curso A", courseA));
        channelRepository.saveAndFlush(ChatFixtures.courseChannel(channelB, "curso B", courseB));
    }

    @Test
    @DisplayName("An incident carries author, channel, date, reason and the filter verdict")
    void showsTheWholeStoryOfAnIncident() {
        final UUID messageId = blockedMessage(channelA, ana, T0);
        final UUID incidentId = incident(courseA, channelA, messageId, T0);
        moderationIncident(messageId, "HATE_SPEECH", ModerationSeverity.HIGH, IncidentStatus.CONFIRMED);

        final Page<ModerationHistoryEntry> page = historyService.search(
                new ModerationHistoryFilter(courseA, null, null, null), PageRequest.of(0, 10));

        assertThat(page.getTotalElements()).isEqualTo(1);
        final ModerationHistoryEntry entry = page.getContent().get(0);
        assertThat(entry.incidentId()).isEqualTo(incidentId);
        assertThat(entry.courseId()).isEqualTo(courseA);
        assertThat(entry.channelId()).isEqualTo(channelA);
        assertThat(entry.messageId()).isEqualTo(messageId);
        assertThat(entry.authorId()).isEqualTo(ana);
        assertThat(entry.incidentType()).isEqualTo(ChatIncidentReason.MODERATION_BLOCK);
        assertThat(entry.incidentStatus()).isEqualTo(ChatIncidentStatus.ABIERTO);
        assertThat(entry.severity()).isEqualTo(ModerationSeverity.HIGH);
        assertThat(entry.category()).isEqualTo("HATE_SPEECH");
        assertThat(entry.occurredAt()).isEqualTo(T0);
    }

    @Test
    @DisplayName("An incident with no moderation verdict reports a null category")
    void reportsAnIncidentWithoutVerdict() {
        final UUID messageId = blockedMessage(channelA, ana, T0);
        incident(courseA, channelA, messageId, T0);

        final Page<ModerationHistoryEntry> page = historyService.search(
                new ModerationHistoryFilter(courseA, null, null, null), PageRequest.of(0, 10));

        assertThat(page.getContent()).hasSize(1);
        final ModerationHistoryEntry entry = page.getContent().get(0);
        assertThat(entry.category()).isNull();
    }

    @Test
    @DisplayName("Filtering by course leaves out every other course")
    void filtersByCourse() {
        incident(courseA, channelA, blockedMessage(channelA, ana, T0), T0);
        incident(courseB, channelB, blockedMessage(channelB, bruno, T0), T0);

        final Page<ModerationHistoryEntry> page = historyService.search(
                new ModerationHistoryFilter(courseA, null, null, null), PageRequest.of(0, 10));

        assertThat(page.getContent())
                .hasSize(1)
                .allSatisfy(entry -> assertThat(entry.courseId()).isEqualTo(courseA));
    }

    @Test
    @DisplayName("Filtering by user matches whoever wrote the message, not whoever reported it")
    void filtersByAuthor() {
        incident(courseA, channelA, blockedMessage(channelA, ana, T0), T0);
        incident(courseA, channelA, blockedMessage(channelA, bruno, T0), T0);

        final Page<ModerationHistoryEntry> page = historyService.search(
                new ModerationHistoryFilter(null, ana, null, null), PageRequest.of(0, 10));

        assertThat(page.getContent())
                .hasSize(1)
                .allSatisfy(entry -> assertThat(entry.authorId()).isEqualTo(ana));
    }

    @Test
    @DisplayName("The date range includes its start and excludes its end")
    void appliesHalfOpenDateRange() {
        final Instant start = T0;
        final Instant inside = T0.plus(1, ChronoUnit.DAYS);
        final Instant end = T0.plus(2, ChronoUnit.DAYS);

        final UUID atStart = incident(courseA, channelA, blockedMessage(channelA, ana, start), start);
        final UUID inBetween = incident(courseA, channelA, blockedMessage(channelA, ana, inside), inside);
        incident(courseA, channelA, blockedMessage(channelA, ana, end), end);

        final Page<ModerationHistoryEntry> page = historyService.search(
                new ModerationHistoryFilter(courseA, null, start, end), PageRequest.of(0, 10));

        assertThat(page.getContent())
                .extracting(ModerationHistoryEntry::incidentId)
                .containsExactlyInAnyOrder(atStart, inBetween);
    }

    @Test
    @DisplayName("Combined filters return only what satisfies all of them")
    void appliesCombinedFilters() {
        final Instant inRange = T0.plus(1, ChronoUnit.DAYS);
        final Instant outOfRange = T0.plus(9, ChronoUnit.DAYS);

        final UUID wanted = incident(courseA, channelA, blockedMessage(channelA, ana, inRange), inRange);
        incident(courseA, channelA, blockedMessage(channelA, bruno, inRange), inRange);
        incident(courseB, channelB, blockedMessage(channelB, ana, inRange), inRange);
        incident(courseA, channelA, blockedMessage(channelA, ana, outOfRange), outOfRange);

        final Page<ModerationHistoryEntry> page = historyService.search(
                new ModerationHistoryFilter(courseA, ana, T0, T0.plus(2, ChronoUnit.DAYS)),
                PageRequest.of(0, 10));

        assertThat(page.getContent())
                .extracting(ModerationHistoryEntry::incidentId)
                .containsExactly(wanted);
    }

    @Test
    @DisplayName("Pages keep the filter and arrive newest first")
    void pagesNewestFirstWithoutLosingTheFilter() {
        final UUID newest = incident(courseA, channelA,
                blockedMessage(channelA, ana, T0.plus(3, ChronoUnit.DAYS)), T0.plus(3, ChronoUnit.DAYS));
        final UUID middle = incident(courseA, channelA,
                blockedMessage(channelA, ana, T0.plus(2, ChronoUnit.DAYS)), T0.plus(2, ChronoUnit.DAYS));
        final UUID oldest = incident(courseA, channelA,
                blockedMessage(channelA, ana, T0.plus(1, ChronoUnit.DAYS)), T0.plus(1, ChronoUnit.DAYS));
        incident(courseB, channelB, blockedMessage(channelB, ana, T0.plus(4, ChronoUnit.DAYS)),
                T0.plus(4, ChronoUnit.DAYS));

        final ModerationHistoryFilter filter = new ModerationHistoryFilter(courseA, null, null, null);

        final Page<ModerationHistoryEntry> first = historyService.search(filter, PageRequest.of(0, 2));
        assertThat(first.getTotalElements()).isEqualTo(3);
        assertThat(first.getContent())
                .extracting(ModerationHistoryEntry::incidentId)
                .containsExactly(newest, middle);

        final Page<ModerationHistoryEntry> second = historyService.search(filter, PageRequest.of(1, 2));
        assertThat(second.getContent())
                .extracting(ModerationHistoryEntry::incidentId)
                .containsExactly(oldest);
    }

    @Test
    @DisplayName("A page larger than the maximum is capped instead of being served whole")
    void capsThePageSize() {
        for (int i = 0; i < 3; i++) {
            final Instant at = T0.plus(i, ChronoUnit.HOURS);
            incident(courseA, channelA, blockedMessage(channelA, ana, at), at);
        }

        final Page<ModerationHistoryEntry> page = historyService.search(
                new ModerationHistoryFilter(courseA, null, null, null), PageRequest.of(0, 500));

        assertThat(page.getSize()).isEqualTo(ModerationHistoryService.MAX_PAGE_SIZE);
        assertThat(page.getContent()).hasSize(3);
    }

    @Test
    @DisplayName("The read model never carries the blocked text")
    void neverCarriesTheBlockedText() {
        final UUID messageId = blockedMessage(channelA, ana, T0);
        incident(courseA, channelA, messageId, T0);

        final Page<ModerationHistoryEntry> page = historyService.search(
                new ModerationHistoryFilter(courseA, null, null, null), PageRequest.of(0, 10));

        assertThat(List.of(ModerationHistoryEntry.class.getRecordComponents()))
                .noneSatisfy(component -> assertThat(component.getName()).isEqualTo("content"));
        assertThat(page.getContent()).hasSize(1);
    }

    private UUID blockedMessage(final UUID channelId, final UUID authorId, final Instant createdAt) {
        final UUID messageId = UUID.randomUUID();
        messageRepository.saveAndFlush(
                ChatFixtures.message(messageId, channelId, authorId, "mensaje moderado", true, createdAt));
        return messageId;
    }

    private UUID incident(final UUID courseId, final UUID channelId, final UUID messageId, final Instant openedAt) {
        final ChatIncident incident = ChatIncident.builder()
                .withCourseId(courseId)
                .withChannelId(channelId)
                .withOriginMessageId(messageId)
                .withReason(ChatIncidentReason.MODERATION_BLOCK)
                .withSeverity(ModerationSeverity.HIGH)
                .withOpenedAt(openedAt)
                .build();
        incidentRepository.saveAndFlush(incident);
        return incident.getId();
    }

    private void moderationIncident(final UUID messageId, final String category,
                                    final ModerationSeverity severity, final IncidentStatus status) {
        moderationIncidentRepository.saveAndFlush(ChatModerationIncident.builder()
                .withIncidentId(UUID.randomUUID())
                .withMessageId(messageId)
                .withStatus(status)
                .withSeverity(severity)
                .withCategory(category)
                .withRetentionHold(true)
                .withCreatedAt(Instant.now())
                .build());
    }

}

