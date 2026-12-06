package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.AuctionSettlementStepEntity;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementStepType;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.slf4j.event.Level;

import java.time.LocalDateTime;
import java.util.UUID;

import static ar.edu.utn.frc.tup.p4.support.TestOrganizations.ORG_A;
import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("Auction settlement structured log")
class AuctionSettlementLogTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 10, 23, 12, 0);

    private final Logger logger = (Logger) LoggerFactory.getLogger(AuctionSettlementLogTest.class);
    private final ListAppender<ILoggingEvent> appender = new ListAppender<>();

    @BeforeEach
    void attach() {
        appender.start();
        logger.addAppender(appender);
        logger.setLevel(ch.qos.logback.classic.Level.INFO);
    }

    @AfterEach
    void detach() {
        logger.detachAppender(appender);
    }

    @Test
    void step_should_logEveryKeyOfTheStep_andExposeThemInTheMdc() {
        UUID auctionId = UUID.randomUUID();
        UUID command = UUID.randomUUID();
        AuctionSettlementStepEntity step = AuctionSettlementStepEntity.pending(ORG_A, auctionId,
                AuctionSettlementStepType.LEDGER_CONFIRM, 7L, "hld-1", NOW.minusSeconds(90));
        step.recordAttempt(command, null, NOW);

        AuctionSettlementLog.step(logger, Level.WARN, "settlement.step.failed", step, "HOLD_EXPIRED");

        ILoggingEvent event = appender.list.get(0);
        assertThat(event.getLevel()).isEqualTo(ch.qos.logback.classic.Level.WARN);
        assertThat(event.getFormattedMessage()).isEqualTo("settlement.step.failed auction_id=" + auctionId
                + " step=LEDGER_CONFIRM state=IN_FLIGHT attempt=1 latency_ms=90000 correlation_id=" + command
                + " detail=HOLD_EXPIRED");
        assertThat(event.getMDCPropertyMap()).containsEntry("auction_id", auctionId.toString())
                .containsEntry("step", "LEDGER_CONFIRM").containsEntry("state", "IN_FLIGHT").containsEntry("attempt", "1")
                .containsEntry("latency_ms", "90000").containsEntry("correlation_id", command.toString());
    }

    @Test
    void step_should_leaveTheMdcClean_afterLogging() {
        AuctionSettlementStepEntity step = AuctionSettlementStepEntity.pending(ORG_A, UUID.randomUUID(),
                AuctionSettlementStepType.ITEM_CREDIT, 7L, null, NOW);

        AuctionSettlementLog.step(logger, Level.INFO, "settlement.step.created", step, null);

        assertThat(org.slf4j.MDC.getCopyOfContextMap()).isNullOrEmpty();
        assertThat(appender.list.get(0).getFormattedMessage()).doesNotContain("detail=")
                .contains("correlation_id=none");
    }

    @Test
    void step_should_restoreAnExistingCorrelationContext() {
        org.slf4j.MDC.put("auction_id", "outer-auction");
        org.slf4j.MDC.put("correlation_id", "incoming-request");
        try {
            AuctionSettlementStepEntity step = AuctionSettlementStepEntity.pending(ORG_A, UUID.randomUUID(),
                    AuctionSettlementStepType.ITEM_CREDIT, 7L, null, NOW);

            AuctionSettlementLog.step(logger, Level.INFO, "settlement.step.created", step, null);

            assertThat(org.slf4j.MDC.get("auction_id")).isEqualTo("outer-auction");
            assertThat(org.slf4j.MDC.get("correlation_id")).isEqualTo("incoming-request");
        } finally {
            org.slf4j.MDC.clear();
        }
    }

    @Test
    void code_should_discardUntrustedTextWithoutAReasonCode() {
        assertThat(AuctionSettlementLog.code("amount 50.00 for usr-secret\nforged=true"))
                .isEqualTo("none");
    }

    @Test
    void code_should_keepOnlyTheReasonCode_dropTheFreeText() {
        assertThat(AuctionSettlementLog.code("HOLD_EXPIRED: hold of 50.00 coins for usr-1 expired"))
                .isEqualTo("HOLD_EXPIRED");
        assertThat(AuctionSettlementLog.code("ITEM_CREDIT_FAILED")).isEqualTo("ITEM_CREDIT_FAILED");
        assertThat(AuctionSettlementLog.code(null)).isEqualTo("none");
        assertThat(AuctionSettlementLog.code("  ")).isEqualTo("none");
    }

    @Test
    void auction_should_logWithoutStepKeys() {
        UUID auctionId = UUID.randomUUID();

        AuctionSettlementLog.auction(logger, Level.INFO, "settlement.closed", auctionId, null, 2500L);

        assertThat(appender.list.get(0).getFormattedMessage())
                .isEqualTo("settlement.closed auction_id=" + auctionId + " latency_ms=2500");
    }
}
