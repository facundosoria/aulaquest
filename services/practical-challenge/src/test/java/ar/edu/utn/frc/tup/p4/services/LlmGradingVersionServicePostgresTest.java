package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.testsupport.SharedPostgresTestDatabase;

import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity;
import ar.edu.utn.frc.tup.p4.entities.GradingPlanSelectionEntity;
import ar.edu.utn.frc.tup.p4.entities.GradingPlanVersionEntity;
import ar.edu.utn.frc.tup.p4.entities.LanguageEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.entities.ProfileEntity;
import ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;

import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The real attempt insert against the Flyway-migrated PostgreSQL schema.
 *
 * <p>V69 required a legacy rubric for every LLM attempt and a Hibernate-created H2 schema could not
 * show the failure. V97 adds the durable {@code plan_owned} marker written in the same insert, so a
 * plan-owned model attempt is accepted while a legacy LLM attempt with neither a rubric nor a plan
 * is still rejected by {@code ck_attempt_llm_evaluator_rubric}.
 */
@Testcontainers(disabledWithoutDocker = true)
@DataJpaTest(properties = {
        "spring.jpa.hibernate.ddl-auto=validate",
        "spring.flyway.enabled=true",
        "spring.flyway.locations=classpath:db/migration",
        "spring.jpa.database-platform=org.hibernate.dialect.PostgreSQLDialect",
        "spring.jpa.show-sql=false",
        "spring.sql.init.mode=never",
        "spring.jpa.defer-datasource-initialization=false",
        "spring.datasource.driver-class-name=org.postgresql.Driver"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({LlmGradingVersionService.class, LlmGradingPromptReviewService.class,
        LlmGradingPromptApprovalService.class, GradingPlanActivation.class, GradingPlanPromptApprovals.class,
        ChallengeAccessPolicy.class, RequestTeachingMemberships.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@SuppressWarnings("PMD.CommentSize")
class LlmGradingVersionServicePostgresTest {

    @org.springframework.test.context.bean.override.mockito.MockitoBean
    private ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort memberships;

    /** Catalog identifier of the repository programming type the plans grade. */
    private static final String CHALLENGE_TYPE_ID = "java-algorithms-auto-tests-v1";

    /** The READY provisioning state of the challenge requires a template commit. */
    private static final String SHA = "a".repeat(40);

    private static final UUID TEST_ORGANIZATION_ID = UUID.fromString("7e570000-0000-4000-8000-000000000001");

    /** Strictly deterministic plan of a repository programming challenge. */
    private static final String PLAN_DOCUMENT = "{\"schema_version\":1,\"language\":\"JAVA\",\"passing_threshold\":70,"
            + "\"items\":[{\"item_id\":\"tests\",\"source\":\"DETERMINISTIC\",\"ref_type\":\"DIMENSION\","
            + "\"ref_id\":\"CORRECTNESS\",\"weight\":100,\"priority\":100,\"configuration\":{\"params\":{}}}],"
            + "\"instruction_sections\":[]}";

    private static final SharedPostgresTestDatabase POSTGRES =
            SharedPostgresTestDatabase.forTestClass(LlmGradingVersionServicePostgresTest.class);

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @Autowired
    private LlmGradingVersionService service;

    @Autowired
    private PracticalChallengeJpaRepository challenges;

    @Autowired
    private PlatformTransactionManager transactions;

    @Autowired
    private EntityManager em;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void aPlanOwnedAttemptIsInsertedOnTheMigratedSchemaWithoutTheLegacyRubric() {
        Fixture fixture = planOwnedFixture();

        AttemptEntity saved = service.persistNewAttempt(AttemptEntity.builder()
                .id(UUID.randomUUID().toString()).organizationId(TEST_ORGANIZATION_ID)
                .practicalChallenge(fixture.challenge())
                .creationDatetime(Instant.now()).provisioningStatus(ProvisioningStatus.PROVISIONING)
                .gradingMode("AUTOMATIC").build());

        Map<String, Object> row = jdbc.queryForMap("SELECT grading_evaluator, llm_grading_version_id, plan_owned "
                + "FROM attempts WHERE attempt_id = ?", saved.getId());
        assertThat(row).containsEntry("grading_evaluator", "LLM").containsEntry("plan_owned", true);
        assertThat(row.get("llm_grading_version_id"))
                .as("the plan owns the criteria, not a challenge-wide legacy rubric").isNull();
        assertThat(jdbc.queryForObject("SELECT plan_version_id FROM grading_plan_attempt_pins WHERE attempt_id = ?",
                UUID.class, saved.getId())).isEqualTo(fixture.planVersion());
    }

    @Test
    void aLegacyModelAttemptWithoutRubricOrPlanIsStillRejectedByTheMigratedConstraint() {
        String challenge = new TransactionTemplate(transactions).execute(transaction -> stagingChallenge());

        assertThatThrownBy(() -> jdbc.update("INSERT INTO attempts (attempt_id, practical_challenge_id,"
                + " repository_url, creation_datetime, grading_evaluator, organization_id) VALUES (?, ?,"
                + " 'https://example.invalid/attempt', now(), 'LLM', ?)", UUID.randomUUID().toString(), challenge,
                TEST_ORGANIZATION_ID))
                .as("V97 must not relax the legacy rubric invariant")
                .isInstanceOf(DataAccessException.class);
    }

    private Fixture planOwnedFixture() {
        return new TransactionTemplate(transactions).execute(transaction -> {
            String challengeId = stagingChallenge();
            UUID planVersionId = UUID.randomUUID();
            em.persist(new GradingPlanVersionEntity(planVersionId, challengeId, 1, PLAN_DOCUMENT,
                    "a".repeat(64), "teacher", "grading-plan-adapters-v1"));
            em.persist(new GradingPlanSelectionEntity(challengeId, planVersionId));
            em.flush();
            jdbc.update("UPDATE grading_plan_selections SET active_version_id = ? WHERE challenge_id = ?",
                    planVersionId, challengeId);
            return new Fixture(challenges.findById(challengeId).orElseThrow(), planVersionId);
        });
    }

    private String stagingChallenge() {
        PracticalChallengeEntity challenge = challenges.saveAndFlush(PracticalChallengeEntity.builder()
                .id(UUID.randomUUID().toString()).organizationId(TEST_ORGANIZATION_ID).challengeType(catalogType())
                .statement("Implement addition.").repositoryUrl("local://plan-owned-postgres")
                .userCreatorId("teacher").versionCommitSha(SHA)
                .creationDatetime(Instant.now()).version(1).build());
        return challenge.getId();
    }

    /**
     * Reuses the catalog rows other tests of this schema may already have written.
     * @return repository programming type whose language is JAVA
     */
    private ChallengeTypeEntity catalogType() {
        ChallengeTypeEntity existing = em.find(ChallengeTypeEntity.class, CHALLENGE_TYPE_ID);
        if (existing != null) {
            return existing;
        }
        LanguageEntity language = LanguageEntity.builder().id(UUID.randomUUID().toString()).name("JAVA").build();
        em.persist(language);
        ProfileEntity profile = ProfileEntity.builder().id(UUID.randomUUID().toString()).name("plan-owned-postgres")
                .language(language).version(1).active(true).build();
        em.persist(profile);
        ChallengeTypeEntity type = ChallengeTypeEntity.builder().id(CHALLENGE_TYPE_ID).profile(profile)
                .active(true).version(1).modificationDatetime(Instant.now()).build();
        em.persist(type);
        return type;
    }

    /** Challenge and active plan of one case. */
    private record Fixture(PracticalChallengeEntity challenge, UUID planVersion) { }
}
