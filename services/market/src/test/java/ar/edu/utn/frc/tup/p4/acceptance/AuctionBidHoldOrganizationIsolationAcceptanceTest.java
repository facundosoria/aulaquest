package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.clients.impl.LoopbackDispatcher;
import ar.edu.utn.frc.tup.p4.dtos.auction.AuctionBidRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.HoldEventDto;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.entities.AuctionBidEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionItemSnapshot;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.exceptions.MalformedEventException;
import ar.edu.utn.frc.tup.p4.listeners.AccountingHoldEventHandler;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionBidAttemptStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionBidStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionMode;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidAttemptRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidRevisionRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionRepository;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import ar.edu.utn.frc.tup.p4.repositories.ProcessedEventRepository;
import ar.edu.utn.frc.tup.p4.services.AuctionBidService;
import ar.edu.utn.frc.tup.p4.services.PurchaseValidationService;
import ar.edu.utn.frc.tup.p4.support.TestUsers;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Real outbox, consumer, dedupe and bid-state boundaries, in both ownership directions. */
// PostgreSQL mode: the hold release observation resolves its conflict with ON CONFLICT DO NOTHING.
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:bid_hold_org_isolation;MODE=PostgreSQL;DB_CLOSE_DELAY=-1")
@Transactional
class AuctionBidHoldOrganizationIsolationAcceptanceTest {

    private static final String COURSE = "organization-bid-holds";
    private static final String STUDENT = TestUsers.id("student-org-hold");
    private static final ObjectMapper JSON = new ObjectMapper();

    @MockitoBean private LoopbackDispatcher loopbacks;
    @MockitoBean private PurchaseValidationService validation;
    @Autowired private AuctionBidService service;
    @Autowired private AccountingHoldEventHandler events;
    @Autowired private AuctionRepository auctions;
    @Autowired private AuctionBidRepository bids;
    @Autowired private AuctionBidAttemptRepository attempts;
    @Autowired private AuctionBidRevisionRepository revisions;
    @Autowired private OutboxEventRepository outbox;
    @Autowired private ProcessedEventRepository processed;
    @Autowired private Clock clock;

    @ParameterizedTest
    @MethodSource("ar.edu.utn.frc.tup.p4.support.TestOrganizations#directions")
    void holdsAndRevisionsKeepTheirOrganizationAndCrossedEventsDoNotClaimDedupe(UUID owner, UUID foreign)
            throws Exception {
        AuctionEntity auction = open(owner);
        service.register(owner, COURSE, auction.getId(), STUDENT, request("110", "first"));
        AuctionBidEntity bid = bids.findLatestBid(owner, auction.getId(), STUDENT)
                .orElseThrow();
        OutboxEventEntity create = command(bid, "HOLD_CREATE_REQUESTED");
        assertOrganization(create, owner);
        long before = processed.count();
        EventEnvelope<HoldEventDto> created = event("HOLD_CREATED", create.getId().toString(), "hold-org", null);

        assertThatThrownBy(() -> events.handle(created.withOrganization(foreign)))
                .isInstanceOf(MalformedEventException.class);
        assertThat(processed.count()).isEqualTo(before);
        assertThat(bid.getStatus()).isEqualTo(AuctionBidStatus.HOLD_REQUESTED);
        assertThat(revisions.countByOrganizationIdAndBidId(owner, bid.getId())).isZero();
        events.handle(created.withOrganization(owner));
        events.handle(created.withOrganization(owner));
        assertThat(bid.getStatus()).isEqualTo(AuctionBidStatus.ACTIVE);
        assertThat(attempts.findByOrganizationIdAndAuctionIdAndStudentIdAndStatus(owner, auction.getId(), STUDENT,
                AuctionBidAttemptStatus.PENDING)).isEmpty();
        assertThat(revisions.countByOrganizationIdAndBidId(owner, bid.getId())).isEqualTo(1);

        service.register(owner, COURSE, auction.getId(), STUDENT, request("130", "increase"));
        OutboxEventEntity increase = command(bid, "HOLD_INCREASE_REQUESTED");
        assertOrganization(increase, owner);
        before = processed.count();
        EventEnvelope<HoldEventDto> increased = event("HOLD_INCREASED", increase.getId().toString(), "hold-org",
                new BigDecimal("130"));
        assertThatThrownBy(() -> events.handle(increased.withOrganization(foreign)))
                .isInstanceOf(MalformedEventException.class);
        assertThat(processed.count()).isEqualTo(before);
        assertThat(bid.getAmount()).isEqualByComparingTo("110");
        events.handle(increased.withOrganization(owner));
        events.handle(increased.withOrganization(owner));
        assertThat(bid.getAmount()).isEqualByComparingTo("130");
        assertThat(revisions.findByOrganizationIdAndBidIdOrderByRevisionSequenceAsc(owner, bid.getId())).hasSize(2)
                .allMatch(row -> owner.equals(row.getOrganizationId()));
        assertThat(revisions.findByOrganizationIdAndBidIdOrderByRevisionSequenceAsc(foreign, bid.getId())).isEmpty();

        before = processed.count();
        EventEnvelope<HoldEventDto> released = event("HOLD_RELEASED", null, "hold-org", null);
        assertThatThrownBy(() -> events.handle(released.withOrganization(foreign)))
                .isInstanceOf(MalformedEventException.class);
        assertThat(processed.count()).isEqualTo(before);
        assertThat(bid.getStatus()).isEqualTo(AuctionBidStatus.ACTIVE);
        events.handle(released.withOrganization(owner));
        assertThat(bid.getStatus()).isEqualTo(AuctionBidStatus.RELEASED);
    }

    private OutboxEventEntity command(AuctionBidEntity bid, String type) {
        return outbox.findAll().stream().filter(row -> "AUCTION_BID".equals(row.getAggregateType())
                && bid.getId().equals(row.getAggregateId()) && type.equals(row.getEventType())).findFirst().orElseThrow();
    }

    private static void assertOrganization(OutboxEventEntity command, UUID organizationId) throws Exception {
        assertThat(command.getOrganizationId()).isEqualTo(organizationId);
        assertThat(JSON.readTree(command.getPayload()).path("organization_id").asText())
                .isEqualTo(organizationId.toString());
    }

    private static EventEnvelope<HoldEventDto> event(String type, String correlation, String hold, BigDecimal amount) {
        return EventEnvelope.of(type, "accounting-service", new HoldEventDto(correlation, hold,
                Instant.now().plusSeconds(3600), null, null, amount));
    }

    private AuctionEntity open(UUID organizationId) {
        AuctionEntity auction = new AuctionEntity();
        auction.setOrganizationId(organizationId);
        auction.setCourseId(COURSE);
        auction.setCreatedBy(TestUsers.id("prof-org-holds"));
        auction.setMode(AuctionMode.VISIBLE);
        auction.setStatus(AuctionStatus.OPEN);
        auction.setBaseAmount(new BigDecimal("100"));
        auction.setMinIncrement(BigDecimal.TEN);
        auction.setFinalPhaseMinutes(5);
        auction.setStartsAt(LocalDateTime.now(clock).minusMinutes(1));
        auction.setEndsAt(LocalDateTime.now(clock).plusHours(1));
        auction.setItemSnapshot(AuctionItemSnapshot.builder().templateId("hold-shield").itemType(ItemType.SHIELD)
                .itemName("Escudo").charges(3).applicableChallenges(ChallengeApplicability.ALL).usableInExams(true).build());
        return auctions.saveAndFlush(auction);
    }

    private static AuctionBidRequestDto request(String amount, String key) {
        return new AuctionBidRequestDto(new BigDecimal(amount), key);
    }
}
