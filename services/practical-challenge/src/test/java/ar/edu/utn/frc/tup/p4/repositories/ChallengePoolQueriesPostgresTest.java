package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.testsupport.SharedPostgresTestDatabase;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.ChallengePoolDrawEntity;
import ar.edu.utn.frc.tup.p4.entities.ChallengePoolDrawKey;
import ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity;
import ar.edu.utn.frc.tup.p4.entities.LanguageEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.entities.ProfileEntity;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Runs the variant-draw queries of the challenge and attempt repositories on PostgreSQL with the production
 * Flyway migrations. The queries use {@code coalesce}, enum parameters, grouped counts and a pessimistic lock,
 * which H2 may evaluate differently. Skipped when Docker is not available, like the other PostgreSQL tests.
 */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(properties = {"spring.jpa.hibernate.ddl-auto=validate", "spring.flyway.enabled=true",
        "spring.jpa.database-platform=org.hibernate.dialect.PostgreSQLDialect", "spring.sql.init.mode=never",
        "spring.jpa.defer-datasource-initialization=false", "spring.datasource.driver-class-name=org.postgresql.Driver",
        "spring.datasource.hikari.maximum-pool-size=3", "spring.jpa.show-sql=false", "eureka.client.enabled=false"})
@SuppressWarnings("PMD.CommentSize")
class ChallengePoolQueriesPostgresTest {

    private static final UUID ORGANIZATION_ID = UUID.fromString("7e570000-0000-4000-8000-000000000001");

    private static final SharedPostgresTestDatabase POSTGRES =
            SharedPostgresTestDatabase.forTestClass(ChallengePoolQueriesPostgresTest.class);

    @Autowired
    private PracticalChallengeJpaRepository challenges;

    @Autowired
    private AttemptJpaRepository attempts;

    @Autowired
    private LanguageJpaRepository languages;

    @Autowired
    private ProfileJpaRepository profiles;

    @Autowired
    private ChallengeTypeJpaRepository types;

    @Autowired
    private PlatformTransactionManager transactions;

    @Autowired
    private ChallengePoolDrawJpaRepository draws;

    @Autowired
    private JdbcTemplate jdbc;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    /** Pool base X (its Motor id is its own id), in cohort C and of type T, plus the rows around it. */
    private String x;
    private String cohort;
    private ChallengeTypeEntity type;
    private String v1;
    private String v2;
    private String v3;
    private String v4;
    private String y;

    @BeforeEach
    void seedScenario() {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        cohort = UUID.randomUUID().toString();
        type = catalogType(suffix);
        Instant now = Instant.now();

        // The base row: its id is the Motor challenge id, and its challengeId points to it too.
        x = UUID.randomUUID().toString();
        saveChallenge(x, x, cohort, ProvisioningStatus.READY, now.minusSeconds(5));
        // Two READY variants of X in the same cohort and type.
        v1 = UUID.randomUUID().toString();
        v2 = UUID.randomUUID().toString();
        saveChallenge(v1, x, cohort, ProvisioningStatus.READY, now.minusSeconds(4));
        saveChallenge(v2, x, cohort, ProvisioningStatus.READY, now.minusSeconds(3));
        // A variant still being provisioned, and a variant of X in another cohort.
        v3 = UUID.randomUUID().toString();
        v4 = UUID.randomUUID().toString();
        saveChallenge(v3, x, cohort, ProvisioningStatus.PROVISIONING, now.minusSeconds(2));
        saveChallenge(v4, x, UUID.randomUUID().toString(), ProvisioningStatus.READY, now.minusSeconds(1));
        // An unrelated challenge Y, eligible in every other respect.
        y = UUID.randomUUID().toString();
        saveChallenge(y, y, cohort, ProvisioningStatus.READY, now.minusSeconds(6));
    }

    @Test
    void findPoolCandidatesReturnsOnlyReadyRowsOfTheSamePoolCohortAndType() {
        List<String> candidates = challenges.findPoolCandidates(x, cohort, type.getId(),
                ProvisioningStatus.READY, ORGANIZATION_ID).stream().map(PracticalChallengeEntity::getId).toList();

        // X, V1 and V2 only: V3 is not READY, V4 is in another cohort and Y has another Motor id.
        assertThat(candidates).containsExactlyInAnyOrder(x, v1, v2);
    }

