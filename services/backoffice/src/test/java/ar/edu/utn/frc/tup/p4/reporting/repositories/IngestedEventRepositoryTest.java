package ar.edu.utn.frc.tup.p4.reporting.repositories;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.reporting.entities.IngestedEvent;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.Tag;

/**
 * Checks the queries behind the latest-events table and the uniqueness of an
 * ingested event (S7, HU08).
 */
@DataJpaTest
@Tag("unit")
class IngestedEventRepositoryTest {

    private static final String CHALLENGES_TEAM = "T03";
    private static final String COURSES_TEAM = "T02";
    private static final String CHALLENGES_TOPIC = "challenges.events";
    private static final String COURSES_TOPIC = "courses.events";
    private static final OffsetDateTime BASE = OffsetDateTime.of(2026, 9, 26, 12, 0, 0, 0, ZoneOffset.UTC);
    private static final int PAGE_SIZE = 10;
    // More events received at the same instant than a page holds.
    private static final int TIED_EVENTS = 25;

    @Autowired
    private IngestedEventRepository repository;

    private IngestedEvent event(String eventId, String sourceTeam, String topic, int minutesAfterBase) {
        IngestedEvent ingestedEvent = new IngestedEvent();
        ingestedEvent.setOrganizationId(TestOrganizations.ORGANIZATION_ID);
        ingestedEvent.setEventId(eventId);
        ingestedEvent.setSourceTeam(sourceTeam);
        ingestedEvent.setTopic(topic);
        ingestedEvent.setEventType("CHALLENGE_COMPLETED");
        ingestedEvent.setProducer("challenges-service");
        ingestedEvent.setOccurredAt(BASE.plusMinutes(minutesAfterBase).minusSeconds(5));
        ingestedEvent.setReceivedAt(BASE.plusMinutes(minutesAfterBase));
        ingestedEvent.setPayload("{\"courseId\":\"C-1\"}");
        return ingestedEvent;
    }

    @Test
@DisplayName("Latest events come newest to oldest and respect the limit")
    void findAllByOrderByReceivedAtDescIdDesc_severalEvents_returnsNewestFirstUpToLimit() {
        // GIVEN
        repository.saveAndFlush(event("e-1", CHALLENGES_TEAM, CHALLENGES_TOPIC, 1));
        repository.saveAndFlush(event("e-2", COURSES_TEAM, COURSES_TOPIC, 3));
        repository.saveAndFlush(event("e-3", CHALLENGES_TEAM, CHALLENGES_TOPIC, 2));

        // WHEN
        List<IngestedEvent> latest = repository.findAllByOrderByReceivedAtDescIdDesc(PageRequest.of(0, 2));

        // THEN
        assertEquals(List.of("e-2", "e-3"), latest.stream().map(IngestedEvent::getEventId).toList());
    }

    @Test
    @DisplayName("The topic filter only returns the events of that team")
    void findBySourceTeamOrderByReceivedAtDescIdDesc_otherTeamsPresent_returnsOnlyThatTeam() {
        // GIVEN
        repository.saveAndFlush(event("e-1", CHALLENGES_TEAM, CHALLENGES_TOPIC, 1));
        repository.saveAndFlush(event("e-2", COURSES_TEAM, COURSES_TOPIC, 2));
        repository.saveAndFlush(event("e-3", CHALLENGES_TEAM, CHALLENGES_TOPIC, 3));

        // WHEN
        List<IngestedEvent> challenges = repository.findBySourceTeamOrderByReceivedAtDescIdDesc(
                CHALLENGES_TEAM, PageRequest.of(0, 50));

        // THEN
        assertEquals(List.of("e-3", "e-1"), challenges.stream().map(IngestedEvent::getEventId).toList());
    }

    @Test
    @DisplayName("The organization filter only returns the events of that organization, newest first")
    void findByOrganizationIdOrderByReceivedAtDescIdDesc_otherOrganizationPresent_returnsOnlyItsEvents() {
        // GIVEN
        UUID organizationA = UUID.randomUUID();
        UUID organizationB = UUID.randomUUID();
        repository.saveAndFlush(eventOf(organizationA, "e-1", CHALLENGES_TEAM, CHALLENGES_TOPIC, 1));
        repository.saveAndFlush(eventOf(organizationB, "e-2", COURSES_TEAM, COURSES_TOPIC, 2));
        repository.saveAndFlush(eventOf(organizationA, "e-3", COURSES_TEAM, COURSES_TOPIC, 3));

        // WHEN
        List<IngestedEvent> latest = repository.findByOrganizationIdOrderByReceivedAtDescIdDesc(
                organizationA, PageRequest.of(0, 50));
        List<IngestedEvent> courses = repository.findByOrganizationIdAndSourceTeamOrderByReceivedAtDescIdDesc(
                organizationA, COURSES_TEAM, PageRequest.of(0, 50));

        // THEN
        assertEquals(List.of("e-3", "e-1"), latest.stream().map(IngestedEvent::getEventId).toList());
        assertEquals(List.of("e-3"), courses.stream().map(IngestedEvent::getEventId).toList());
    }

