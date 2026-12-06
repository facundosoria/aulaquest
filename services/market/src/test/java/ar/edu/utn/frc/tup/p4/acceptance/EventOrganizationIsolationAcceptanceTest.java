package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.dtos.events.CourseCohortArchivedDto;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionItemSnapshot;
import ar.edu.utn.frc.tup.p4.entities.ProcessedEventEntity;
import ar.edu.utn.frc.tup.p4.exceptions.MalformedEventException;
import ar.edu.utn.frc.tup.p4.exceptions.MissingOrganizationEventException;
import ar.edu.utn.frc.tup.p4.listeners.CoursesEventHandler;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionMode;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.AuctionRepository;
import ar.edu.utn.frc.tup.p4.repositories.ProcessedEventRepository;
import ar.edu.utn.frc.tup.p4.services.CourseMarketAvailabilityService;
import ar.edu.utn.frc.tup.p4.services.CourseMembershipService;
import ar.edu.utn.frc.tup.p4.services.ProcessedEventService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static ar.edu.utn.frc.tup.p4.support.TestOrganizations.ORG_A;
import static ar.edu.utn.frc.tup.p4.support.TestOrganizations.ORG_B;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Events of one organization never affect the rows of another, on the real handler, repositories and
 * dedupe table (identity adoption, B3). {@code COURSE_COHORT_ARCHIVED} stands for every consumer: the
 * crossed-event checks of each of them are unit tests of their handlers.
 */
@SpringBootTest
@DisplayName("Inbound events: organization isolation and per-organization idempotency")
class EventOrganizationIsolationAcceptanceTest {

    private static final UUID COHORT_X = UUID.fromString("b3000000-0000-4000-8000-000000000001");
    private static final UUID COHORT_Y = UUID.fromString("b3000000-0000-4000-8000-000000000002");
    private static final UUID COHORT_Z = UUID.fromString("b3000000-0000-4000-8000-000000000003");
    private static final Set<String> COURSES = Set.of(COHORT_X.toString(), COHORT_Y.toString(),
            COHORT_Z.toString());
    private static final LocalDateTime START = LocalDateTime.of(2026, 10, 25, 9, 0);
    private static final String TYPE = CoursesEventHandler.EVENT_TYPE_COURSE_COHORT_ARCHIVED;

    @MockitoBean private CourseMembershipService memberships;
    @MockitoBean private CourseMarketAvailabilityService market;

    @Autowired private CoursesEventHandler coursesEvents;
    @Autowired private AuctionRepository auctions;
    @Autowired private ProcessedEventRepository processedEvents;
    @Autowired private ProcessedEventService deduplication;
    @Autowired private PlatformTransactionManager transactions;

    private final java.util.List<UUID> eventIds = new java.util.ArrayList<>();

    @AfterEach
    void cleanUp() {
        auctions.deleteAll(auctions.findAll().stream().filter(a -> COURSES.contains(a.getCourseId())).toList());
        processedEvents.deleteAll(processedEvents.findAll().stream()
                .filter(row -> eventIds.contains(row.getEventId())).toList());
    }

    private EventEnvelope<CourseCohortArchivedDto> archive(UUID eventId, UUID cohort, UUID organization) {
        eventIds.add(eventId);
        EventEnvelope<CourseCohortArchivedDto> eventWithoutOrganization = new EventEnvelope<>(eventId, TYPE, 1, Instant.now(),
                "tema-02-cursos-matricula",
                new CourseCohortArchivedDto(cohort, UUID.randomUUID(), Instant.parse("2026-10-21T12:00:00Z")));
        return organization == null ? eventWithoutOrganization : eventWithoutOrganization.withOrganization(organization);
    }

    private AuctionEntity open(UUID cohort, UUID organization) {
        AuctionEntity auction = new AuctionEntity();
        auction.setOrganizationId(organization);
        auction.setCourseId(cohort.toString());
        auction.setCreatedBy("prof-1");
        auction.setStatus(AuctionStatus.DRAFT);
        auction.setMode(AuctionMode.VISIBLE);
        auction.setDurationMinutes(120);
        auction.setFinalPhaseMinutes(5);
        auction.setMinIncrement(BigDecimal.ONE);
        auction.setBaseAmount(BigDecimal.TEN);
        auction.setItemSnapshot(AuctionItemSnapshot.builder().templateId("b3-shield").itemType(ItemType.SHIELD)
                .itemName("Template shield").charges(2).applicableChallenges(ChallengeApplicability.ALL).usableInExams(true).build());
        auction.schedule(START);
        auction.transitionTo(AuctionStatus.OPEN);
        auction.setStartsAt(START);
        auction.setEndsAt(START.plusMinutes(120));
        return auctions.saveAndFlush(auction);
    }

    private AuctionStatus statusOf(AuctionEntity auction) {
        return auctions.findById(auction.getId()).orElseThrow().getStatus();
    }

    private List<ProcessedEventEntity> rowsOf(UUID eventId) {
        return processedEvents.findAll().stream().filter(row -> eventId.equals(row.getEventId())).toList();
    }