    @Test
    void findPoolRowsReturnsEveryRowSharingTheMotorIdRegardlessOfCohortStatusOrCreator() {
        // Definition: rows whose challengeId is X, or a legacy row with no challengeId and id X. No filter on
        // cohort, provisioning status or creator, so the base, V1, V2, V3 and V4 are returned, oldest first.
        // Y, whose challengeId is Y, is not part of the bag of X.
        List<String> rows = challenges.findPoolRows(x, ORGANIZATION_ID).stream().map(PracticalChallengeEntity::getId).toList();

        assertThat(rows).containsExactly(x, v1, v2, v3, v4);
    }

    @Test
    void countPoolRowsCountsEachPoolUnderItsMotorId() {
        Map<String, Long> counts = countsOf(List.of(x, y, UUID.randomUUID().toString()));

        assertThat(counts).containsExactlyInAnyOrderEntriesOf(Map.of(x, 5L, y, 1L));
    }

    @Test
    void poolQueriesNeverCrossTheOrganizationBoundary() {
        UUID foreign = UUID.fromString("7e570000-0000-4000-8000-0000000000ff");

        assertThat(challenges.findPoolCandidates(x, cohort, type.getId(), ProvisioningStatus.READY, foreign))
                .isEmpty();
        assertThat(challenges.findPoolRows(x, foreign)).isEmpty();
        assertThat(challenges.countPoolRows(List.of(x), foreign)).isEmpty();
    }

