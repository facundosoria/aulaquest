package ar.edu.utn.frc.tup.p4.tutor.application;

import ar.edu.utn.frc.tup.p4.testsupport.SharedPostgresTestDatabase;

import ar.edu.utn.frc.tup.p4.tutor.domain.TutorEvidenceSelection;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.MountableFile;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorInteractionOutcome;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorInteractionRequest;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorMessage;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorState;
import ar.edu.utn.frc.tup.p4.tutor.domain.exception.TutorServiceUnavailableException;
import java.util.UUID;
import java.time.Instant;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verifyNoInteractions;

/** Runs the same request/replay scenarios on the production migration and database dialect. */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(properties = {"spring.jpa.hibernate.ddl-auto=validate", "spring.flyway.enabled=true",
        "spring.jpa.database-platform=org.hibernate.dialect.PostgreSQLDialect",
        "spring.sql.init.mode=never", "spring.jpa.show-sql=false", "spring.jpa.defer-datasource-initialization=false",
        "spring.datasource.driver-class-name=org.postgresql.Driver", "app.assessment.mock.enabled=true"})
class TutorInteractionPostgresTest extends TutorInteractionPersistenceIntegrationTest {
    @Autowired private JdbcTemplate jdbc;
    @Autowired private PlatformTransactionManager transactions;
    @Autowired private TutorEvidenceQueryService evidence;
    private static final SharedPostgresTestDatabase POSTGRES =
            SharedPostgresTestDatabase.forTestClass(TutorInteractionPostgresTest.class);

