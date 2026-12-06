package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.entities.AuctionBidEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionItemSnapshot;
import ar.edu.utn.frc.tup.p4.entities.AuctionSettlementStepEntity;
import ar.edu.utn.frc.tup.p4.models.AuctionBidCandidate;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionBidStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionMode;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionSettlementStepRepository;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import ar.edu.utn.frc.tup.p4.services.AuctionSettlementLedger;
import ar.edu.utn.frc.tup.p4.services.AuctionWinnerEvaluationService;
import ar.edu.utn.frc.tup.p4.services.AuctionWinnerResolver;
import ar.edu.utn.frc.tup.p4.services.impl.AuctionWinnerEvaluationWriter;
import ar.edu.utn.frc.tup.p4.support.TestUsers;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Real winner and ledger boundaries in both organization directions, on V20. */
@SpringBootTest
@Transactional
@Testcontainers(disabledWithoutDocker = true)
class AuctionSettlementOrganizationIsolationPostgresTest {

    @Container
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    @Autowired private AuctionRepository auctions;
    @Autowired private AuctionBidRepository bids;
    @Autowired private AuctionWinnerEvaluationWriter writer;
    @Autowired private AuctionWinnerResolver resolver;
    @Autowired private AuctionSettlementLedger ledger;
    @Autowired private AuctionSettlementStepRepository steps;
    @Autowired private AuctionWinnerEvaluationService sweep;
    @Autowired private OutboxEventRepository outbox;

    @DynamicPropertySource
    static void postgres(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.datasource.driver-class-name", () -> "org.postgresql.Driver");
        registry.add("spring.flyway.enabled", () -> "true");
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        registry.add("spring.jpa.defer-datasource-initialization", () -> "false");
    }

    @ParameterizedTest
    @MethodSource("ar.edu.utn.frc.tup.p4.support.TestOrganizations#directions")
    void foreignWriterSkipsLikeMissingWithoutEffects(UUID owner, UUID foreign) {
        AuctionEntity auction = awaiting(owner);
        bid(auction, "winner", 20);
        long messages = outbox.count();

        assertThat(writer.evaluate(foreign, auction.getId(), auction.getVersion()))
                .isEqualTo(AuctionWinnerEvaluationWriter.Outcome.SKIPPED);
        assertThat(writer.evaluate(foreign, UUID.randomUUID(), 0))
                .isEqualTo(AuctionWinnerEvaluationWriter.Outcome.SKIPPED);

        assertThat(auction.getWinnerBidId()).isNull();
        assertThat(resolver.find(owner, auction.getId())).isEmpty();
        assertThat(ledger.findUnresolved(owner, auction.getId())).isEmpty();
        assertThat(outbox.count()).isEqualTo(messages);
    }

    @ParameterizedTest
    @MethodSource("ar.edu.utn.frc.tup.p4.support.TestOrganizations#directions")
    void foreignCandidatesCannotCreateAResolution(UUID owner, UUID foreign) {
        AuctionEntity auction = awaiting(owner);
        AuctionBidEntity candidate = bid(auction, "winner", 20);

        assertThatThrownBy(() -> resolver.resolve(foreign, auction.getId(),
                List.of(new AuctionBidCandidate(candidate.getId(), candidate.getAmount()))))
                .isInstanceOf(IllegalArgumentException.class);

        assertThat(resolver.find(owner, auction.getId())).isEmpty();
        assertThat(steps.count()).isZero();
    }

