package ar.edu.utn.frc.tup.p4.challenges.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.challenges.ChallengeWebFixture;
import ar.edu.utn.frc.tup.p4.challenges.model.FreezeAnswer;
import ar.edu.utn.frc.tup.p4.challenges.model.PracticalIdentity;
import ar.edu.utn.frc.tup.p4.challenges.model.PublicationJournal;
import ar.edu.utn.frc.tup.p4.challenges.persistence.AcademicVersions;
import ar.edu.utn.frc.tup.p4.challenges.persistence.ChallengeWriteLock;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeDifficulty;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.PublicationRevisionStatus;
import ar.edu.utn.frc.tup.p4.shared.error.PublicationFreezeConflictException;
import ar.edu.utn.frc.tup.p4.shared.error.PublicationFreezeConflictException.Reason;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengePublicationRevisionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengePublicationRevisionRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeVersionRepository;
import java.time.Clock;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import ar.edu.utn.frc.tup.p4.shared.error.ChallengeWriteContentionException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * The two short freeze transactions against real PostgreSQL: the compare-and-set updates, the V88
 * identity check constraint and the rule that a settled row is never rewritten.
 */
@Testcontainers
@SpringBootTest(classes = {ChallengeWebFixture.class, PublicationFreezeTransactionsTest.Beans.class},
        properties = "app.challenges.write-lock-timeout-ms=500")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SuppressWarnings("PMD.CommentSize")
class PublicationFreezeTransactionsTest {

    private static final UUID OWNER = UUID.fromString("dddddddd-0000-0000-0000-000000000001");
    private static final String PUB_1 = "f0f0f0f0-0000-4000-8000-000000000001";
    private static final String PUB_2 = "f0f0f0f0-0000-4000-8000-000000000002";

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    @Autowired PublicationFreezeTransactions transactions;
    @Autowired ChallengeRepository challenges;
    @Autowired ChallengeVersionRepository versions;
    @Autowired ChallengePublicationRevisionRepository journal;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager transactionManager;