    @DynamicPropertySource
    static void configuresDatabase(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @Test
    void operationalRecoveryUnblocksBothRoutesAndRetainsFailureReplay() throws Exception {
        store.reserve(request);
        ageReservation();
        assertThat(recover(request.attemptId(), "120").getExitCode()).isZero();
        var recovered = interactions.findById(request.upstreamKey()).orElseThrow();
        assertThat(recovered.getOutcome()).isEqualTo(TutorInteractionOutcome.UNAVAILABLE);
        assertThat(recovered.getFinishedAt()).isNotNull();
        assertThat(recovered.getContext().getContent()).isEqualTo(request.content());
        assertThatThrownBy(() -> service.sendMessage(request)).isInstanceOf(TutorServiceUnavailableException.class);
        verifyNoInteractions(client);
        assertThat(recover(request.attemptId(), "120").getStdout()).contains("UPDATE 0");
        assertThat(interactions.findById(request.upstreamKey()).orElseThrow().getFinishedAt())
                .isEqualTo(recovered.getFinishedAt());
        when(client.sendMessage(any(), any(UUID.class)))
                .thenReturn(new TutorMessage("Safe answer", TutorState.COMPLETED, UUID.randomUUID().toString()));
        service.sendMessage(new TutorInteractionRequest(request.attemptId(), request.studentId(), "New question",
                UUID.randomUUID(), request.sessionId(), UUID.randomUUID()));
        var conversation = interactions.findAllByContextAttemptIdOrderByCreatedAtAsc(request.attemptId())
                .getLast().getResponseConversationId();
        when(client.sendMessage(any(), any(UUID.class)))
                .thenReturn(new TutorMessage("Another answer", TutorState.COMPLETED, conversation));
        service.sendMessage(request.attemptId(), request.studentId(), "Legacy question");
        verify(client, times(2)).sendMessage(any(), any(UUID.class));
    }

    @Test
    void operationalRecoveryRefusesRecentMismatchedAndUnsafeAgeReservations() throws Exception {
        store.reserve(request);
        assertThat(recover(request.attemptId(), "120").getStdout()).contains("UPDATE 0");
        ageReservation();
        assertThat(recover(UUID.randomUUID().toString(), "120").getStdout()).contains("UPDATE 0");
        assertThat(recover(request.attemptId(), "1").getStdout()).contains("UPDATE 0");
        assertThat(interactions.findById(request.upstreamKey()).orElseThrow().pending()).isTrue();
        verifyNoInteractions(client);
    }

    @Test
    void readsExactTutorIntervalMetadataAndKeepsLiteralContentLazy() {
        store.reserve(request);
        Instant from = interactions.findById(request.upstreamKey()).orElseThrow().getCreatedAt();
        var page = evidence.readMetadata(request.attemptId(), null, 1,
                new TutorEvidenceSelection(from, from.plusSeconds(60),
                        TutorInteractionOutcome.PENDING));
        assertThat(page.items()).singleElement().satisfies(item -> {
            assertThat(item.id()).isEqualTo(request.upstreamKey());
            assertThat(item.question()).isNull();
            assertThat(item.response()).isNull();
        });
        assertThat(evidence.readMetadata(request.attemptId(), null, 1,
                new TutorEvidenceSelection(from.minusSeconds(60), from,
                        null)).items()).isEmpty();
        assertThat(evidence.readMetadata(request.attemptId(), request.upstreamKey(), 1,
                new ar.edu.utn.frc.tup.p4.tutor.domain.TutorEvidenceSelection(from, from.plusSeconds(60),
                        null)).items()).isEmpty();
        assertThat(evidence.readMetadata(request.attemptId(), null, 1,
                new ar.edu.utn.frc.tup.p4.tutor.domain.TutorEvidenceSelection(from, from.plusSeconds(60),
                        TutorInteractionOutcome.COMPLETED)).items()).isEmpty();
        assertThat(evidence.readOne(request.attemptId(), request.upstreamKey())).get()
                .extracting(ar.edu.utn.frc.tup.p4.tutor.web.dto.TutorEvidenceItem::question).isEqualTo(request.content());
        assertThat(evidence.readOne(UUID.randomUUID().toString(), request.upstreamKey())).isEmpty();
    }

    @Test
    void walksFilteredTutorMetadataAcrossTiedTimestamps() {
        Instant from = Instant.parse("2026-10-01T10:00:00Z");
        for (int index = 1; index <= 4; index++) {
            UUID id = new UUID(0, index);
            var itemRequest = new TutorInteractionRequest(request.attemptId(), request.studentId(),
                    "Question " + index, id, request.sessionId(), UUID.randomUUID());
            store.reserve(itemRequest);
            var item = interactions.findById(id).orElseThrow();
            item.fail(index % 2 == 1 ? TutorInteractionOutcome.UNAVAILABLE : TutorInteractionOutcome.QUOTA_REJECTED, null);
            interactions.saveAndFlush(item);
            jdbc.update("UPDATE tutor_interactions SET created_at = ? WHERE interaction_id = ?",
                    java.sql.Timestamp.from(index == 4 ? from.plusSeconds(60) : from), id);
        }
        var failed = new TutorEvidenceSelection(from, from.plusSeconds(60), TutorInteractionOutcome.UNAVAILABLE);
        var first = evidence.readMetadata(request.attemptId(), null, 1, failed);
        assertThat(first.items()).singleElement().satisfies(item -> {
            assertThat(item.id()).isEqualTo(new UUID(0, 1));
            assertThat(item.question()).isNull();
            assertThat(item.response()).isNull();
        });
        assertThat(first.nextCursor()).isEqualTo(new UUID(0, 1));
        var next = evidence.readMetadata(request.attemptId(), first.nextCursor(), 1, failed);
        assertThat(next.items()).extracting(item -> item.id()).containsExactly(new UUID(0, 3));
        assertThat(next.nextCursor()).isNull();

        var allOutcomes = new TutorEvidenceSelection(from, from.plusSeconds(60), null);
        var all = evidence.readMetadata(request.attemptId(), null, 10, allOutcomes);
        assertThat(all.items()).extracting(item -> item.id())
                .containsExactly(new UUID(0, 1), new UUID(0, 2), new UUID(0, 3));
        assertThat(all.nextCursor()).isNull();
        assertThat(evidence.readMetadata(request.attemptId(), new UUID(0, 1), 10, allOutcomes).items())
                .extracting(item -> item.id()).containsExactly(new UUID(0, 2), new UUID(0, 3));
        assertThat(evidence.readMetadata(UUID.randomUUID().toString(), null, 10, allOutcomes).items()).isEmpty();
        assertThatThrownBy(() -> evidence.readMetadata(UUID.randomUUID().toString(), first.nextCursor(), 1, failed))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private void ageReservation() {
        jdbc.update("UPDATE tutor_interactions SET created_at = clock_timestamp() - interval '10 minutes' "
                + "WHERE interaction_id = ?", request.upstreamKey());
    }

    @Test
    void operationalRecoveryCannotReplaceAnInteractionWhileItsProviderCallIsActive() throws Exception {
        store.reserve(request);
        ageReservation();
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        when(client.sendMessage(any(), any(UUID.class))).thenAnswer(invocation -> {
            started.countDown();
            assertThat(release.await(20, TimeUnit.SECONDS)).isTrue();
            return new TutorMessage("Safe answer", TutorState.COMPLETED, UUID.randomUUID().toString());
        });
        try (var executor = Executors.newSingleThreadExecutor()) {
            var call = executor.submit(() -> service.sendMessage(request));
            try {
                assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();
                assertThat(recover(request.attemptId(), "120").getExitCode()).isNotZero();
                assertThat(interactions.findById(request.upstreamKey()).orElseThrow().pending()).isTrue();
            } finally {
                release.countDown();
            }
            assertThat(call.get(5, TimeUnit.SECONDS).state()).isEqualTo(TutorState.COMPLETED);
        }
        verify(client, times(1)).sendMessage(any(), any(UUID.class));
    }

    @Test
    void operationalRecoveryDoesNotOverrideAnAttemptLockedByExecution() throws Exception {
        store.reserve(request);
        ageReservation();
        CountDownLatch locked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        try (var executor = Executors.newSingleThreadExecutor()) {
            var execution = executor.submit(() -> new TransactionTemplate(transactions).executeWithoutResult(status -> {
                jdbc.queryForList("SELECT attempt_id FROM attempts WHERE attempt_id = ? FOR UPDATE", request.attemptId());
                locked.countDown();
                try {
                    assertThat(release.await(20, TimeUnit.SECONDS)).isTrue();
                } catch (InterruptedException failure) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException(failure);
                }
            }));
            try {
                assertThat(locked.await(5, TimeUnit.SECONDS)).isTrue();
                assertThat(recover(request.attemptId(), "120").getExitCode()).isNotZero();
                assertThat(interactions.findById(request.upstreamKey()).orElseThrow().pending()).isTrue();
            } finally {
                release.countDown();
            }
            execution.get(5, TimeUnit.SECONDS);
        }
        verifyNoInteractions(client);
    }

    private org.testcontainers.containers.Container.ExecResult recover(String attemptId, String minimumAge)
            throws Exception {
        POSTGRES.copyFileToContainer(MountableFile.forHostPath("docs/operations/recover-pending-tutor.sql"),
                "/tmp/recover-pending-tutor.sql");
        return POSTGRES.execInContainer("psql", "-U", POSTGRES.getUsername(), "-d", POSTGRES.getDatabaseName(),
                "--set=attempt_id=" + attemptId, "--set=interaction_id=" + request.upstreamKey(),
                "--set=minimum_age_seconds=" + minimumAge, "--file=/tmp/recover-pending-tutor.sql");
    }
}
