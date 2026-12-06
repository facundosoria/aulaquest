package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionItemSnapshot;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionMode;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.AuctionRepository;
import ar.edu.utn.frc.tup.p4.services.AuctionClosureService;
import ar.edu.utn.frc.tup.p4.services.impl.AuctionClosureWriter;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Fairness of the closing sweep (Task-8417 review): a full batch of auctions
 * that keep failing never starves a later expired auction, and the failing
 * ones are still retried on later ticks.
 */
@SpringBootTest
@TestPropertySource(properties = "market.auctions.closure.batch-size=2")
@DisplayName("Closing sweep fairness with persistently failing auctions (Task-8417)")
class AuctionClosureFairnessAcceptanceTest {

    private static final String COURSE_ID = "T8417_FAIRNESS";
    private static final LocalDateTime END = LocalDateTime.of(2026, 10, 21, 12, 0);

    @MockitoBean private Clock clock;
    @MockitoSpyBean private AuctionClosureWriter writer;

    @Autowired private AuctionClosureService closure;
    @Autowired private AuctionRepository auctions;

    @BeforeEach
    void setUp() {
        when(clock.instant()).thenReturn(END.plusHours(1).toInstant(ZoneOffset.UTC));
        when(clock.getZone()).thenReturn(ZoneOffset.UTC);
    }

    @AfterEach
    void cleanUp() {
        auctions.deleteAll(auctions.findAll().stream()
                .filter(auction -> COURSE_ID.equals(auction.getCourseId())).toList());
    }

    @Test
    void healthyAuction_should_close_within_twoTicks_behindAFullBatchOfFailures_and_failuresAreRetried() {
        UUID failingA = expired(END.minusMinutes(2)).getId();
        UUID failingB = expired(END.minusMinutes(1)).getId();
        UUID healthy = expired(END).getId();
        doThrow(new IllegalStateException("poisoned")).when(writer).close(eq(failingA), anyLong());
        doThrow(new IllegalStateException("poisoned")).when(writer).close(eq(failingB), anyLong());

        closure.closeExpiredAuctions();
        closure.closeExpiredAuctions();

        assertThat(auctions.findById(healthy).orElseThrow().getStatus()).isEqualTo(AuctionStatus.MARKED_DESERTED);

        closure.closeExpiredAuctions();

        verify(writer, times(2)).close(eq(failingA), anyLong());
        verify(writer, times(2)).close(eq(failingB), anyLong());
        assertThat(auctions.findById(failingA).orElseThrow().getStatus()).isEqualTo(AuctionStatus.OPEN);
        assertThat(auctions.findById(failingB).orElseThrow().getStatus()).isEqualTo(AuctionStatus.OPEN);
    }

    @Test
    void recoveredAuction_should_close_within_aBoundedNumberOfTicks_while_fullBatchesKeepArriving() {
        LocalDateTime now = END.plusHours(1);
        UUID recovering = expired(END.minusMinutes(1)).getId();
        expired(END);
        doThrow(new IllegalStateException("transient")).doCallRealMethod()
                .when(writer).close(eq(recovering), anyLong());

        // A fresh pass closes it on the 4th tick; the 2 extra ticks absorb a pass left in memory by
        // another scenario of this shared context, which ends within them under the same bound rule.
        for (int tick = 0; tick < 6; tick++) {
            now = now.plusMinutes(1);
            when(clock.instant()).thenReturn(now.toInstant(ZoneOffset.UTC));
            expired(now.minusSeconds(2));
            expired(now.minusSeconds(1));
            closure.closeExpiredAuctions();
        }

        assertThat(auctions.findById(recovering).orElseThrow().getStatus())
                .isEqualTo(AuctionStatus.MARKED_DESERTED);
        verify(writer, times(2)).close(eq(recovering), anyLong());
    }

    private AuctionEntity expired(LocalDateTime endsAt) {
        AuctionEntity auction = new AuctionEntity();
        auction.setCourseId(COURSE_ID);
        auction.setOrganizationId(TestOrganizations.ORG_A);
        auction.setCreatedBy("prof-1");
        auction.setStatus(AuctionStatus.DRAFT);
        auction.setMode(AuctionMode.VISIBLE);
        auction.setItemSnapshot(AuctionItemSnapshot.builder().templateId("t8417-fair")
                .itemType(ItemType.SHIELD).itemName("Professor shield").charges(3)
                .applicableChallenges(ChallengeApplicability.ALL).usableInExams(true).build());
        auction.transitionTo(AuctionStatus.OPEN);
        auction.setStartsAt(endsAt.minusMinutes(60));
        auction.setEndsAt(endsAt);
        return auctions.saveAndFlush(auction);
    }
}