    @Test
    void aVariantWithoutAnOrganizationIsRejectedByTheDatabase() {
        PracticalChallengeEntity orphan = PracticalChallengeEntity.builder()
                .id(UUID.randomUUID().toString())
                .challengeId(x)
                .courseCohortId(cohort)
                .challengeType(type)
                .statement("Read two numbers and print their sum.")
                .repositoryUrl("https://github.com/org/challenge")
                .versionCommitSha("abc123")
                .userCreatorId("professor-1")
                .creationDatetime(Instant.now())
                .version(1)
                .provisioningStatus(ProvisioningStatus.READY)
                .build();

        assertThatThrownBy(() -> challenges.saveAndFlush(orphan))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void legacyRowWithoutChallengeIdBelongsToItsOwnPool() {
        String legacy = UUID.randomUUID().toString();
        saveChallenge(legacy, null, cohort, ProvisioningStatus.READY, Instant.now());

        assertThat(challenges.findPoolCandidates(legacy, cohort, type.getId(), ProvisioningStatus.READY, ORGANIZATION_ID)
                .stream().map(PracticalChallengeEntity::getId)).containsExactly(legacy);
        assertThat(challenges.findPoolRows(legacy, ORGANIZATION_ID).stream().map(PracticalChallengeEntity::getId))
                .containsExactly(legacy);
        assertThat(countsOf(List.of(legacy))).containsExactlyEntriesOf(Map.of(legacy, 1L));
    }

    @Test
    void findAttemptedChallengeIdsCountsOnlyNonFailedAttemptsOfTheStudent() {
        String student = "student-" + UUID.randomUUID();
        String otherStudent = "student-" + UUID.randomUUID();
        saveAttempt(student, v1, ProvisioningStatus.READY);
        saveAttempt(student, v1, ProvisioningStatus.PROVISIONING);
        saveAttempt(student, v2, ProvisioningStatus.FAILED);
        saveAttempt(otherStudent, x, ProvisioningStatus.READY);
        saveAttempt(otherStudent, v2, ProvisioningStatus.READY);

        assertThat(attempts.findAttemptedChallengeIds(student, List.of(x, v1, v2), ProvisioningStatus.FAILED))
                .containsExactly(v1);
        assertThat(attempts.findAttemptedChallengeIds(otherStudent, List.of(x, v1, v2), ProvisioningStatus.FAILED))
                .containsExactlyInAnyOrder(x, v2);
    }

    @Test
    void findByIdForUpdateRunsInsideATransactionAndReturnsTheRow() {
        TransactionTemplate transaction = new TransactionTemplate(transactions);

        Optional<PracticalChallengeEntity> locked = transaction.execute(status -> challenges.findByIdForUpdate(x));

        assertThat(locked).isPresent();
        assertThat(locked.orElseThrow().getId()).isEqualTo(x);
    }

    @Test
    void countChallengePoolDrawsCountsEachStudentOncePerVariant() {
        String first = "student-" + UUID.randomUUID();
        String second = "student-" + UUID.randomUUID();
        Instant now = Instant.now();
        draws.save(new ChallengePoolDrawEntity(new ChallengePoolDrawKey(v1, first), x, now));
        draws.save(new ChallengePoolDrawEntity(new ChallengePoolDrawKey(v1, second), x, now));
        draws.save(new ChallengePoolDrawEntity(new ChallengePoolDrawKey(v2, first), x, now));

        // V3 has no draws, so it is absent from the counts.
        Map<String, Long> counts = draws.countByVariantIds(List.of(v1, v2, v3)).stream()
                .collect(Collectors.toMap(row -> (String) row[0], row -> (Long) row[1]));

        assertThat(counts).containsExactlyInAnyOrderEntriesOf(Map.of(v1, 2L, v2, 1L));
    }

    @Test
    void challengePoolDrawsRejectASecondDrawOfTheSameVariantToTheSameStudent() {
        String student = "student-" + UUID.randomUUID();
        String insert = "insert into challenge_pool_draws (variant_id, motor_challenge_id, student_id, drawn_at) "
                + "values (?, ?, ?, ?)";
        Timestamp when = Timestamp.from(Instant.now());
        jdbc.update(insert, v1, x, student, when);

        assertThatThrownBy(() -> jdbc.update(insert, v1, x, student, when))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThat(draws.existsByKeyVariantIdAndKeyStudentId(v1, student)).isTrue();
        assertThat(draws.existsByKeyVariantIdAndKeyStudentId(v2, student)).isFalse();
    }

    private Map<String, Long> countsOf(List<String> motorIds) {
        return challenges.countPoolRows(motorIds, ORGANIZATION_ID).stream()
                .collect(Collectors.toMap(row -> (String) row[0], row -> (Long) row[1]));
    }

    private ChallengeTypeEntity catalogType(String suffix) {
        LanguageEntity language = languages.findById("java")
                .orElseGet(() -> languages.save(LanguageEntity.builder()
                        .id("java")
                        .name(ProgrammingLanguage.JAVA.name())
                        .build()));
        ProfileEntity profile = profiles.save(ProfileEntity.builder()
                .id("profile-" + suffix)
                .name("java-input-output")
                .language(language)
                .version(1)
                .active(true)
                .build());
        return types.save(ChallengeTypeEntity.builder()
                .id("pool-type-" + suffix)
                .profile(profile)
                .modificationDatetime(Instant.now())
                .version(1)
                .active(true)
                .allowMultifile(false)
                .build());
    }

    private void saveChallenge(String id, String motorId, String courseCohortId, ProvisioningStatus status,
            Instant createdAt) {
        challenges.save(PracticalChallengeEntity.builder()
                .id(id)
                .organizationId(ORGANIZATION_ID)
                .challengeId(motorId)
                .courseCohortId(courseCohortId)
                .challengeType(type)
                .statement("Read two numbers and print their sum.")
                .repositoryUrl("https://github.com/org/challenge")
                .versionCommitSha("abc123")
                .userCreatorId("professor-" + UUID.randomUUID())
                .creationDatetime(createdAt)
                .version(1)
                .provisioningStatus(status)
                .build());
    }

    private void saveAttempt(String studentId, String challengeRowId, ProvisioningStatus status) {
        PracticalChallengeEntity challenge = challenges.findById(challengeRowId).orElseThrow();
        attempts.save(AttemptEntity.builder()
                .id(UUID.randomUUID().toString())
                .organizationId(challenge.getOrganizationId())
                .practicalChallenge(challenge)
                .repositoryUrl("https://github.com/org/attempt")
                .authorLogin(studentId)
                .authorEmail(studentId + "@example.edu")
                .studentLegajo("12345678")
                .creationDatetime(Instant.now())
                .studentId(studentId)
                .courseCohortId(cohort)
                .provisioningStatus(status)
                .build());
    }
}