    /** Wires only what the transactions need, beside the persistence fixture. */
    @Import({PublicationFreezeTransactions.class, AcademicVersions.class, ChallengeWriteLock.class})
    static class Beans {
    }

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        properties.add("spring.datasource.username", POSTGRES::getUsername);
        properties.add("spring.datasource.password", POSTGRES::getPassword);
        properties.add("spring.jpa.database-platform", () -> "org.hibernate.dialect.PostgreSQLDialect");
        properties.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        properties.add("spring.flyway.enabled", () -> "true");
    }

    @BeforeEach
    void clean() {
        jdbc.execute("TRUNCATE challenge CASCADE");
    }

    private UUID challenge(ChallengeType type, ChallengeStatus status) {
        UUID id = UUID.randomUUID();
        LocalDateTime now = LocalDateTime.now();
        challenges.saveAndFlush(ChallengeEntity.builder().id(id).organizationId(TestOrganizations.TEST_ORGANIZATION).authorId(OWNER).createdBy(OWNER).createdAt(now)
                .type(type).status(status).currentVersion(1).build());
        versions.saveAndFlush(ChallengeVersionEntity.builder().id(UUID.randomUUID()).challengeId(id).versionNumber(1)
                .title("Draft title").difficulty(ChallengeDifficulty.BASIC).mandatory(true).retries(0)
                .approvalThreshold(60).changedFields(Set.of()).createdBy(OWNER).createdAt(now).build());
        return id;
    }

    private static FreezeAnswer frozen(String publicationId, char sha) {
        return frozen(publicationId, sha, "rev-1");
    }

    private static FreezeAnswer frozen(String publicationId, char sha, String revision) {
        PracticalIdentity identity = new PracticalIdentity(String.valueOf(sha).repeat(40), "b".repeat(40),
                UUID.fromString("eeeeeeee-0000-0000-0000-000000000001"), "c".repeat(64), "d".repeat(64));
        return new FreezeAnswer(FreezeAnswer.Outcome.FROZEN, publicationId, revision, identity, List.of());
    }

    private ChallengePublicationRevisionEntity stored(PublicationJournal row) {
        return journal.findById(row.id()).orElseThrow();
    }

    @Test
    @DisplayName("begin journals FROZEN_PENDING once and replays the same operation")
    void beginIsIdempotentByOperation() {
        UUID id = challenge(ChallengeType.PRACTICAL, ChallengeStatus.DRAFT);
        UUID operation = UUID.randomUUID();

        PublicationJournal first = transactions.begin(id, operation);
        PublicationJournal replay = transactions.begin(id, operation);

        assertThat(first.status()).isEqualTo(PublicationRevisionStatus.FROZEN_PENDING);
        assertThat(replay.id()).isEqualTo(first.id());
        assertThat(journal.count()).isEqualTo(1);
    }

    @Test
    @DisplayName("begin refuses theoretical and archived challenges and a reused operation id")
    void beginRefusals() {
        UUID theoretical = challenge(ChallengeType.THEORETICAL, ChallengeStatus.DRAFT);
        UUID archived = challenge(ChallengeType.PRACTICAL, ChallengeStatus.ARCHIVED);
        UUID practical = challenge(ChallengeType.PRACTICAL, ChallengeStatus.DRAFT);
        UUID operation = UUID.randomUUID();
        transactions.begin(practical, operation);

        assertThat(reason(() -> transactions.begin(theoretical, UUID.randomUUID()))).isEqualTo(Reason.NOT_PRACTICAL);
        assertThat(reason(() -> transactions.begin(archived, UUID.randomUUID()))).isEqualTo(Reason.NOT_DRAFT);
        assertThat(reason(() -> transactions.begin(archived, operation))).isEqualTo(Reason.OPERATION_REUSED);
        assertThat(journal.count()).isEqualTo(1);
    }

    @Test
    @DisplayName("an edited published challenge freezes its next Tema 05 revision and moves the pin to it")
    void publishedChallengeFreezesTheNextRevisionAndMovesThePin() {
        UUID id = published(PUB_1);
        PublicationJournal first = pinnedRow(id);

        PublicationJournal pending = transactions.begin(id, UUID.randomUUID());
        assertThat(pending.status()).isEqualTo(PublicationRevisionStatus.FROZEN_PENDING);
        assertThat(pending.id()).isNotEqualTo(first.id());

        PublicationJournal settled = transactions.settle(pending.id(), frozen(PUB_2, 'f', "rev-2"));

        assertThat(settled.status()).isEqualTo(PublicationRevisionStatus.CONFIRMED);
        assertThat(settled.publicationId()).isEqualTo(PUB_2);
        assertThat(pinnedRow(id).id()).isEqualTo(pending.id());
        ChallengePublicationRevisionEntity previous = journal.findById(first.id()).orElseThrow();
        assertThat(previous.getStatus()).isEqualTo(PublicationRevisionStatus.CONFIRMED);
        assertThat(previous.getPublishedAt()).isNull();
        assertThat(previous.getPublicationId()).isEqualTo(PUB_1);
        PublicationRevisionGate gate = new PublicationRevisionGate(new PublicationRevisionProperties(true), journal,
                Clock.systemDefaultZone());
        assertThat(gate.usableFreeze(challenges.findById(id).orElseThrow()))
                .map(ChallengePublicationRevisionEntity::getPublicationId).as("new attempts open on the new revision")
                .contains(PUB_2);
    }

    @Test
    @DisplayName("a published challenge whose Tema 05 content did not change keeps its pinned revision")
    void unchangedContentAnswersThePinnedRevision() {
        UUID id = published(PUB_1);
        PublicationJournal pinned = pinnedRow(id);

        PublicationJournal pending = transactions.begin(id, UUID.randomUUID());
        PublicationJournal settled = transactions.settle(pending.id(), frozen(PUB_1, 'a', "rev-1"));

        assertThat(settled.id()).isEqualTo(pinned.id());
        assertThat(settled.status()).isEqualTo(PublicationRevisionStatus.CONFIRMED);
        assertThat(journal.findById(pending.id()).orElseThrow().getStatus())
                .isEqualTo(PublicationRevisionStatus.SUPERSEDED);
        assertThat(pinnedRow(id).id()).isEqualTo(pinned.id());
    }

    @Test
    @DisplayName("going back to the content of an earlier revision pins that revision again")
    void backToAnEarlierRevisionPinsItAgain() {
        UUID id = published(PUB_1);
        PublicationJournal first = pinnedRow(id);
        PublicationJournal second = transactions.begin(id, UUID.randomUUID());
        transactions.settle(second.id(), frozen(PUB_2, 'f', "rev-2"));

        PublicationJournal back = transactions.begin(id, UUID.randomUUID());
        PublicationJournal settled = transactions.settle(back.id(), frozen(PUB_1, 'a', "rev-1"));

        assertThat(settled.id()).isEqualTo(first.id());
        assertThat(pinnedRow(id).id()).isEqualTo(first.id());
        assertThat(journal.findById(back.id()).orElseThrow().getStatus())
                .isEqualTo(PublicationRevisionStatus.SUPERSEDED);
    }

    @Test
    @DisplayName("two editors of a published challenge join one revision freeze in flight")
    void concurrentRevisionFreezesJoin() {
        UUID id = published(PUB_1);

        PublicationJournal first = transactions.begin(id, UUID.randomUUID());
        PublicationJournal second = transactions.begin(id, UUID.randomUUID());

        assertThat(second.id()).isEqualTo(first.id());
    }

    @Test
    @DisplayName("a refused revision, or a published challenge Tema 05 holds no publication for, keeps the pin")
    void refusedRevisionKeepsThePin() {
        UUID id = published(PUB_1);
        PublicationJournal pinned = pinnedRow(id);
        FreezeAnswer refusal = new FreezeAnswer(FreezeAnswer.Outcome.REJECTED, null, null, null, List.of("invalid"));

        PublicationJournal pending = transactions.begin(id, UUID.randomUUID());
        PublicationJournal settled = transactions.settle(pending.id(), refusal);

        assertThat(settled.status()).isEqualTo(PublicationRevisionStatus.REJECTED);
        assertThat(pinnedRow(id).id()).isEqualTo(pinned.id());
    }

    @Test
    @DisplayName("V152 keeps one confirmed row per digest and Tema 05 revision")
    void databaseKeepsOneConfirmedRowPerRevision() {
        UUID id = published(PUB_1);
        PublicationJournal pinned = pinnedRow(id);

        assertThatThrownBy(() -> jdbc.update("INSERT INTO challenge_publication_revision (id, challenge_id, "
                + "operation_id, draft_revision, status, publication_id, practical_revision, created_at, "
                + "confirmed_at) VALUES (?, ?, ?, ?, 'CONFIRMED', ?, 'rev-1', now(), now())", UUID.randomUUID(), id,
                UUID.randomUUID(), pinned.draftRevision(), PUB_2))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    /** A practical challenge published with a confirmed freeze of PUB_1, as the publishing transaction leaves it. */
    private UUID published(String publicationId) {
        UUID id = challenge(ChallengeType.PRACTICAL, ChallengeStatus.DRAFT);
        PublicationJournal pending = transactions.begin(id, UUID.randomUUID());
        transactions.settle(pending.id(), frozen(publicationId, 'a', "rev-1"));
        jdbc.update("UPDATE challenge_publication_revision SET published_at = now() WHERE id = ?", pending.id());
        jdbc.update("UPDATE challenge SET status = 'PUBLISHED' WHERE id = ?", id);
        return id;
    }

    private PublicationJournal pinnedRow(UUID challengeId) {
        return PublicationJournal.of(journal.findByChallengeIdAndPublishedAtIsNotNull(challengeId).orElseThrow());
    }

    @Test
    @DisplayName("a FROZEN answer confirms the pending row and stores the whole Practical identity")
    void frozenConfirmsWithIdentity() {
        UUID id = challenge(ChallengeType.PRACTICAL, ChallengeStatus.DRAFT);
        PublicationJournal pending = transactions.begin(id, UUID.randomUUID());

        PublicationJournal settled = transactions.settle(pending.id(), frozen(PUB_1, 'a'));

        ChallengePublicationRevisionEntity row = stored(settled);
        assertThat(row.getStatus()).isEqualTo(PublicationRevisionStatus.CONFIRMED);
        assertThat(row.getPublicationId()).isEqualTo(PUB_1);
        assertThat(row.getPracticalRevision()).isEqualTo("rev-1");
        assertThat(row.getMainSha()).isEqualTo("a".repeat(40));
        assertThat(row.getTestsSha()).isEqualTo("b".repeat(40));
        assertThat(row.getCompositionSha256()).isEqualTo("c".repeat(64));
        assertThat(row.getEvaluationSha256()).isEqualTo("d".repeat(64));
        assertThat(row.getConfirmedAt()).isNotNull();
    }

    @Test
    @DisplayName("an edited draft supersedes the pending row instead of confirming a stale digest")
    void editedDraftIsSuperseded() {
        UUID id = challenge(ChallengeType.PRACTICAL, ChallengeStatus.DRAFT);
        PublicationJournal pending = transactions.begin(id, UUID.randomUUID());
        ChallengeVersionEntity draft = versions.findByChallengeIdAndVersionNumber(id, 1).orElseThrow();
        draft.setTitle("Edited while the peer was freezing");
        versions.saveAndFlush(draft);

        PublicationJournal settled = transactions.settle(pending.id(), frozen(PUB_1, 'a'));

        assertThat(stored(settled).getStatus()).isEqualTo(PublicationRevisionStatus.SUPERSEDED);
        assertThat(stored(settled).getPublicationId()).isNull();
    }

    @Test
    @DisplayName("REJECTED closes the row, an unusable answer leaves it pending for a retry")
    void rejectedClosesAndUnavailableStaysPending() {
        UUID id = challenge(ChallengeType.PRACTICAL, ChallengeStatus.DRAFT);
        PublicationJournal pending = transactions.begin(id, UUID.randomUUID());

        PublicationJournal unusable = transactions.settle(pending.id(), FreezeAnswer.unavailable("timeout"));
        assertThat(stored(unusable).getStatus()).isEqualTo(PublicationRevisionStatus.FROZEN_PENDING);

        FreezeAnswer refusal = new FreezeAnswer(FreezeAnswer.Outcome.REJECTED, null, null, null, List.of("invalid"));
        PublicationJournal rejected = transactions.settle(pending.id(), refusal);
        assertThat(stored(rejected).getStatus()).isEqualTo(PublicationRevisionStatus.REJECTED);
    }

    @Test
    @DisplayName("a confirmed row is never rewritten: a different identity is IDENTITY_CONFLICT, the same one replays")
    void confirmedRowIsImmutable() {
        UUID id = challenge(ChallengeType.PRACTICAL, ChallengeStatus.DRAFT);
        PublicationJournal pending = transactions.begin(id, UUID.randomUUID());
        transactions.settle(pending.id(), frozen(PUB_1, 'a'));

        assertThat(transactions.settle(pending.id(), frozen(PUB_1, 'a')).status())
                .isEqualTo(PublicationRevisionStatus.CONFIRMED);
        assertThat(reason(() -> transactions.settle(pending.id(), frozen(PUB_2, 'f'))))
                .isEqualTo(Reason.IDENTITY_CONFLICT);

        ChallengePublicationRevisionEntity row = journal.findById(pending.id()).orElseThrow();
        assertThat(row.getPublicationId()).isEqualTo(PUB_1);
        assertThat(row.getMainSha()).isEqualTo("a".repeat(40));
    }

    @Test
    @DisplayName("a second operation for the same draft digest joins the live row, so the digest is confirmed once")
    void concurrentOperationsConfirmADigestOnce() {
        UUID id = challenge(ChallengeType.PRACTICAL, ChallengeStatus.DRAFT);
        UUID first = UUID.randomUUID();

        PublicationJournal pending = transactions.begin(id, first);
        PublicationJournal joined = transactions.begin(id, UUID.randomUUID());
        assertThat(joined.id()).isEqualTo(pending.id());
        assertThat(joined.operationId()).isEqualTo(first);

        transactions.settle(pending.id(), frozen(PUB_1, 'a'));
        PublicationJournal again = transactions.settle(joined.id(), frozen(PUB_1, 'a'));
        PublicationJournal late = transactions.begin(id, UUID.randomUUID());

        assertThat(again.status()).isEqualTo(PublicationRevisionStatus.CONFIRMED);
        assertThat(late.id()).isEqualTo(pending.id());
        assertThat(journal.count()).isEqualTo(1);
    }

    @Test
    @DisplayName("V90 refuses a second live row for one draft digest even if the application check is bypassed")
    void databaseKeepsOneLiveRowPerDigest() {
        UUID id = challenge(ChallengeType.PRACTICAL, ChallengeStatus.DRAFT);
        PublicationJournal pending = transactions.begin(id, UUID.randomUUID());

        assertThatThrownBy(() -> journal.saveAndFlush(ChallengePublicationRevisionEntity.builder()
                .id(UUID.randomUUID()).challengeId(id).operationId(UUID.randomUUID())
                .draftRevision(pending.draftRevision()).status(PublicationRevisionStatus.FROZEN_PENDING)
                .createdAt(LocalDateTime.now()).build()))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    @DisplayName("COMPOSITION_ABSENT_LEGACY records LEGACY_DRAFT for the unchanged draft and no publication identity")
    void legacyAnswerRecordsLegacyDraft() {
        UUID id = challenge(ChallengeType.PRACTICAL, ChallengeStatus.DRAFT);
        FreezeAnswer legacy = new FreezeAnswer(FreezeAnswer.Outcome.LEGACY, null, null, null,
                List.of("COMPOSITION_ABSENT_LEGACY: No composition"));
        PublicationJournal pending = transactions.begin(id, UUID.randomUUID());

        PublicationJournal settled = transactions.settle(pending.id(), legacy);

        ChallengePublicationRevisionEntity row = stored(settled);
        assertThat(row.getStatus()).isEqualTo(PublicationRevisionStatus.LEGACY_DRAFT);
        assertThat(row.getDraftRevision()).isEqualTo(pending.draftRevision());
        assertThat(row.getPublicationId()).isNull();
        assertThat(transactions.begin(id, UUID.randomUUID()).id()).isEqualTo(pending.id());

        UUID edited = challenge(ChallengeType.PRACTICAL, ChallengeStatus.DRAFT);
        PublicationJournal stale = transactions.begin(edited, UUID.randomUUID());
        ChallengeVersionEntity draft = versions.findByChallengeIdAndVersionNumber(edited, 1).orElseThrow();
        draft.setTitle("Edited while the peer was answering");
        versions.saveAndFlush(draft);
        assertThat(stored(transactions.settle(stale.id(), legacy)).getStatus())
                .isEqualTo(PublicationRevisionStatus.REJECTED);
    }

    @Test
    @DisplayName("attempts rely on the freeze the draft was published with, never an older confirmed digest")
    void attemptsUseThePinnedFreezeNotAStaleOne() {
        UUID id = challenge(ChallengeType.PRACTICAL, ChallengeStatus.DRAFT);
        PublicationJournal old = transactions.begin(id, UUID.randomUUID());
        transactions.settle(old.id(), frozen(PUB_1, 'a'));
        ChallengeVersionEntity draft = versions.findByChallengeIdAndVersionNumber(id, 1).orElseThrow();
        draft.setTitle("Edited after the first freeze");
        versions.saveAndFlush(draft);
        PublicationJournal current = transactions.begin(id, UUID.randomUUID());
        transactions.settle(current.id(), frozen(PUB_2, 'f'));
        PublicationRevisionGate gate = new PublicationRevisionGate(new PublicationRevisionProperties(true), journal,
                Clock.systemDefaultZone());
        ChallengeEntity challenge = challenges.findById(id).orElseThrow();

        PublicationJournal frozen = gate.requireFrozen(challenge, draft).orElseThrow();
        gate.pin(frozen);

        assertThat(frozen.id()).isEqualTo(current.id());
        assertThat(gate.usableFreeze(challenge)).map(ChallengePublicationRevisionEntity::getPublicationId)
                .contains(PUB_2);
        ChallengePublicationRevisionEntity stale = journal.findById(old.id()).orElseThrow();
        stale.setPublishedAt(LocalDateTime.now());
        assertThatThrownBy(() -> journal.saveAndFlush(stale))
                .as("V90 allows one pinned publication per challenge")
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void freezePhasesUseTheCommonBoundedLockPolicy(boolean settle) throws Exception {
        UUID id = challenge(ChallengeType.PRACTICAL, ChallengeStatus.DRAFT);
        PublicationJournal pending = transactions.begin(id, UUID.randomUUID());
        CountDownLatch locked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        try (var executor = Executors.newSingleThreadExecutor()) {
            var holder = executor.submit(() -> new TransactionTemplate(transactionManager).executeWithoutResult(tx -> {
                jdbc.queryForList("SELECT id FROM challenge WHERE id = ? FOR UPDATE", id);
                locked.countDown();
                try {
                    if (!release.await(5, TimeUnit.SECONDS)) {
                        throw new IllegalStateException("Lock holder timed out");
                    }
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException(interrupted);
                }
            }));
            assertThat(locked.await(5, TimeUnit.SECONDS)).isTrue();
            try {
                assertThatThrownBy(() -> {
                    if (settle) {
                        transactions.settle(pending.id(), frozen(PUB_1, 'a'));
                    } else {
                        transactions.begin(id, UUID.randomUUID());
                    }
                }).isInstanceOf(ChallengeWriteContentionException.class);
            } finally {
                release.countDown();
            }
            holder.get(5, TimeUnit.SECONDS);
        }
    }

    private static Reason reason(Runnable action) {
        PublicationFreezeConflictException[] caught = new PublicationFreezeConflictException[1];
        assertThatThrownBy(action::run).isInstanceOfSatisfying(PublicationFreezeConflictException.class,
                e -> caught[0] = e);
        return caught[0].getReason();
    }
}
