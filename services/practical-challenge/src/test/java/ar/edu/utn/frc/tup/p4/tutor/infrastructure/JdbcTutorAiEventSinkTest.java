package ar.edu.utn.frc.tup.p4.tutor.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.store.JdbcServerEventAppender;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorAiEventSink;
import ar.edu.utn.frc.tup.p4.tutor.infrastructure.mock.InMemoryTutorAiEventSink;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class JdbcTutorAiEventSinkTest {

    private static final UUID SESSION = UUID.fromString("d9428888-122b-4a3b-8b5a-55b1e3f6a102");
    private static final Instant NOW = Instant.parse("2026-10-08T12:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

    private JdbcServerEventAppender appender;
    private PlatformTransactionManager transactions;
    private JdbcTutorAiEventSink sink;

    @Configuration
    @Import({JdbcTutorAiEventSink.class, InMemoryTutorAiEventSink.class})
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
        sink = new JdbcTutorAiEventSink(appender, transactions, CLOCK);
    }

    @Test
    void appendsTheEventToTheServerStreamWithTheAiProxySource() {
        when(appender.lockSession(SESSION)).thenReturn(true);
        ObjectNode payload = JsonNodeFactory.instance.objectNode().put("interactionKey", "k-1");

        sink.append(SESSION, "AI_REQUEST", payload);

        verify(appender).append(eq(SESSION), eq("AI_REQUEST"), eq(1), eq("AI_PROXY"), eq(payload), eq(NOW));
    }

    @Test
    void eachAppendRunsInANewTransaction() {
        when(appender.lockSession(SESSION)).thenReturn(true);

        sink.append(SESSION, "AI_RESPONSE", JsonNodeFactory.instance.objectNode());

        verify(transactions).getTransaction(argThat(definition ->
                definition.getPropagationBehavior() == TransactionDefinition.PROPAGATION_REQUIRES_NEW));
    }

    @Test
    void anEventOfAnUnknownSessionIsRefusedAndNotAppended() {
        when(appender.lockSession(SESSION)).thenReturn(false);

        assertThatThrownBy(() -> sink.append(SESSION, "AI_REQUEST", JsonNodeFactory.instance.objectNode()))
                .isInstanceOf(IllegalStateException.class);
        verify(appender, never()).append(any(), any(), anyInt(), any(), any(), any());
    }

    @Test
    void theRealRecordIsUsedWhenTheMocksAreOff() {
        runner.run(context -> assertThat(context.getBean(TutorAiEventSink.class))
                .isInstanceOf(JdbcTutorAiEventSink.class));
    }

    @Test
    void theMocksKeepTheEventsInMemoryByDefault() {
        runner.withPropertyValues("app.assessment.mock.enabled=true").run(context ->
                assertThat(context.getBean(TutorAiEventSink.class)).isInstanceOf(InMemoryTutorAiEventSink.class));
    }

    @Test
    void theMocksCanStillUseTheRealRecordOnPostgres() {
        runner.withPropertyValues("app.assessment.mock.enabled=true", "app.assessment.mock.in-memory-events=false")
                .run(context -> assertThat(context.getBean(TutorAiEventSink.class))
                        .isInstanceOf(JdbcTutorAiEventSink.class));
    }
}