    @Test
    @DisplayName("the same event_id is processed once in each organization, and a redelivery is a no-op")
    void sameEventIdIsProcessedOncePerOrganization() {
        AuctionEntity ofA = open(COHORT_X, ORG_A);
        AuctionEntity ofB = open(COHORT_Y, ORG_B);
        UUID eventId = UUID.randomUUID();

        coursesEvents.handle(archive(eventId, COHORT_X, ORG_A));
        coursesEvents.handle(archive(eventId, COHORT_Y, ORG_B));
        coursesEvents.handle(archive(eventId, COHORT_X, ORG_A));
        coursesEvents.handle(archive(eventId, COHORT_Y, ORG_B));

        assertThat(statusOf(ofA)).isEqualTo(AuctionStatus.CANCELLED);
        assertThat(statusOf(ofB)).isEqualTo(AuctionStatus.CANCELLED);
        assertThat(rowsOf(eventId)).extracting(ProcessedEventEntity::getOrganizationId)
                .containsExactlyInAnyOrder(ORG_A, ORG_B);
        assertThat(rowsOf(eventId)).extracting(ProcessedEventEntity::getConsumer)
                .containsOnly(ProcessedEventService.CONSUMER_COURSES_EVENTS);
    }

    @ParameterizedTest
    @MethodSource("ar.edu.utn.frc.tup.p4.support.TestOrganizations#directions")
    @DisplayName("a crossed event has no effects and does not prevent the corrected delivery")
    void eventOfAnotherOrganizationAffectsNothing(UUID owner, UUID foreign) {
        AuctionEntity owned = open(COHORT_Z, owner);
        UUID eventId = UUID.randomUUID();

        assertThatThrownBy(() -> coursesEvents.handle(archive(eventId, COHORT_Z, foreign)))
                .isInstanceOf(MalformedEventException.class);

        assertThat(statusOf(owned)).isEqualTo(AuctionStatus.OPEN);
        assertThat(rowsOf(eventId)).isEmpty();

        coursesEvents.handle(archive(eventId, COHORT_Z, owner));
        assertThat(statusOf(owned)).isEqualTo(AuctionStatus.CANCELLED);
        assertThat(rowsOf(eventId)).singleElement()
                .satisfies(row -> assertThat(row.getOrganizationId()).isEqualTo(owner));
    }

    @ParameterizedTest
    @MethodSource("ar.edu.utn.frc.tup.p4.support.TestOrganizations#directions")
    @DisplayName("an event without organization_id is rejected even when its course row is known")
    void eventWithoutOrganizationIsRejectedForKnownRows(UUID owner, UUID foreign) {
        AuctionEntity owned = open(COHORT_Y, owner);
        UUID eventId = UUID.randomUUID();

        assertThatThrownBy(() -> coursesEvents.handle(archive(eventId, COHORT_Y, null)))
                .isInstanceOf(MissingOrganizationEventException.class);

        assertThat(statusOf(owned)).isEqualTo(AuctionStatus.OPEN);
        assertThat(rowsOf(eventId)).isEmpty();
    }

    @Test
    @DisplayName("the same id is independent per organization and consumer on the real dedupe service")
    void sameEventIdIsIndependentPerConsumerAndOrganization() {
        UUID eventId = UUID.randomUUID();
        eventIds.add(eventId);
        TransactionTemplate transaction = new TransactionTemplate(transactions);
        for (UUID organization : List.of(ORG_A, ORG_B)) {
            for (String consumer : List.of(ProcessedEventService.CONSUMER_COURSES_EVENTS,
                    ProcessedEventService.CONSUMER_ACCOUNTING_EVENTS)) {
                assertThat(transaction.<Boolean>execute(status -> deduplication.markProcessed(organization, consumer, eventId,
                        TYPE))).isTrue();
                assertThat(transaction.<Boolean>execute(status -> deduplication.markProcessed(organization, consumer, eventId,
                        TYPE))).isFalse();
            }
        }
        assertThat(rowsOf(eventId)).hasSize(4);
    }

    @Test
    @DisplayName("an event organization that differs from a course row is rejected without effects")
    void crossedOrganizationEventIsRejected() {
        AuctionEntity ofA = open(COHORT_X, ORG_A);
        AuctionEntity ofB = open(COHORT_X, ORG_B);
        UUID eventId = UUID.randomUUID();

        assertThatThrownBy(() -> coursesEvents.handle(archive(eventId, COHORT_X, ORG_A)))
                .isInstanceOf(MalformedEventException.class);

        assertThat(statusOf(ofA)).isEqualTo(AuctionStatus.OPEN);
        assertThat(statusOf(ofB)).isEqualTo(AuctionStatus.OPEN);
        assertThat(rowsOf(eventId)).isEmpty();
    }

    @Test
    @DisplayName("an event without organization_id is retried when Market has no matching rows")
    void eventWithoutOrganizationAndRowsIsRejected() {
        UUID eventId = UUID.randomUUID();

        assertThatThrownBy(() -> coursesEvents.handle(archive(eventId, COHORT_Z, null)))
                .isInstanceOf(MissingOrganizationEventException.class);

        assertThat(rowsOf(eventId)).isEmpty();
    }
}
