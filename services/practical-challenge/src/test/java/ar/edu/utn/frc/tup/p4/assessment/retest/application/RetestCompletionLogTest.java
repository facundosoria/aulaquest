package ar.edu.utn.frc.tup.p4.assessment.retest.application;

import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestGradingKind;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestItem;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestItemStatus;
import ar.edu.utn.frc.tup.p4.assessment.retest.infrastructure.RetestRepository;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * The log line that follows a retest run to its end: it names the batch, the item, the attempt and the
 * organization, and it stays silent for a run that is not a retest.
 */
class RetestCompletionLogTest {

    private static final UUID ORGANIZATION = UUID.fromString("00000000-0000-4000-8000-0000000000a1");

    private final RetestRepository retests = mock(RetestRepository.class);
    private final RetestCompletionLog listener = new RetestCompletionLog(retests);

    @Test
    void aClosedRetestRunIsLoggedWithItsItemBatchAttemptAndOrganization() {
        UUID regrade = UUID.randomUUID();
        RetestItem item = new RetestItem(UUID.randomUUID(), UUID.randomUUID(), ORGANIZATION, "attempt-a",
                RetestGradingKind.ENGINE, RetestItemStatus.DISPATCHED, null, BigDecimal.TEN, 1, regrade, null,
                null, null, false);
        when(retests.findItemByRegrade(regrade)).thenReturn(Optional.of(item));

        var messages = capture(() -> listener.completed(regrade));

        assertThat(messages).anySatisfy(message -> assertThat(message).contains(regrade.toString(),
                item.itemId().toString(), item.batchId().toString(), "attempt-a", ORGANIZATION.toString()));
    }

    @Test
    void aRunThatIsNotARetestLogsNothing() {
        UUID regrade = UUID.randomUUID();
        when(retests.findItemByRegrade(regrade)).thenReturn(Optional.empty());

        assertThat(capture(() -> listener.completed(regrade))).isEmpty();
    }

    private static java.util.List<String> capture(Runnable call) {
        ch.qos.logback.classic.Logger logger =
                (ch.qos.logback.classic.Logger) org.slf4j.LoggerFactory.getLogger(RetestCompletionLog.class);
        ch.qos.logback.core.read.ListAppender<ch.qos.logback.classic.spi.ILoggingEvent> appender =
                new ch.qos.logback.core.read.ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            call.run();
        } finally {
            logger.detachAppender(appender);
        }
        return appender.list.stream().map(ch.qos.logback.classic.spi.ILoggingEvent::getFormattedMessage).toList();
    }
}