    private IngestedEvent eventOf(UUID organizationId, String eventId, String sourceTeam, String topic,
            int minutesAfterBase) {
        IngestedEvent ingestedEvent = event(eventId, sourceTeam, topic, minutesAfterBase);
        ingestedEvent.setOrganizationId(organizationId);
        return ingestedEvent;
    }

    // Saves more events received at the very same instant than a page holds,
    // between an older and a newer one, as a Kafka batch does.
    private List<IngestedEvent> saveBatchOfTiedEvents(UUID organizationId, String sourceTeam, String topic) {
        repository.saveAndFlush(eventOf(organizationId, "old", sourceTeam, topic, -1));
        List<IngestedEvent> tied = new ArrayList<>();
        for (int index = 0; index < TIED_EVENTS; index++) {
            tied.add(repository.saveAndFlush(eventOf(organizationId, "tied-" + index, sourceTeam, topic, 0)));
        }
        repository.saveAndFlush(eventOf(organizationId, "new", sourceTeam, topic, 1));
        return tied;
    }

    // Reads the pages one after the other until one comes back shorter than
    // the page size, as a caller navigating with `page` does.
    private List<IngestedEvent> readAllPages(Function<PageRequest, List<IngestedEvent>> reader) {
        List<IngestedEvent> all = new ArrayList<>();
        int page = 0;
        List<IngestedEvent> current;
        do {
            current = reader.apply(PageRequest.of(page, PAGE_SIZE));
            all.addAll(current);
            page++;
        } while (current.size() == PAGE_SIZE);
        return all;
    }

    private void assertEveryEventOnceInOrder(List<IngestedEvent> pages, List<IngestedEvent> tied) {
        List<UUID> ids = pages.stream().map(IngestedEvent::getId).toList();
        assertEquals(TIED_EVENTS + 2, ids.size(), "no event may be skipped");
        assertEquals(ids.size(), Set.copyOf(ids).size(), "no event may be repeated");
        assertEquals("new", pages.get(0).getEventId());
        assertEquals("old", pages.get(pages.size() - 1).getEventId());
        List<UUID> tiedInPageOrder = pages.stream().filter(found -> found.getEventId().startsWith("tied-"))
                .map(IngestedEvent::getId).toList();
        // The database compares a UUID byte by byte, which is the order of its text; UUID.compareTo
        // compares signed longs and would put the ids that start with 8 to f last.
        List<UUID> tiedByIdDesc = tied.stream().map(IngestedEvent::getId)
                .sorted(Comparator.comparing(UUID::toString).reversed()).toList();
        assertEquals(tiedByIdDesc, tiedInPageOrder, "events of the same instant go by id, highest first");
    }

    @Test
    @DisplayName("Consecutive pages of every team never repeat nor skip events received at the same instant")
    void findAllByOrderByReceivedAtDescIdDesc_moreTiedEventsThanAPage_everyEventOnceAndInOrder() {
        // GIVEN
        List<IngestedEvent> tied = saveBatchOfTiedEvents(TestOrganizations.ORGANIZATION_ID, CHALLENGES_TEAM,
                CHALLENGES_TOPIC);

        // WHEN
        List<IngestedEvent> pages = readAllPages(page -> repository.findAllByOrderByReceivedAtDescIdDesc(page));

        // THEN
        assertEveryEventOnceInOrder(pages, tied);
    }

    @Test
    @DisplayName("Consecutive pages of one team never repeat nor skip events received at the same instant")
    void findBySourceTeamOrderByReceivedAtDescIdDesc_moreTiedEventsThanAPage_everyEventOnceAndInOrder() {
        // GIVEN: another team publishes at the same instant and must not appear
        List<IngestedEvent> tied = saveBatchOfTiedEvents(TestOrganizations.ORGANIZATION_ID, CHALLENGES_TEAM,
                CHALLENGES_TOPIC);
        repository.saveAndFlush(event("other-team", COURSES_TEAM, COURSES_TOPIC, 0));

        // WHEN
        List<IngestedEvent> pages = readAllPages(
                page -> repository.findBySourceTeamOrderByReceivedAtDescIdDesc(CHALLENGES_TEAM, page));

        // THEN
        assertEveryEventOnceInOrder(pages, tied);
    }

    @Test
    @DisplayName("Consecutive pages of one organization never repeat nor skip events received at the same instant")
    void findByOrganizationIdOrderByReceivedAtDescIdDesc_moreTiedEventsThanAPage_everyEventOnceAndInOrder() {
        // GIVEN: another organization receives an event at the same instant and must not appear
        UUID organization = UUID.randomUUID();
        List<IngestedEvent> tied = saveBatchOfTiedEvents(organization, CHALLENGES_TEAM, CHALLENGES_TOPIC);
        repository.saveAndFlush(eventOf(UUID.randomUUID(), "other-organization", CHALLENGES_TEAM,
                CHALLENGES_TOPIC, 0));

        // WHEN
        List<IngestedEvent> pages = readAllPages(
                page -> repository.findByOrganizationIdOrderByReceivedAtDescIdDesc(organization, page));

        // THEN
        assertEveryEventOnceInOrder(pages, tied);
    }

