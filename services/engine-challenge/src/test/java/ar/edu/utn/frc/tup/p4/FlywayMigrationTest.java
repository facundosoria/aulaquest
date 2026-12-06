package ar.edu.utn.frc.tup.p4;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.attempts.model.ReservedItemSnapshot;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptExperienceModifierEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptExperienceModifierRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptCriterionScoreEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.platform.job.JwksRefreshJob;
import ar.edu.utn.frc.tup.p4.attempts.worker.PracticalProvisioningWorker;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptGradeRevisionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptLiquidationRejectionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.PracticalAttemptEventReceiptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.PracticalContentReceiptEntity;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeDifficulty;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.CriterionSource;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.OutboxEventStatus;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptCriterionScoreRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptLiquidationRejectionRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptGradeRevisionRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeVersionRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.OutboxEventRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.PracticalAttemptEventReceiptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.PracticalContentReceiptRepository;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * G09-HU01 CA1/CA2: the service starts against an empty PostgreSQL database
 * and Flyway creates the complete schema without manual setup. A second run
 * against the same database does not reapply migrations.
 * Requires Docker to start PostgreSQL with Testcontainers.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = "spring.kafka.listener.auto-startup=false")
@MockitoBean(types = {JwksRefreshJob.class, PracticalProvisioningWorker.class})
class FlywayMigrationTest {

    private static final String[] EXPECTED_TABLES = {
        "challenge",
        "challenge_version",
        "attempt",
        "attempt_result",
        "attempt_grade_revision",
        "attempt_grade_revision_conflict",
        "attempt_result_propagation",
        "challenge_progress",
        "outbox_event",
        "practical_content_receipt",
        "practical_attempt_event_receipt",
        "attempt_liquidation_rejection",
        "attempt_liquidation_confirmation",
        "attempt_ai_evaluation",
        "student_daily_streak_claim",
        "attempt_criterion_score",
        "challenge_copy_operation"
    };

    static final PostgresTestDatabase DATABASE = PostgresTestDatabase.forClass(FlywayMigrationTest.class);

