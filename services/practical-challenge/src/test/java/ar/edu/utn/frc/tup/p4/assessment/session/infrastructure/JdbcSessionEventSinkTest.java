package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionEventSink;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.mock.InMemorySessionEventSink;
import ar.edu.utn.frc.tup.p4.assessment.store.JdbcServerEventAppender;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import tools.jackson.databind.node.ObjectNode;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class JdbcSessionEventSinkTest {

    private static final UUID SESSION = UUID.fromString("d9428888-122b-4a3b-8b5a-55b1e3f6a102");
    private static final Instant NOW = Instant.parse("2026-10-07T12:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

    private JdbcServerEventAppender appender;
    private PlatformTransactionManager transactions;
    private JdbcSessionEventSink sink;

    @Configuration
    @Import({JdbcSessionEventSink.class, InMemorySessionEventSink.class})
    static class Sinks {

        @Bean
        JdbcServerEventAppender appender() {
            return mock(JdbcServerEventAppender.class);
        }

        @Bean
        PlatformTransactionManager transactionManager() {
            return mock(PlatformTransactionManager.class);
        }

        @Bean
        Clock clock() {
            return CLOCK;
        }
    }

    private final ApplicationContextRunner runner = new ApplicationContextRunner().withUserConfiguration(Sinks.class);

    @BeforeEach
    void setUp() {
        appender = mock(JdbcServerEventAppender.class);
        transactions = mock(PlatformTransactionManager.class);
        when(transactions.getTransaction(any())).thenReturn(mock(TransactionStatus.class));
        sink = new JdbcSessionEventSink(appender, transactions, CLOCK);
    }

    @Test
    void appendsTheEventToTheServerStreamWithTheSessionApiSource() {
        when(appender.lockSession(SESSION)).thenReturn(true);

        sink.append(SESSION, "SESSION_REVOKED", Map.of("reason", "LOGOUT", "actorId", "student-1"));

        verify(appender).append(eq(SESSION), eq("SESSION_REVOKED"), eq("SESSION_API"),
                argThat(payload -> "LOGOUT".equals(payload.get("reason").asString())
                        && "student-1".equals(payload.get("actorId").asString())), eq(NOW));
    }

    @Test
    void eachAppendRunsInANewTransactionBecauseItFollowsACommit() {
        when(appender.lockSession(SESSION)).thenReturn(true);

        sink.append(SESSION, "SESSION_STARTED", Map.of());

        verify(transactions).getTransaction(argThat(definition ->
                definition.getPropagationBehavior() == TransactionDefinition.PROPAGATION_REQUIRES_NEW));
    }

    @Test
    void anEventOfAnUnknownSessionIsRefusedAndNotAppended() {
        when(appender.lockSession(SESSION)).thenReturn(false);

        assertThatThrownBy(() -> sink.append(SESSION, "SESSION_STARTED", Map.of()))
                .isInstanceOf(IllegalStateException.class);
        verify(appender, never()).append(any(), any(), any(), any(), any());
    }

    @Test
    void itIsDurableBecauseEveryEventIsCommittedToTheStore() {
        assertThat(sink.isDurable()).isTrue();
    }

    @Test
    void thePayloadKeepsBooleansAndNumbersAndWritesTheRestAsText() {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("deviceChanged", true);
        payload.put("count", 3);
        payload.put("previousSessionId", SESSION);
        payload.put("at", NOW);
        payload.put("absent", null);

        ObjectNode json = JdbcSessionEventSink.toPayload(payload);

        assertThat(json.get("deviceChanged").asBoolean()).isTrue();
        assertThat(json.get("count").asLong()).isEqualTo(3L);
        assertThat(json.get("previousSessionId").asString()).isEqualTo(SESSION.toString());
        assertThat(json.get("at").asString()).isEqualTo("2026-10-07T12:00:00Z");
        assertThat(json.has("absent")).isFalse();
    }

    @Test
    void theRealRecordIsUsedWhenTheMocksAreOff() {
        runner.run(context -> assertThat(context.getBean(SessionEventSink.class))
                .isInstanceOf(JdbcSessionEventSink.class));
    }

    @Test
    void theMocksKeepTheEventsInMemoryByDefault() {
        runner.withPropertyValues("app.assessment.mock.enabled=true").run(context ->
                assertThat(context.getBean(SessionEventSink.class)).isInstanceOf(InMemorySessionEventSink.class));
    }

    @Test
    void theMocksCanStillUseTheRealRecordOnPostgres() {
        runner.withPropertyValues("app.assessment.mock.enabled=true", "app.assessment.mock.in-memory-events=false")
                .run(context -> assertThat(context.getBean(SessionEventSink.class))
                        .isInstanceOf(JdbcSessionEventSink.class));
    }
}
