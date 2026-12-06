package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.configs.TimeLimitSubmitSweepSettings;
import ar.edu.utn.frc.tup.p4.dtos.attempts.StartAttemptRequest;
import ar.edu.utn.frc.tup.p4.dtos.attempts.WizardAnswerRequest;
import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.entities.DraftAttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryException;
import ar.edu.utn.frc.tup.p4.migrations.MigratedPostgres;
import ar.edu.utn.frc.tup.p4.models.CorrectionMode;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.models.OnTimeLimit;
import ar.edu.utn.frc.tup.p4.models.QuizMode;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.DraftAttemptRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import org.testcontainers.junit.jupiter.EnabledIfDockerAvailable;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.when;

/** INT-01 a INT-03: intercalaciones del intento contra PostgreSQL migrado (HU65, HU79, HU102). */
@EnabledIfDockerAvailable
@SpringBootTest
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class AttemptLifecyclePostgresTest {
    private static final Instant NOW = Instant.parse("2026-11-04T12:00:00Z");
    private static final String STUDENT = "student-int";
    @Autowired private AttemptService attempts;
    @Autowired private EvaluationService evaluations;
    @Autowired private WizardAttemptService wizard;
    @Autowired private ContentRepository contents;
    @Autowired private ItemRepository items;
    @Autowired private EvaluationRepository results;
    @Autowired private TransactionTemplate transactions;
    @Autowired private JdbcTemplate jdbc;
    @MockitoSpyBean private DraftAttemptRepository drafts;
    @MockitoBean private Clock clock;
    private final ExecutorService pool = Executors.newFixedThreadPool(2);
    private UUID contentId;
    private UUID challengeId;
    private Long versionId;

    @DynamicPropertySource
    static void postgres(final DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", MigratedPostgres::url);
        registry.add("spring.datasource.username", () -> MigratedPostgres.APP_USER);
        registry.add("spring.datasource.password", () -> MigratedPostgres.APP_PASSWORD);
        registry.add("spring.datasource.driverClassName", () -> "org.postgresql.Driver");
        registry.add("spring.jpa.database-platform", () -> "org.hibernate.dialect.PostgreSQLDialect");
        registry.add("spring.jpa.properties.hibernate.default_schema", () -> MigratedPostgres.SCHEMA);
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        registry.add("spring.flyway.enabled", () -> "false");
        registry.add("spring.datasource.hikari.connection-init-sql", () -> "SET lock_timeout = '5s'");
    }

    @BeforeEach
    void setUp() {
        when(clock.instant()).thenReturn(NOW);
        when(clock.getZone()).thenReturn(ZoneOffset.UTC);
        ItemEntity item = new ItemEntity(TestOrganizations.PRIMARY, "teacher-int", NOW);
        item.addVersion("Pregunta", ItemType.MULTIPLE_CHOICE, "{\"options\":[\"a\",\"b\"]}",
                "{\"correct_index\":0}", NOW);
        item = items.saveAndFlush(item);
        versionId = item.getLatestVersion().getId();
        contentId = UUID.randomUUID();
        challengeId = UUID.randomUUID();
        final ContentEntity content = new ContentEntity(TestOrganizations.PRIMARY, contentId, "teacher-int", NOW);
        content.setChallengeId(challengeId);
        content.setCorrection(CorrectionMode.IMMEDIATE);
        content.setTotalPoints(new BigDecimal("100.00"));
        content.addItem(item.getLatestVersion(), 1, new BigDecimal("100.00"));
        contents.saveAndFlush(content);
    }

    @AfterEach
    void cleanup() throws Exception {
        pool.shutdownNow();
        assertThat(pool.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
        try (Connection owner = MigratedPostgres.asOwner(); Statement statement = owner.createStatement()) {
            statement.execute("DELETE FROM teoricos.outbox_event");
            statement.execute("DELETE FROM teoricos.evaluation_item");
            statement.execute("DELETE FROM teoricos.evaluation");
            statement.execute("DELETE FROM teoricos.draft_attempt");
            statement.execute("DELETE FROM teoricos.content_items");
            statement.execute("DELETE FROM teoricos.contents");
            statement.execute("DELETE FROM teoricos.item_audit");
            statement.execute("UPDATE teoricos.items SET source_item_id = NULL, source_item_version_id = NULL");
            statement.execute("DELETE FROM teoricos.item_versions");
            statement.execute("DELETE FROM teoricos.items");
        }
    }

    @Test
    @DisplayName("INT-01 / HU65: reprovisionar refresca las respuestas confirmadas por otro guardado")
    void reprovisionPreservesASaveAfterTheInitialRead() {
        final UUID id = open(NOW.plusSeconds(60), OnTimeLimit.SUBMIT);
        transactions.executeWithoutResult(status -> {
            drafts.findByDeliveryId(id).orElseThrow();
            inOtherTransaction(() -> {
                final DraftAttemptEntity draft = drafts.lockByDeliveryId(id).orElseThrow();
                draft.saveAnswers("[{\"item_version_id\":" + versionId + ",\"response\":{\"selected_index\":0}}]", NOW);
                drafts.saveAndFlush(draft);
                return null;
            });
            attempts.start(request(id, NOW.plusSeconds(120), OnTimeLimit.SUBMIT));
        });
        assertThat(drafts.findByDeliveryId(id).orElseThrow().getAnswers()).contains("selected_index");
        assertThat(drafts.findByDeliveryId(id).orElseThrow().getClosesAt()).isEqualTo(NOW.plusSeconds(120));
    }

    @Test
    @DisplayName("INT-01 / HU65: la reprovision espera el bloqueo del guardado y conserva la respuesta confirmada")
    void reprovisionWaitsForTheDraftWriter() throws Exception {
        final UUID id = open(NOW.plusSeconds(60), OnTimeLimit.SUBMIT);
        final Future<?> retry = whileLocked(() -> {
            final DraftAttemptEntity draft = drafts.lockByDeliveryId(id).orElseThrow();
            draft.saveAnswers("[{\"item_version_id\":" + versionId + ",\"response\":{\"selected_index\":1}}]", NOW);
            drafts.saveAndFlush(draft);
        }, () -> attempts.start(request(id, NOW.plusSeconds(120), OnTimeLimit.SUBMIT)), NOW);
        retry.get(10, TimeUnit.SECONDS);
        assertThat(drafts.findByDeliveryId(id).orElseThrow().getAnswers()).contains("selected_index");
    }

    @Test
    @DisplayName("INT-01 / HU102: un cierre del Motor que gana a la reprovision no se pierde")
    void reprovisionRejectsAnEngineClosureAfterTheInitialRead() {
        final UUID id = open(NOW.plusSeconds(60), OnTimeLimit.CLOSE);
        assertThatThrownBy(() -> transactions.executeWithoutResult(status -> {
            drafts.findByDeliveryId(id).orElseThrow();
            inOtherTransaction(() -> {
                final DraftAttemptEntity draft = drafts.lockByDeliveryId(id).orElseThrow();
                draft.closeByEngine(NOW);
                drafts.saveAndFlush(draft);
                return null;
            });
            attempts.start(request(id, NOW.plusSeconds(120), OnTimeLimit.SUBMIT));
        })).isInstanceOf(ResponseStatusException.class);
        final DraftAttemptEntity stored = drafts.findByDeliveryId(id).orElseThrow();
        assertThat(stored.isClosed()).isTrue();
        assertThat(stored.getEngineClosedAt()).isEqualTo(NOW);
    }

    @Test
    @DisplayName("INT-02 / HU102: entregar despues de esperar el contenido revalida el limite exacto")
    void submitRechecksTheDeadlineAfterWaitingForContent() {
        final UUID id = open(NOW.plusSeconds(1), OnTimeLimit.SUBMIT);
        final Future<?> submit = whileContentLocked(() -> evaluations.submit(STUDENT, id));
        assertThatThrownBy(() -> submit.get(10, TimeUnit.SECONDS)).hasCauseInstanceOf(TheoryException.class);
        assertThat(results.findByDeliveryId(id)).isEmpty();
        assertThat(drafts.findByDeliveryId(id).orElseThrow().isClosed()).isFalse();
        assertThat(jdbc.queryForList("SELECT event_id FROM teoricos.outbox_event WHERE kafka_key = ?", id.toString())).isEmpty();
    }

    @Test
    @DisplayName("INT-02 / HU79 CA4: la ultima confirmacion revierte la respuesta si el cierre espero hasta el plazo")
    void lastWizardAnswerRollsBackWhenTheDeadlinePassesDuringClosure() {
        transactions.executeWithoutResult(status -> {
            final ContentEntity content = contents.findById(contentId).orElseThrow();
            content.setQuizMode(QuizMode.WIZARD);
            contents.saveAndFlush(content);
        });
        final UUID id = open(NOW.plusSeconds(1), OnTimeLimit.SUBMIT);
        final Future<?> confirmation = whileContentLocked(() -> wizard.confirm(STUDENT, id,
                new WizardAnswerRequest(versionId, JsonMapper.builder().build().readTree("{\"selected_index\":0}"))));
        assertThatThrownBy(() -> confirmation.get(10, TimeUnit.SECONDS)).hasCauseInstanceOf(TheoryException.class);
        assertThat(results.findByDeliveryId(id)).isEmpty();
        assertThat(drafts.findByDeliveryId(id).orElseThrow().getAnswers()).isNull();
    }

    @Test
    @DisplayName("INT-03 / HU102: el barrido no cierra una seleccion cuyo plazo se extendio antes de procesarla")
    void sweepRechecksTheSelectedDeadline() {
        final UUID id = open(NOW.minusSeconds(120), OnTimeLimit.SUBMIT);
        final List<UUID> selected = drafts.findSubmitOverdue(TestOrganizations.PRIMARY, NOW.minusSeconds(60),
                TimeLimitSubmitSweep.FIRST, PageRequest.of(0, 20));
        assertThat(selected).contains(id);
        doAnswer(call -> {
            inOtherTransaction(() -> {
                attempts.start(request(id, NOW.plusSeconds(1800), OnTimeLimit.SUBMIT));
                return null;
            });
            return selected;
        }).when(drafts).findSubmitOverdue(eq(TestOrganizations.PRIMARY), any(Instant.class), any(UUID.class),
                any(Pageable.class));
        final TimeLimitSubmitSweep sweep = new TimeLimitSubmitSweep(drafts, evaluations, clock,
                new TimeLimitSubmitSweepSettings(Duration.ofSeconds(60), 20),
                new TenantJobOrganizations(contents));
        assertThat(sweep.closeOverdue()).isZero();
        assertThat(results.findByDeliveryId(id)).isEmpty();
        assertThat(drafts.findByDeliveryId(id).orElseThrow().isClosed()).isFalse();
    }

    private Future<?> whileContentLocked(final Callable<?> work) {
        return whileLocked(() -> contents.lockById(contentId).orElseThrow(), work, NOW.plusSeconds(1));
    }

    private Future<?> whileLocked(final Runnable lock, final Callable<?> work, final Instant releaseAt) {
        return transactions.execute(status -> {
            lock.run();
            final Future<?> future = pool.submit(work);
            final long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(4);
            boolean waiting = false;
            while (System.nanoTime() < until && !future.isDone()) {
                waiting = Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM pg_stat_activity "
                        + "WHERE datname = current_database() AND wait_event_type = 'Lock')", Boolean.class));
                if (waiting) {
                    break;
                }
                Thread.yield();
            }
            assertThat(waiting).as("la operacion debe esperar un bloqueo real de PostgreSQL").isTrue();
            when(clock.instant()).thenReturn(releaseAt);
            return future;
        });
    }

    private <T> T inOtherTransaction(final Callable<T> work) {
        try {
            return pool.submit(() -> transactions.execute(status -> {
                try {
                    return work.call();
                } catch (Exception ex) {
                    throw new IllegalStateException(ex);
                }
            })).get(10, TimeUnit.SECONDS);
        } catch (Exception ex) {
            throw new IllegalStateException(ex);
        }
    }

    private UUID open(final Instant deadline, final OnTimeLimit action) {
        final UUID id = UUID.randomUUID();
        final DraftAttemptEntity draft = DraftAttemptEntity.builder().deliveryId(id).studentId(STUDENT)
                .contentId(contentId).closesAt(deadline).onTimeLimit(action).correctionDeadlineHours(72)
                .createdAt(NOW).updatedAt(NOW).build();
        draft.present("[" + versionId + "]");
        drafts.saveAndFlush(draft);
        return id;
    }

    private StartAttemptRequest request(final UUID id, final Instant deadline, final OnTimeLimit action) {
        return new StartAttemptRequest(id, challengeId, STUDENT, deadline, 72, action);
    }
}