    @DynamicPropertySource
    static void datasourceProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", DATABASE::getJdbcUrl);
        registry.add("spring.datasource.username", DATABASE::getUsername);
        registry.add("spring.datasource.password", DATABASE::getPassword);
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        registry.add("spring.jpa.database-platform", () -> "org.hibernate.dialect.PostgreSQLDialect");
        registry.add("spring.flyway.enabled", () -> "true");
    }

    @Test
    void startsAgainstAnEmptyDatabaseAndCreatesTheCompleteSchema(
        @Autowired DataSource dataSource,
        @Autowired Flyway flyway
    ) throws Exception {
        try (Connection connection = dataSource.getConnection()) {
            for (String table : EXPECTED_TABLES) {
                assertThat(tableExists(connection, table))
                    .as("table '%s' created by migrations", table)
                    .isTrue();
            }
            assertThat(columnExists(connection, "attempt", "practical_content_id")).isFalse();
            assertThat(columnExists(connection, "practical_content_receipt", "content_id")).isFalse();
            assertThat(columnExists(connection, "attempt", "is_practical")).isFalse();
            assertThat(columnExists(connection, "attempt", "node_id"))
                .as("node published as id_node in the closure event (V24)")
                .isTrue();
            for (String table : List.of("challenge", "attempt", "challenge_progress", "outbox_event")) {
                assertThat(columnExists(connection, table, "organization_id"))
                    .as("V82 restores organization_id on %s", table)
                    .isTrue();
            }
            assertThat(columnExists(connection, "outbox_event", "message_key"))
                .as("Kafka key of closure events (V24)")
                .isTrue();
            assertThat(columnExists(connection, "attempt_liquidation_rejection", "closure_event_id"))
                .as("rejected Motor closure correlation (V27)")
                .isTrue();
            assertThat(columnExists(connection, "attempt_liquidation_confirmation", "closure_event_id"))
                .as("confirmed Motor closure correlation (V33)")
                .isTrue();
            assertThat(columnExists(connection, "attempt", "item_effects"))
                .as("equipped item effects (V31)")
                .isTrue();
            assertThat(columnExists(connection, "attempt", "counts_toward_budget"))
                .as("asynchronous practical budget marker (V51)")
                .isTrue();
            assertThat(columnExists(connection, "attempt", "provisioning_requested_at"))
                .as("asynchronous provisioning request time (V51)")
                .isTrue();
            assertThat(columnExists(connection, "attempt", "reservation_confirmed_at"))
                .as("accounting reservation confirmation time (V51)")
                .isTrue();
            assertThat(columnExists(connection, "attempt", "workspace_deadline"))
                .as("Tema 05 workspace deadline (V51)")
                .isTrue();
            assertThat(columnExists(connection, "attempt", "items_declined"))
                .as("student choice to start without items, frozen on the attempt (V93, issue #407)")
                .isTrue();
            assertThat(columnExists(connection, "attempt", "tutor_enabled"))
                .as("frozen practical tutor flag, null when legacy or unfrozen (V97)")
                .isTrue();
            assertThat(tableExists(connection, "challenge_course_assignment")).isFalse();
            assertThat(columnExists(connection, "challenge", "scheduled_publication_at")).isFalse();
            assertThat(tableExists(connection, "challenge_comment")).isFalse();
            assertThat(tableExists(connection, "challenge_copy_operation")).isTrue();
            assertThat(columnExists(connection, "challenge_copy_operation", "destination_course_cohort_id"))
                    .as("F-07 copy journal destination cohort")
                    .isTrue();
            for (String provenance : List.of("source_challenge_id", "source_version", "source_author_id")) {
                assertThat(columnExists(connection, "challenge", provenance))
                        .as("copy provenance challenge.%s (V153)", provenance)
                        .isTrue();
            }
            for (String retired : List.of("sharing_id", "shared_at", "shared_version_id",
                    "shared_content_id", "shared_content_revision",
                    "catalog_visibility")) {
                assertThat(columnExists(connection, "challenge", retired))
                        .as("retired marketplace column challenge.%s dropped by V151", retired)
                        .isFalse();
            }
        }

        assertThat(flyway.info().applied())
            .filteredOn(migration -> migration.getVersion() != null)
            .extracting(migration -> migration.getVersion().getVersion())
            .containsSubsequence("78", "80", "81", "82", "83");
        assertThat(flyway.info().pending()).isEmpty();
    }

    @Test
    void freshOrganizationSchemaRequiresAnExplicitOrganizationWithoutDefaults() throws Exception {
        String schema = "organization_scope_" + UUID.randomUUID().toString().replace("-", "");
        Flyway freshFlyway = Flyway.configure()
                .dataSource(DATABASE.getJdbcUrl(), DATABASE.getUsername(), DATABASE.getPassword())
                .locations("classpath:db/migration")
                .schemas(schema)
                .load();
        freshFlyway.migrate();

        try (Connection connection = DriverManager.getConnection(
                DATABASE.getJdbcUrl(), DATABASE.getUsername(), DATABASE.getPassword())) {
            connection.setSchema(schema);
            JdbcTemplate freshJdbc = new JdbcTemplate(new SingleConnectionDataSource(connection, true));
            for (String table : List.of("challenge", "attempt", "challenge_progress", "outbox_event")) {
                var column = freshJdbc.queryForMap("SELECT is_nullable, column_default FROM information_schema.columns "
                        + "WHERE table_schema = current_schema() AND table_name = ? AND column_name = 'organization_id'",
                        table);
                assertThat(column.get("is_nullable")).as("%s.organization_id is required", table).isEqualTo("NO");
                assertThat(column.get("column_default")).as("%s.organization_id has no default", table).isNull();
            }

            assertThatThrownBy(() -> freshJdbc.update("INSERT INTO challenge "
                    + "(id, author_id, type, status, current_version, created_by, created_at) "
                    + "VALUES (?, ?, 'THEORETICAL', 'DRAFT', 1, ?, now())",
                    UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID()))
                    .isInstanceOf(DataIntegrityViolationException.class);
        }
    }

    @Test
    void persistsEntitiesWithTheMigratedSchema(
        @Autowired ChallengeRepository challengeRepository,
        @Autowired ChallengeVersionRepository versionRepository,
        @Autowired PracticalContentReceiptRepository receiptRepository,
        @Autowired PracticalAttemptEventReceiptRepository eventReceiptRepository,
        @Autowired AttemptRepository attemptRepository,
        @Autowired OutboxEventRepository outboxRepository,
        @Autowired AttemptLiquidationRejectionRepository rejectionRepository
    ) {
        var challengeId = UUID.randomUUID();
        var authorId = UUID.randomUUID();
        var now = LocalDateTime.now();
        var versionId = UUID.randomUUID();

        challengeRepository.saveAndFlush(ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
            .id(challengeId)
            .authorId(authorId)
            .type(ChallengeType.PRACTICAL)
            .status(ChallengeStatus.DRAFT)
            .createdBy(authorId)
            .createdAt(now)
            .build());

        versionRepository.saveAndFlush(ChallengeVersionEntity.builder()
            .id(versionId)
            .challengeId(challengeId)
            .versionNumber(1)
            .title("Initial version")
            .difficulty(ChallengeDifficulty.BASIC)
            // Campos academicos de V4 (G09-HU05): retries/threshold NOT NULL; mandatory nullable since V43 (G09-HU39).
            .retries(5)
            .approvalThreshold(60)
            .mandatory(true)
            .createdBy(authorId)
            .createdAt(now)
            .build());

        assertThat(versionRepository.findById(versionId).orElseThrow().getRetries()).isEqualTo(5);

        var agnosticId = UUID.randomUUID();
        versionRepository.saveAndFlush(ChallengeVersionEntity.builder()
            .id(agnosticId)
            .challengeId(challengeId)
            .versionNumber(2)
            .title("Agnostic version")
            .difficulty(ChallengeDifficulty.BASIC)
            .retries(2)
            .approvalThreshold(60)
            .mandatory(null)
            .dueDate(null)
            .createdBy(authorId)
            .createdAt(now)
            .build());

        assertThat(versionRepository.findById(agnosticId).orElseThrow().getMandatory()).isNull();

        receiptRepository.saveAndFlush(new PracticalContentReceiptEntity(
            challengeId, UUID.randomUUID(), now));
        var remotelyConfirmed = UUID.randomUUID();
        receiptRepository.saveAndFlush(new PracticalContentReceiptEntity(remotelyConfirmed, null, now));
        assertThat(receiptRepository.findById(remotelyConfirmed)).hasValueSatisfying(receipt ->
            assertThat(receipt.getEventId()).isNull());

        AttemptEntity pending = attemptRepository.saveAndFlush(AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
            .id(UUID.randomUUID())
            .studentId(UUID.randomUUID())
            .challengeId(challengeId)
            .challengeVersionId(versionId)
            .courseId(UUID.randomUUID())
            .category(ChallengeCategory.NORMAL)
            .status(AttemptStatus.PROVISIONING)
            .createdBy(authorId)
            .createdAt(now)
            .build());
        assertThat(attemptRepository.findById(pending.getId())).isPresent();
        var eventId = UUID.randomUUID();
        eventReceiptRepository.saveAndFlush(new PracticalAttemptEventReceiptEntity(
            eventId, pending.getId(), "CHALLENGE_CORRECTED", false, "ERROR", null));
        assertThat(eventReceiptRepository.findById(eventId)).isPresent();

        var closureEventId = UUID.randomUUID();
        outboxRepository.saveAndFlush(OutboxEventEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
            .id(closureEventId)
            .aggregateType("Attempt")
            .aggregateId(pending.getId())
            .eventType("CHALLENGE_COMPLETED")
            .payload("{}")
            .status(OutboxEventStatus.PENDING)
            .createdBy(authorId)
            .createdAt(now)
            .build());
        var rejectionEventId = UUID.randomUUID();
        rejectionRepository.saveAndFlush(new AttemptLiquidationRejectionEntity(
            rejectionEventId, closureEventId, pending.getId(), "INVALID_PAYLOAD",
            "[\"resources\"]", Instant.now()));
        assertThat(rejectionRepository.findByAttemptIdOrderByReceivedAtDesc(pending.getId()))
            .singleElement()
            .satisfies(rejection -> {
                assertThat(rejection.getEventId()).isEqualTo(rejectionEventId);
                assertThat(rejection.getClosureEventId()).isEqualTo(closureEventId);
                assertThat(rejection.getReason()).isEqualTo("INVALID_PAYLOAD");
                assertThat(rejection.getInvalidFields()).isEqualTo("[\"resources\"]");
            });
    }

    @Test
    void persistsAccountingFactorsAndFractionalCoinBoosts(
        @Autowired ChallengeRepository challenges,
        @Autowired ChallengeVersionRepository versions,
        @Autowired AttemptRepository attempts,
        @Autowired AttemptExperienceModifierRepository modifiers,
        @Autowired JdbcTemplate jdbc
    ) {
        UUID challengeId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        UUID attemptId = UUID.randomUUID();
        UUID actor = UUID.randomUUID();
        var item = new ReservedItemSnapshot(UUID.randomUUID(), "BOOST_COINS", new BigDecimal("2.75"));
        challenges.saveAndFlush(ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(challengeId).authorId(actor).type(ChallengeType.THEORETICAL).status(ChallengeStatus.DRAFT)
                .createdBy(actor).createdAt(LocalDateTime.now()).build());
        versions.saveAndFlush(ChallengeVersionEntity.builder().id(versionId).challengeId(challengeId)
                .versionNumber(1).title("Accounting factors").difficulty(ChallengeDifficulty.BASIC)
                .retries(1).approvalThreshold(60).mandatory(false)
                .createdBy(actor).createdAt(LocalDateTime.now()).build());
        attempts.saveAndFlush(AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId).studentId(actor).challengeId(challengeId).challengeVersionId(versionId)
                .courseId(UUID.randomUUID()).category(ChallengeCategory.NORMAL).status(AttemptStatus.COMPLETED)
                .coins(new BigDecimal("137.50")).experience(100).reservedItemSnapshot(List.of(item))
                .createdBy(actor).createdAt(LocalDateTime.now()).build());
        modifiers.saveAndFlush(AttemptExperienceModifierEntity.builder()
                .id(UUID.randomUUID()).attemptId(attemptId).position(0).type("ITEM_COINS_BOOST")
                .effect("BOOST_COINS").multiplier(item.multiplier()).bonusXp(0)
                .bonusCoins(new BigDecimal("87.50")).build());
        modifiers.saveAndFlush(AttemptExperienceModifierEntity.builder()
                .id(UUID.randomUUID()).attemptId(attemptId).position(1).type("DAILY_GOAL")
                .streakLength(1).bonusXp(10).bonusCoins(new BigDecimal("20.00")).build());

        assertThat(attempts.findById(attemptId).orElseThrow().getReservedItemSnapshot()).containsExactly(item);
        assertThat(modifiers.findByAttemptIdOrderByPosition(attemptId))
                .extracting(AttemptExperienceModifierEntity::getBonusCoins)
                .containsExactly(new BigDecimal("87.50"), new BigDecimal("20.00"));
        assertThat(jdbc.queryForObject("SELECT column_default FROM information_schema.columns "
                + "WHERE table_schema = current_schema() AND table_name = 'attempt' "
                + "AND column_name = 'reserved_item_snapshot'", String.class)).isNull();
        assertThatThrownBy(() -> modifiers.saveAndFlush(AttemptExperienceModifierEntity.builder()
                .id(UUID.randomUUID()).attemptId(attemptId).position(2).type("ITEM_COINS_BOOST")
                .effect("BOOST_COINS").multiplier(item.multiplier()).bonusXp(1)
                .bonusCoins(new BigDecimal("87.50")).build()))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void persistsTheLargestCoinAwardTheAccountingContractAllows(
        @Autowired ChallengeRepository challenges,
        @Autowired ChallengeVersionRepository versions,
        @Autowired AttemptRepository attempts,
        @Autowired AttemptGradeRevisionRepository gradeRevisions
    ) {
        // 100000 is the largest configured coin award and 9999.99 the largest Accounting factor.
        BigDecimal maximum = new BigDecimal("999999000.00");
        UUID challengeId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        UUID attemptId = UUID.randomUUID();
        UUID actor = UUID.randomUUID();
        LocalDateTime now = LocalDateTime.now();
        challenges.saveAndFlush(ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(challengeId).authorId(actor).type(ChallengeType.THEORETICAL).status(ChallengeStatus.DRAFT)
                .createdBy(actor).createdAt(now).build());
        versions.saveAndFlush(ChallengeVersionEntity.builder().id(versionId).challengeId(challengeId)
                .versionNumber(1).title("Accounting ceiling").difficulty(ChallengeDifficulty.BASIC)
                .retries(1).approvalThreshold(60).mandatory(false)
                .createdBy(actor).createdAt(now).build());
        attempts.saveAndFlush(AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId).studentId(actor).challengeId(challengeId).challengeVersionId(versionId)
                .courseId(UUID.randomUUID()).category(ChallengeCategory.NORMAL).status(AttemptStatus.COMPLETED)
                .coins(maximum).experience(0).reservedItemSnapshot(List.of(new ReservedItemSnapshot(
                        UUID.randomUUID(), "BOOST_COINS", new BigDecimal("9999.99"))))
                .createdBy(actor).createdAt(now).build());
        gradeRevisions.saveAndFlush(AttemptGradeRevisionEntity.builder().id(UUID.randomUUID())
                .attemptId(attemptId).source("MANUAL").sourceRevision(2)
                .sourceAuditId(UUID.randomUUID().toString()).quality(new BigDecimal("100.00"))
                .previousCoins(maximum).proposedCoins(maximum)
                .receivedAt(Instant.now()).applicationStatus("RECEIVED").build());

        assertThat(attempts.findById(attemptId).orElseThrow().getCoins()).isEqualByComparingTo(maximum);
        assertThat(gradeRevisions.findByAttemptIdOrderBySourceRevisionAsc(attemptId))
                .singleElement()
                .satisfies(revision -> {
                    assertThat(revision.getPreviousCoins()).isEqualByComparingTo(maximum);
                    assertThat(revision.getProposedCoins()).isEqualByComparingTo(maximum);
                });
    }

    @Test
    void gradeRevisionSchemaRejectsASecondSourceRevision(
        @Autowired ChallengeRepository challengeRepository,
        @Autowired ChallengeVersionRepository versionRepository,
        @Autowired AttemptRepository attemptRepository,
        @Autowired AttemptGradeRevisionRepository gradeRevisions
    ) {
        UUID challengeId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        UUID actorId = UUID.randomUUID();
        UUID attemptId = UUID.randomUUID();
        LocalDateTime now = LocalDateTime.now();
        challengeRepository.saveAndFlush(ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(challengeId).authorId(actorId)
            .type(ChallengeType.THEORETICAL).status(ChallengeStatus.DRAFT)
            .createdBy(actorId).createdAt(now).build());
        versionRepository.saveAndFlush(ChallengeVersionEntity.builder().id(versionId).challengeId(challengeId)
            .versionNumber(1).title("Historical grade").difficulty(ChallengeDifficulty.BASIC)
            .retries(1).approvalThreshold(60).mandatory(false).createdBy(actorId).createdAt(now).build());
        attemptRepository.saveAndFlush(AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(attemptId).studentId(actorId)
            .challengeId(challengeId).challengeVersionId(versionId).courseId(UUID.randomUUID())
            .category(ChallengeCategory.NORMAL).status(AttemptStatus.COMPLETED)
            .createdBy(actorId).createdAt(now).build());

        String sharedAuditId = UUID.randomUUID().toString();
        gradeRevisions.saveAndFlush(AttemptGradeRevisionEntity.builder().id(UUID.randomUUID())
            .attemptId(attemptId).source("THEORETICAL").sourceRevision(2)
            .sourceAuditId(sharedAuditId).quality(new BigDecimal("81.00"))
            .receivedAt(Instant.now()).applicationStatus("RECEIVED").build());

        UUID secondAttemptId = UUID.randomUUID();
        attemptRepository.saveAndFlush(AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(secondAttemptId).studentId(actorId)
            .challengeId(challengeId).challengeVersionId(versionId).courseId(UUID.randomUUID())
            .category(ChallengeCategory.NORMAL).status(AttemptStatus.COMPLETED)
            .createdBy(actorId).createdAt(now).build());
        gradeRevisions.saveAndFlush(AttemptGradeRevisionEntity.builder().id(UUID.randomUUID())
            .attemptId(secondAttemptId).source("THEORETICAL").sourceRevision(2)
            .sourceAuditId(sharedAuditId).quality(new BigDecimal("1000.00"))
            .receivedAt(Instant.now()).applicationStatus("RECEIVED").build());

        assertThatThrownBy(() -> gradeRevisions.saveAndFlush(AttemptGradeRevisionEntity.builder()
            .id(UUID.randomUUID()).attemptId(attemptId).source("THEORETICAL").sourceRevision(2)
            .sourceAuditId(UUID.randomUUID().toString()).quality(new BigDecimal("82.00"))
            .receivedAt(Instant.now()).applicationStatus("RECEIVED").build()))
            .isInstanceOf(DataIntegrityViolationException.class);
        assertThat(gradeRevisions.findByAttemptIdOrderBySourceRevisionAsc(attemptId)).hasSize(1);
        assertThat(gradeRevisions.findByAttemptIdOrderBySourceRevisionAsc(secondAttemptId)).hasSize(1);
        assertThatThrownBy(() -> gradeRevisions.saveAndFlush(AttemptGradeRevisionEntity.builder()
            .id(UUID.randomUUID()).attemptId(attemptId).source("THEORETICAL").sourceRevision(1)
            .sourceAuditId(UUID.randomUUID().toString()).quality(new BigDecimal("80.00"))
            .receivedAt(Instant.now()).applicationStatus("RECEIVED").build()))
            .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void persistsCriterionScoresWithExactPrecisionAndRejectsInvalidRows(
        @Autowired ChallengeRepository challengeRepository,
        @Autowired ChallengeVersionRepository versionRepository,
        @Autowired AttemptRepository attemptRepository,
        @Autowired AttemptCriterionScoreRepository criterionScores
    ) {
        UUID challengeId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        UUID actorId = UUID.randomUUID();
        UUID attemptId = UUID.randomUUID();
        LocalDateTime now = LocalDateTime.now();
        challengeRepository.saveAndFlush(ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(challengeId).authorId(actorId)
            .type(ChallengeType.PRACTICAL).status(ChallengeStatus.DRAFT)
            .createdBy(actorId).createdAt(now).build());
        versionRepository.saveAndFlush(ChallengeVersionEntity.builder().id(versionId).challengeId(challengeId)
            .versionNumber(1).title("Practical rubric").difficulty(ChallengeDifficulty.BASIC)
            .retries(1).approvalThreshold(60).mandatory(false).createdBy(actorId).createdAt(now).build());
        attemptRepository.saveAndFlush(AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(attemptId).studentId(actorId)
            .challengeId(challengeId).challengeVersionId(versionId).courseId(UUID.randomUUID())
            .category(ChallengeCategory.NORMAL).status(AttemptStatus.COMPLETED)
            .createdBy(actorId).createdAt(now).build());

        BigDecimal weight = new BigDecimal("33.335");
        BigDecimal score = new BigDecimal("50");
        BigDecimal contribution = new BigDecimal("16.6675");

        criterionScores.saveAndFlush(AttemptCriterionScoreEntity.builder()
            .id(UUID.randomUUID()).attemptId(attemptId).criterionId("functional_correctness")
            .label("Funciona").description("Pruebas automaticas de tu codigo.")
            .source(CriterionSource.DETERMINISTIC).weight(weight).effectiveWeight(weight)
            .notApplicable(false).minimum(new BigDecimal("60")).minimumMet(true)
            .score(score).contribution(contribution).feedback("7 de 14 casos fallan.").build());
        criterionScores.saveAndFlush(AttemptCriterionScoreEntity.builder()
            .id(UUID.randomUUID()).attemptId(attemptId).criterionId("code_quality")
            .label(null).weight(new BigDecimal("66.665")).score(score)
            .contribution(new BigDecimal("33.3325")).build());

        List<AttemptCriterionScoreEntity> stored =
            criterionScores.findByAttemptIdOrderByCriterionId(attemptId);
        assertThat(stored).extracting(AttemptCriterionScoreEntity::getCriterionId)
            .containsExactly("code_quality", "functional_correctness");
        assertThat(stored.get(1).getWeight()).isEqualByComparingTo(weight);
        assertThat(stored.get(1).getScore()).isEqualByComparingTo(score);
        assertThat(stored.get(1).getContribution()).isEqualByComparingTo(contribution);
        assertThat(stored.get(1).getDescription()).isEqualTo("Pruebas automaticas de tu codigo.");
        assertThat(stored.get(1).getSource()).isEqualTo(CriterionSource.DETERMINISTIC);
        assertThat(stored.get(1).getEffectiveWeight()).isEqualByComparingTo(weight);
        assertThat(stored.get(1).getNotApplicable()).isFalse();
        assertThat(stored.get(1).getMinimum()).isEqualByComparingTo("60");
        assertThat(stored.get(1).getMinimumMet()).isTrue();
        assertThat(stored.get(1).getFeedback()).isEqualTo("7 de 14 casos fallan.");
        assertThat(stored.getFirst().getNotApplicable()).isFalse();
        assertThat(stored.getFirst().getSource()).isNull();
        assertThat(stored.get(1).getCreatedAt()).isNotNull();
        assertThat(criterionScores.existsByAttemptId(attemptId)).isTrue();
        assertThat(stored.stream().map(AttemptCriterionScoreEntity::getContribution)
            .reduce(BigDecimal.ZERO, BigDecimal::add)).isEqualByComparingTo("50.0000");

        assertThatThrownBy(() -> criterionScores.saveAndFlush(AttemptCriterionScoreEntity.builder()
            .id(UUID.randomUUID()).attemptId(attemptId).criterionId("functional_correctness")
            .weight(new BigDecimal("10")).score(new BigDecimal("90"))
            .contribution(new BigDecimal("9")).build()))
            .as("uq_attempt_criterion_score")
            .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> criterionScores.saveAndFlush(AttemptCriterionScoreEntity.builder()
            .id(UUID.randomUUID()).attemptId(attemptId).criterionId("x".repeat(101))
            .weight(new BigDecimal("10")).score(new BigDecimal("90"))
            .contribution(new BigDecimal("9")).build()))
            .as("criterion_id VARCHAR(100)")
            .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> criterionScores.saveAndFlush(AttemptCriterionScoreEntity.builder()
            .id(UUID.randomUUID()).attemptId(attemptId).criterionId("long_label")
            .label("x".repeat(256)).weight(new BigDecimal("10")).score(new BigDecimal("90"))
            .contribution(new BigDecimal("9")).build()))
            .as("label VARCHAR(255)")
            .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> criterionScores.saveAndFlush(AttemptCriterionScoreEntity.builder()
            .id(UUID.randomUUID()).attemptId(attemptId).criterionId("zero_weight")
            .weight(BigDecimal.ZERO).score(new BigDecimal("90"))
            .contribution(BigDecimal.ZERO).build()))
            .as("chk_attempt_criterion_score_weight")
            .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> criterionScores.saveAndFlush(AttemptCriterionScoreEntity.builder()
            .id(UUID.randomUUID()).attemptId(attemptId).criterionId("above_scale")
            .weight(new BigDecimal("10")).score(new BigDecimal("101"))
            .contribution(new BigDecimal("10.1")).build()))
            .as("chk_attempt_criterion_score_score")
            .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> criterionScores.saveAndFlush(AttemptCriterionScoreEntity.builder()
            .id(UUID.randomUUID()).attemptId(attemptId).criterionId("negative_contribution")
            .weight(new BigDecimal("10")).score(new BigDecimal("90"))
            .contribution(new BigDecimal("-9")).build()))
            .as("chk_attempt_criterion_score_contribution")
            .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void removesPopulatedCourseAssignmentsAndSchedulesWithoutDeletingChallenges() throws Exception {
        String schema = "pr131_removal";
        Flyway previous = Flyway.configure()
                .dataSource(DATABASE.getJdbcUrl(), DATABASE.getUsername(), DATABASE.getPassword())
                .schemas(schema).target("35").load();
        previous.migrate();

        try (Connection connection = DriverManager.getConnection(
                DATABASE.getJdbcUrl(), DATABASE.getUsername(), DATABASE.getPassword())) {
            connection.setSchema(schema);
            JdbcTemplate jdbc = new JdbcTemplate(new SingleConnectionDataSource(connection, true));
            UUID challengeId = UUID.randomUUID();
            UUID authorId = UUID.randomUUID();
            jdbc.update("INSERT INTO challenge (id, author_id, type, status, current_version, created_by, "
                    + "scheduled_publication_at) VALUES (?, ?, 'THEORETICAL', 'DRAFT', 1, ?, now())",
                    challengeId, authorId, authorId);
            jdbc.update("INSERT INTO challenge_course_assignment (id, challenge_id, course_id, created_by) "
                    + "VALUES (?, ?, ?, ?)", UUID.randomUUID(), challengeId, UUID.randomUUID(), authorId);
            jdbc.update("INSERT INTO challenge_version (id, challenge_id, version_number, title, difficulty, "
                    + "created_by, visible_before_open, results_visibility) "
                    + "VALUES (?, ?, 1, 'Retained version', 'BASIC', ?, false, 'AFTER_CLOSE')",
                    UUID.randomUUID(), challengeId, authorId);

            Flyway current = Flyway.configure()
                    .dataSource(DATABASE.getJdbcUrl(), DATABASE.getUsername(), DATABASE.getPassword())
                    .schemas(schema).target("77").load();
            assertThat(current.migrate().migrationsExecuted).isPositive();
            assertThat(current.info().current().getVersion().getVersion()).isEqualTo("77");
            assertThat(jdbc.queryForObject("SELECT to_regclass('challenge_course_assignment')", String.class)).isNull();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM information_schema.columns "
                    + "WHERE table_schema = ? AND table_name = 'challenge' AND column_name = 'scheduled_publication_at'",
                    Integer.class, schema)).isZero();
            assertThat(jdbc.queryForObject("SELECT status FROM challenge WHERE id = ?", String.class, challengeId))
                    .isEqualTo("DRAFT");
            assertThat(jdbc.queryForObject("SELECT author_id FROM challenge WHERE id = ?", UUID.class, challengeId))
                    .isEqualTo(authorId);
            assertThat(jdbc.queryForObject("SELECT title FROM challenge_version WHERE challenge_id = ?",
                    String.class, challengeId)).isEqualTo("Retained version");
            assertThat(jdbc.queryForObject("SELECT results_visibility FROM challenge_version WHERE challenge_id = ?",
                    String.class, challengeId)).isEqualTo("AFTER_CLOSE");

            jdbc.update("DELETE FROM challenge_version WHERE challenge_id = ?", challengeId);
            jdbc.update("DELETE FROM challenge WHERE id = ?", challengeId);
            Flyway seeded = Flyway.configure()
                    .dataSource(DATABASE.getJdbcUrl(), DATABASE.getUsername(), DATABASE.getPassword())
                    .schemas(schema).locations("classpath:db/migration", "classpath:db/seed")
                    .placeholders(Map.of("dev_organization_id", TestOrganizations.TEST_ORGANIZATION_ID)).load();
            assertThat(seeded.migrate().migrationsExecuted).isPositive();
            assertThat(columnExists(connection, "challenge", "organization_id")).isTrue();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM challenge WHERE id = ?", Integer.class, challengeId))
                    .isZero();
        }
    }

    @Test
    void keepsOneIndexPerUniqueKeyOfProgressAndResults(@Autowired JdbcTemplate jdbc) {
        assertThat(indexesOf(jdbc, "challenge_progress"))
            .as("V40 drops the copy; the unique constraint of V11 keeps its index")
            .contains("uq_challenge_progress_student_challenge_course")
            .doesNotContain("idx_challenge_progress_student_challenge_course");
        assertThat(indexDefinition(jdbc, "uq_challenge_progress_student_challenge_course"))
            .contains("UNIQUE").contains("(student_id, challenge_id, course_id)");

        assertThat(indexesOf(jdbc, "attempt_result"))
            .as("V40 drops the copy; the unique constraint of V10 keeps its index")
            .contains("uq_attempt_result_attempt_id")
            .doesNotContain("idx_attempt_result_attempt_id");
        assertThat(indexDefinition(jdbc, "uq_attempt_result_attempt_id"))
            .contains("UNIQUE").contains("(attempt_id)");
    }

    @Test
    void itemsDeclinedIsNeverNullAndKeepsExistingAttemptsWithTheirItems(@Autowired JdbcTemplate jdbc) {
        Map<String, Object> column = jdbc.queryForMap("SELECT is_nullable, column_default, data_type "
                + "FROM information_schema.columns WHERE table_name = 'attempt' AND column_name = 'items_declined' "
                + "AND table_schema = current_schema()");

        assertThat(column.get("data_type")).isEqualTo("boolean");
        assertThat(column.get("is_nullable")).as("a missing choice must never read as unknown").isEqualTo("NO");
        assertThat(String.valueOf(column.get("column_default")))
                .as("V93 keeps every attempt opened before issue #407 with its items")
                .isEqualTo("false");
    }

    @Test
    void restartingTheServiceDoesNotReapplyMigrations(@Autowired Flyway flyway) {
        var firstRun = flyway.info().applied().length;

        var secondResult = flyway.migrate();

        assertThat(secondResult.migrationsExecuted).isZero();
        assertThat(flyway.info().applied().length).isEqualTo(firstRun);
    }

    @Test
    void createsChallengeCreationIdempotencySchemaAndItsPrimaryKey(@Autowired JdbcTemplate jdbc) {
        assertThat(jdbc.queryForObject("SELECT to_regclass('challenge_creation_idempotency')", String.class))
                .isEqualTo("challenge_creation_idempotency");
        assertThat(jdbc.queryForList("SELECT column_name FROM information_schema.columns "
                + "WHERE table_name = 'challenge_creation_idempotency'", String.class))
                .contains("organization_id", "author_id", "idempotency_key", "request_fingerprint",
                        "challenge_id", "response_body", "created_at");
        assertThat(indexesOf(jdbc, "challenge_creation_idempotency"))
                .contains("ix_challenge_creation_idempotency_created_at");
        assertThat(jdbc.queryForList("SELECT a.attname FROM pg_constraint con "
                + "JOIN pg_class t ON t.oid = con.conrelid "
                + "JOIN unnest(con.conkey) WITH ORDINALITY AS k(attnum, position) ON true "
                + "JOIN pg_attribute a ON a.attrelid = t.oid AND a.attnum = k.attnum "
                + "WHERE con.conname = 'pk_challenge_creation_idempotency' AND con.contype = 'p' "
                + "AND t.relname = 'challenge_creation_idempotency' AND t.relnamespace = current_schema()::regnamespace "
                + "ORDER BY k.position", String.class))
                .containsExactly("organization_id", "author_id", "idempotency_key");
        String sql = "INSERT INTO challenge_creation_idempotency "
                + "(organization_id, author_id, idempotency_key, request_fingerprint) VALUES (?, ?, ?, ?)";
        UUID organization = UUID.randomUUID();
        UUID author = UUID.randomUUID();
        jdbc.update(sql, organization, author, "migration-key", "f".repeat(64));
        assertThatThrownBy(() -> jdbc.update(sql, organization, author, "migration-key", "f".repeat(64)))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void tutorEnabledIsNullableAndKeepsExistingAttemptsNull(@Autowired JdbcTemplate jdbc) throws Exception {
        Map<String, Object> column = jdbc.queryForMap("SELECT is_nullable, column_default, data_type "
                + "FROM information_schema.columns WHERE table_name = 'attempt' AND column_name = 'tutor_enabled' "
                + "AND table_schema = current_schema()");
        assertThat(column.get("data_type")).isEqualTo("boolean");
        assertThat(column.get("is_nullable")).as("legacy and unfrozen attempts keep NULL").isEqualTo("YES");
        assertThat(column.get("column_default")).isNull();

        String schema = "v97_tutor_upgrade_" + UUID.randomUUID().toString().replace("-", "");
        Flyway preV97 = Flyway.configure()
                .dataSource(DATABASE.getJdbcUrl(), DATABASE.getUsername(), DATABASE.getPassword())
                .schemas(schema).target("96").load();
        preV97.migrate();

        try (Connection connection = DriverManager.getConnection(
                DATABASE.getJdbcUrl(), DATABASE.getUsername(), DATABASE.getPassword())) {
            connection.setSchema(schema);
            JdbcTemplate upgradeJdbc = new JdbcTemplate(new SingleConnectionDataSource(connection, true));
            UUID challengeId = UUID.randomUUID();
            UUID versionId = UUID.randomUUID();
            UUID authorId = UUID.randomUUID();
            UUID attemptId = UUID.randomUUID();
            upgradeJdbc.update("INSERT INTO challenge (id, author_id, type, status, created_by, organization_id) "
                    + "VALUES (?, ?, 'PRACTICAL', 'PUBLISHED', ?, ?)",
                    challengeId, authorId, authorId, TestOrganizations.TEST_ORGANIZATION);
            upgradeJdbc.update("INSERT INTO challenge_version (id, challenge_id, version_number, title, "
                    + "difficulty, created_by) VALUES (?, ?, 1, 'Pre-V97 practical', 'BASIC', ?)",
                    versionId, challengeId, authorId);
            upgradeJdbc.update("INSERT INTO attempt (id, student_id, challenge_id, challenge_version_id, "
                    + "course_id, status, correction_idempotency_key, created_by, organization_id) "
                    + "VALUES (?, ?, ?, ?, ?, 'PROVISIONING', ?, ?, ?)",
                    attemptId, UUID.randomUUID(), challengeId, versionId, UUID.randomUUID(),
                    attemptId.toString(), authorId, TestOrganizations.TEST_ORGANIZATION);

            Flyway upgraded = Flyway.configure()
                    .dataSource(DATABASE.getJdbcUrl(), DATABASE.getUsername(), DATABASE.getPassword())
                    .schemas(schema).target("97").load();
            assertThat(upgraded.migrate().migrationsExecuted).isEqualTo(1);
            assertThat(upgradeJdbc.queryForObject(
                    "SELECT tutor_enabled FROM attempt WHERE id = ?", Boolean.class, attemptId)).isNull();
        }
    }

    private boolean columnExists(Connection connection, String tableName, String columnName) throws Exception {
        try (ResultSet resultSet = connection.getMetaData().getColumns(null, "public", tableName, columnName)) {
            return resultSet.next();
        }
    }

    private boolean tableExists(Connection connection, String tableName) throws Exception {
        try (ResultSet resultSet = connection.getMetaData().getTables(null, "public", tableName, null)) {
            return resultSet.next();
        }
    }

    private List<String> indexesOf(JdbcTemplate jdbc, String tableName) {
        return jdbc.queryForList(
            "SELECT indexname FROM pg_indexes WHERE schemaname = 'public' AND tablename = ?", String.class, tableName);
    }

    private String indexDefinition(JdbcTemplate jdbc, String indexName) {
        return jdbc.queryForObject(
            "SELECT indexdef FROM pg_indexes WHERE schemaname = 'public' AND indexname = ?", String.class, indexName);
    }
}
