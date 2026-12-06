package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.dtos.auction.AuctionDetailDto;
import ar.edu.utn.frc.tup.p4.entities.AuctionBidEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionItemSnapshot;
import ar.edu.utn.frc.tup.p4.entities.AuctionSettlementStepEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionWinnerResolutionEntity;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionMode;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionResultState;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionResultStepStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementStepType;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.UserRole;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionSettlementStepRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionWinnerResolutionRepository;
import ar.edu.utn.frc.tup.p4.services.CourseMarketAvailabilityService;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.services.CourseMembershipService;
import ar.edu.utn.frc.tup.p4.services.impl.AuctionQueryService;
import ar.edu.utn.frc.tup.p4.services.impl.AuctionResultReader;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;

/**
 * Verifies that a result reads one PostgreSQL snapshot even when a callback
 * commits between reading the auction and reading its settlement (Task-11468).
 */
@SpringBootTest
@Testcontainers(disabledWithoutDocker = true)
class AuctionResultSnapshotPostgresTest {

    /** Database with the production Flyway constraints. */
    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    @MockitoBean private CourseMembershipService memberships;
    @MockitoBean private CourseMarketAvailabilityService market;
    @MockitoSpyBean private AuctionResultReader reader;
    @Autowired private AuctionQueryService queries;
    @Autowired private AuctionRepository auctions;
    @Autowired private AuctionBidRepository bids;
    @Autowired private AuctionWinnerResolutionRepository resolutions;
    @Autowired private AuctionSettlementStepRepository steps;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private PlatformTransactionManager transactions;

    /**
     * Uses PostgreSQL and the production migrations instead of Hibernate DDL.
     * @param registry test configuration
     */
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

    @Test
    @DisplayName("a concurrent final release cannot mix old auction state with new settlement steps")
    void concurrentCallback_should_notMixSnapshots() throws Exception {
        AuctionEntity auction = seed();
        AtomicBoolean callbackPending = new AtomicBoolean(true);
        doAnswer(invocation -> {
            if (callbackPending.compareAndSet(true, false)) {
                CompletableFuture.runAsync(() -> new TransactionTemplate(transactions).executeWithoutResult(tx -> {
                    jdbc.update("update auction_settlement_steps set status = 'CONFIRMED', confirmed_at = ?, "
                            + "answer_event_id = ?, attempts = 1 where auction_id = ?",
                            LocalDateTime.now(), UUID.randomUUID(), auction.getId());
                    jdbc.update("update auctions set status = 'CLOSED' where id = ?", auction.getId());
                })).get(30, TimeUnit.SECONDS);
            }
            return invocation.callRealMethod();
        }).when(reader).read(any(), anyBoolean(), anyString());

        AuctionDetailDto during = queries.getById(TestOrganizations.ORG_A, auction.getCourseId(), auction.getId(),
                "admin", Set.of(UserRole.ADMIN));
        AuctionDetailDto after = queries.getById(TestOrganizations.ORG_A, auction.getCourseId(), auction.getId(),
                "admin", Set.of(UserRole.ADMIN));

        assertThat(during.getStatus()).isEqualTo(AuctionStatus.RELEASING_LOSERS);
        assertThat(during.getResult().getState()).isEqualTo(AuctionResultState.CLOSING);
        assertThat(during.getResult().getSteps()).extracting(step -> step.getStatus())
                .containsExactly(AuctionResultStepStatus.PENDING);
        assertThat(after.getStatus()).isEqualTo(AuctionStatus.CLOSED);
        assertThat(after.getResult().getState()).isEqualTo(AuctionResultState.COMPLETE);
        assertThat(after.getResult().getSteps()).extracting(step -> step.getStatus())
                .containsExactly(AuctionResultStepStatus.CONFIRMED);
    }

    /**
     * Stores a resolved auction whose final loser release is still pending.
     * @return persisted auction
     */
    private AuctionEntity seed() {
        LocalDateTime now = LocalDateTime.parse("2026-10-23T12:00:00");
        AuctionEntity auction = new AuctionEntity();
        auction.setOrganizationId(TestOrganizations.ORG_A);
        auction.setCourseId("T11468_SNAPSHOT");
        auction.setCreatedBy("prof");
        auction.setStatus(AuctionStatus.DRAFT);
        auction.setMode(AuctionMode.BLIND);
        auction.setDurationMinutes(120);
        auction.setBaseAmount(BigDecimal.TEN);
        auction.setMinIncrement(BigDecimal.ONE);
        auction.setStartsAt(now.minusHours(3));
        auction.setEndsAt(now.minusHours(1));
        auction.setItemSnapshot(AuctionItemSnapshot.builder().templateId("shield").itemType(ItemType.SHIELD)
                .itemName("Shield").charges(2)
                .applicableChallenges(ChallengeApplicability.ALL).usableInExams(true).build());
        auction.transitionTo(AuctionStatus.OPEN);
        auction.setStatus(AuctionStatus.RELEASING_LOSERS);
        auction = auctions.saveAndFlush(auction);
        AuctionBidEntity winner = bids.saveAndFlush(AuctionBidEntity.place(auction, "winner", BigDecimal.TEN));
        AuctionBidEntity loser = bids.saveAndFlush(AuctionBidEntity.place(auction, "loser", BigDecimal.ONE));
        resolutions.saveAndFlush(AuctionWinnerResolutionEntity.direct(TestOrganizations.ORG_A, auction.getId(),
                winner.getId(), BigDecimal.TEN, now));
        steps.saveAndFlush(AuctionSettlementStepEntity.pending(TestOrganizations.ORG_A, auction.getId(),
                AuctionSettlementStepType.LOSER_RELEASE, loser.getId(), "hold-loser", now));
        return auction;
    }
}