    @Test
    @DisplayName("Consecutive pages of one organization and team never repeat nor skip events received at the same instant")
    void findByOrganizationIdAndSourceTeamOrderByReceivedAtDescIdDesc_moreTiedEventsThanAPage_everyEventOnceAndInOrder() {
        // GIVEN: the same organization publishes from another team at the same instant
        UUID organization = UUID.randomUUID();
        List<IngestedEvent> tied = saveBatchOfTiedEvents(organization, CHALLENGES_TEAM, CHALLENGES_TOPIC);
        repository.saveAndFlush(eventOf(organization, "other-team", COURSES_TEAM, COURSES_TOPIC, 0));

        // WHEN
        List<IngestedEvent> pages = readAllPages(page -> repository
                .findByOrganizationIdAndSourceTeamOrderByReceivedAtDescIdDesc(organization, CHALLENGES_TEAM, page));

        // THEN
        assertEveryEventOnceInOrder(pages, tied);
    }

    @Test
@DisplayName("A team that never published returns an empty list")
    void findBySourceTeamOrderByReceivedAtDescIdDesc_teamWithoutEvents_returnsEmptyList() {
        // GIVEN
        repository.saveAndFlush(event("e-1", CHALLENGES_TEAM, CHALLENGES_TOPIC, 1));

        // WHEN
        List<IngestedEvent> courses = repository.findBySourceTeamOrderByReceivedAtDescIdDesc(
                COURSES_TEAM, PageRequest.of(0, 50));

        // THEN
        assertTrue(courses.isEmpty());
    }

    @Test
    @DisplayName("Recent events are counted per team, inclusive at the start of the window")
    void countBySourceTeamReceivedSince_eventsInAndOutOfWindow_countsOnlyRecentPerTeam() {
        // GIVEN: window starts at BASE + 60; e-1 is older, e-2 is exactly at the start
        repository.saveAndFlush(event("e-1", CHALLENGES_TEAM, CHALLENGES_TOPIC, 59));
        repository.saveAndFlush(event("e-2", CHALLENGES_TEAM, CHALLENGES_TOPIC, 60));
        repository.saveAndFlush(event("e-3", CHALLENGES_TEAM, CHALLENGES_TOPIC, 90));
        repository.saveAndFlush(event("e-4", COURSES_TEAM, COURSES_TOPIC, 100));
        repository.saveAndFlush(event("e-5", "T07", "llm.events", 10));

        // WHEN
        Map<String, Long> counts = repository.countBySourceTeamReceivedSince(BASE.plusMinutes(60)).stream()
                .collect(Collectors.toMap(SourceEventCount::getSourceTeam, SourceEventCount::getEvents));

        // THEN: T07 has no recent event, so it has no row
        assertEquals(Map.of(CHALLENGES_TEAM, 2L, COURSES_TEAM, 1L), counts);
    }

    @Test
    @DisplayName("Without recent events the grouped count is empty")
    void countBySourceTeamReceivedSince_noRecentEvents_returnsEmptyList() {
        // GIVEN
        repository.saveAndFlush(event("e-1", CHALLENGES_TEAM, CHALLENGES_TOPIC, 1));

        // WHEN
        List<SourceEventCount> counts = repository.countBySourceTeamReceivedSince(BASE.plusHours(2));

        // THEN
        assertTrue(counts.isEmpty());
    }

    @Test
    @DisplayName("The same eventId is not stored twice from the same topic")
    void saveAndFlush_sameEventIdAndTopic_rejectsDuplicate() {
        // GIVEN
        repository.saveAndFlush(event("e-1", CHALLENGES_TEAM, CHALLENGES_TOPIC, 1));

        // WHEN / THEN
        assertThrows(DataIntegrityViolationException.class,
                () -> repository.saveAndFlush(event("e-1", CHALLENGES_TEAM, CHALLENGES_TOPIC, 2)));
    }

    @Test
@DisplayName("The same eventId does enter from another topic: it is another fact")
    void saveAndFlush_sameEventIdOtherTopic_isAccepted() {
        // GIVEN
        repository.saveAndFlush(event("e-1", CHALLENGES_TEAM, CHALLENGES_TOPIC, 1));

        // WHEN
        repository.saveAndFlush(event("e-1", COURSES_TEAM, COURSES_TOPIC, 2));

        // THEN
        assertEquals(2, repository.count());
    }

    @Test
    @DisplayName("If the recorder leaves receivedAt null, it is stamped on persist")
    void saveAndFlush_withoutReceivedAt_stampsReceptionInstant() {
        // GIVEN
        IngestedEvent ingestedEvent = event("e-1", CHALLENGES_TEAM, CHALLENGES_TOPIC, 1);
        ingestedEvent.setReceivedAt(null);

        // WHEN
        IngestedEvent saved = repository.saveAndFlush(ingestedEvent);

        // THEN
        assertNotNull(saved.getReceivedAt());
    }
}
