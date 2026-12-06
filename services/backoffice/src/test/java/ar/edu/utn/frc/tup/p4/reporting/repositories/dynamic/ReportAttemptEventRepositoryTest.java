package ar.edu.utn.frc.tup.p4.reporting.repositories.dynamic;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.reporting.entities.IngestedEvent;
import ar.edu.utn.frc.tup.p4.reporting.repositories.IngestedEventRepository;
import ar.edu.utn.frc.tup.p4.reporting.services.dynamic.engine.AttemptFact;
import ar.edu.utn.frc.tup.p4.reporting.services.challengeformat.ChallengeFormatProperties;
import ar.edu.utn.frc.tup.p4.reporting.services.dynamic.engine.AttemptFactParser;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Checks the only query the report engine reads attempts with (US-15) and
 * that a stored payload comes back in a form the parser understands.
 */
@DataJpaTest
@Tag("unit")
class ReportAttemptEventRepositoryTest {

    private static final String T03 = "T03";

    private static final String COMPLETED = "CHALLENGE_COMPLETED";

    /** September 2026 in Cordoba: [START, END). */
    private static final OffsetDateTime START = OffsetDateTime.of(2026, 9, 1, 3, 0, 0, 0, ZoneOffset.UTC);

    private static final OffsetDateTime END = OffsetDateTime.of(2026, 10, 1, 3, 0, 0, 0, ZoneOffset.UTC);

    private static final String PAYLOAD =
            "{\"id_user\":\"u-1\",\"id_course\":\"c-1\",\"challenge_id\":\"ch-1\",\"result\":{\"status\":\"APPROVED\"}}";

    @Autowired
    private ReportAttemptEventRepository repository;

    @Autowired
    private IngestedEventRepository ingestedEvents;

    private void save(String eventId, String sourceTeam, String eventType, OffsetDateTime occurredAt) {
        IngestedEvent event = new IngestedEvent();
        event.setOrganizationId(TestOrganizations.ORGANIZATION_ID);
        event.setEventId(eventId);
        event.setSourceTeam(sourceTeam);
        event.setTopic("challenges.events");
        event.setEventType(eventType);
        event.setProducer("challenges-service");
        event.setOccurredAt(occurredAt);
        event.setReceivedAt(occurredAt.plusSeconds(2));
        event.setPayload(PAYLOAD);
        ingestedEvents.saveAndFlush(event);
    }

    private List<AttemptEventRow> read() {
        try (Stream<AttemptEventRow> rows = repository.streamAttempts(TestOrganizations.ORGANIZATION_ID,
                List.of(T03), AttemptFactParser.EVENT_TYPES, START, END)) {
            return rows.sorted((left, right) -> left.getEventId().compareTo(right.getEventId())).toList();
        }
    }

    private List<String> readIds() {
        return read().stream().map(AttemptEventRow::getEventId).toList();
    }

    @Test
    @DisplayName("streamAttempts - the period is [start, end) over the envelope timestamp")
    void streamAttempts_eventsAroundThePeriod_readsHalfOpenRange() {
        // GIVEN
        save("e-1-before", T03, COMPLETED, START.minusSeconds(1));
        save("e-2-first", T03, COMPLETED, START);
        save("e-3-last", T03, COMPLETED, END.minusSeconds(1));
        save("e-4-after", T03, COMPLETED, END);

        // WHEN
        List<String> ids = readIds();

        // THEN
        assertEquals(List.of("e-2-first", "e-3-last"), ids);
    }

    @Test
    @DisplayName("streamAttempts - only the closing events of the given source team come back")
    void streamAttempts_otherTypesAndTeams_areLeftOut() {
        // GIVEN
        OffsetDateTime inside = START.plusDays(10);
        save("e-1-completed", T03, COMPLETED, inside);
        save("e-2-aborted", T03, "CHALLENGE_ABORTED", inside);
        save("e-3-opened", T03, "CHALLENGE_OPENED", inside);
        save("e-4-other-team", "T02", COMPLETED, inside);

        // WHEN
        List<String> ids = readIds();

        // THEN
        assertEquals(List.of("e-1-completed", "e-2-aborted"), ids);
    }

    @Test
    @DisplayName("streamAttempts - a row carries the envelope columns and a payload the parser can read")
    void streamAttempts_storedEvent_projectsColumnsAndReadablePayload() {
        // GIVEN
        OffsetDateTime occurredAt = START.plusDays(10);
        save("e-1", T03, COMPLETED, occurredAt);
        AttemptFactParser parser = new AttemptFactParser(new ObjectMapper(), new ChallengeFormatProperties());

        // WHEN
        AttemptEventRow row = read().get(0);
        AttemptFact fact = parser.parse(row.getEventId(), row.getEventType(), row.getOccurredAt().toInstant(),
                row.getPayload()).orElseThrow();

        // THEN
        assertEquals("e-1", row.getEventId());
        assertEquals(COMPLETED, row.getEventType());
        assertEquals(occurredAt.toInstant(), row.getOccurredAt().toInstant());
        assertEquals("c-1", fact.courseId());
        assertEquals("u-1", fact.studentId());
        assertEquals("ch-1", fact.challengeId());
        assertEquals(AttemptFact.Verdict.APPROVED, fact.verdict());
    }
    @Test
    @DisplayName("streamAttempts - with organizationId filters attempts by organization")
    void streamAttempts_withOrganizationId_filtersByOrganization() {
        // GIVEN
        UUID otherOrg = UUID.fromString("99999999-9999-4999-8999-999999999999");
        save("e-org-1", T03, COMPLETED, START);

        IngestedEvent otherEvent = new IngestedEvent();
        otherEvent.setOrganizationId(otherOrg);
        otherEvent.setEventId("e-org-2");
        otherEvent.setSourceTeam(T03);
        otherEvent.setTopic("challenges.events");
        otherEvent.setEventType(COMPLETED);
        otherEvent.setProducer("challenges-service");
        otherEvent.setOccurredAt(START);
        otherEvent.setReceivedAt(START.plusSeconds(1));
        otherEvent.setPayload(PAYLOAD);
        ingestedEvents.saveAndFlush(otherEvent);

        // WHEN
        try (Stream<AttemptEventRow> rows = repository.streamAttempts(TestOrganizations.ORGANIZATION_ID,
                List.of(T03), AttemptFactParser.EVENT_TYPES, START, END)) {
            List<String> ids = rows.map(AttemptEventRow::getEventId).toList();

            // THEN
            assertEquals(List.of("e-org-1"), ids);
        }
    }
}