    @ParameterizedTest
    @MethodSource("ar.edu.utn.frc.tup.p4.support.TestOrganizations#directions")
    void resolutionAndStepsCannotBeReadOrChangedFromAnotherOrganization(UUID owner, UUID foreign) {
        AuctionEntity auction = awaiting(owner);
        bid(auction, "winner", 20);
        writer.evaluate(owner, auction.getId(), auction.getVersion());
        AuctionSettlementStepEntity step = ledger.findUnresolved(owner, auction.getId()).getFirst();

        assertThat(resolver.find(foreign, auction.getId())).isEmpty();
        assertThat(ledger.findUnresolved(foreign, auction.getId())).isEmpty();
        assertThat(ledger.allResolved(foreign, auction.getId())).isFalse();
        assertThatThrownBy(() -> ledger.registerSettlement(foreign, auction.getId(), List.of()))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> ledger.recordAttempt(foreign, step.getId(), UUID.randomUUID(), null))
                .isInstanceOf(NoSuchElementException.class);
        assertThatThrownBy(() -> ledger.markFailed(foreign, step.getId(), "foreign", null, null))
                .isInstanceOf(NoSuchElementException.class);
        assertThatThrownBy(() -> ledger.markConfirmed(foreign, step.getId(), UUID.randomUUID()))
                .isInstanceOf(NoSuchElementException.class);
        assertThat(step.getAttempts()).isZero();
        assertThat(step.getLastError()).isNull();
        assertThat(resolver.find(owner, auction.getId())).isPresent();
    }

    @ParameterizedTest
    @MethodSource("ar.edu.utn.frc.tup.p4.support.TestOrganizations#directions")
    void sweepUsesEachRowOrganizationOnTheSameCourseWithoutOutbox(UUID owner, UUID other) {
        AuctionEntity first = awaiting(owner);
        AuctionEntity second = awaiting(other);
        AuctionBidEntity firstWinner = bid(first, "winner", 20);
        bid(first, "loser", 10);
        AuctionBidEntity secondWinner = bid(second, "winner", 90);
        bid(second, "loser", 30);
        long messages = outbox.count();

        sweep.evaluateWinners();

        assertThat(resolver.find(owner, first.getId())).get().satisfies(resolution -> {
            assertThat(resolution.getOrganizationId()).isEqualTo(owner);
            assertThat(resolution.getWinningBidId()).isEqualTo(firstWinner.getId());
            assertThat(resolution.getCandidateBidIds()).containsExactly(firstWinner.getId());
        });
        assertThat(resolver.find(other, second.getId())).get().satisfies(resolution -> {
            assertThat(resolution.getOrganizationId()).isEqualTo(other);
            assertThat(resolution.getWinningBidId()).isEqualTo(secondWinner.getId());
        });
        assertThat(ledger.findUnresolved(owner, first.getId())).hasSize(3)
                .allMatch(step -> owner.equals(step.getOrganizationId()));
        assertThat(ledger.findUnresolved(other, second.getId())).hasSize(3)
                .allMatch(step -> other.equals(step.getOrganizationId()));
        assertThat(ledger.findUnresolved(other, first.getId())).isEmpty();
        assertThat(outbox.count()).isEqualTo(messages);
    }

    private AuctionEntity awaiting(UUID organizationId) {
        AuctionEntity auction = new AuctionEntity();
        auction.setOrganizationId(organizationId);
        auction.setCourseId("same-settlement-course");
        auction.setCreatedBy(TestUsers.id("settlement-professor"));
        auction.setMode(AuctionMode.VISIBLE);
        auction.setItemSnapshot(AuctionItemSnapshot.builder().templateId("settlement-shield")
                .itemType(ItemType.SHIELD).itemName("Escudo").charges(3)
                .applicableChallenges(ChallengeApplicability.ALL).usableInExams(true).build());
        auction.setStatus(AuctionStatus.OPEN);
        auction.setStartsAt(LocalDateTime.now().minusHours(2));
        auction.setEndsAt(LocalDateTime.now().minusHours(1));
        auction.closeForWinnerEvaluation(LocalDateTime.now().minusMinutes(30));
        return auctions.saveAndFlush(auction);
    }

    private AuctionBidEntity bid(AuctionEntity auction, String student, int amount) {
        AuctionBidEntity bid = AuctionBidEntity.place(auction, TestUsers.id(student), BigDecimal.valueOf(amount));
        bid.setStatus(AuctionBidStatus.ACTIVE);
        bid.setHoldId(UUID.randomUUID().toString());
        return bids.saveAndFlush(bid);
    }
}
