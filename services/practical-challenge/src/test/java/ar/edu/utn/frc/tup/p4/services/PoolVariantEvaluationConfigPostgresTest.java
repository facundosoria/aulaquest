package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.testsupport.SharedPostgresTestDatabase;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort;
import ar.edu.utn.frc.tup.p4.engine.rubric.DefaultGradingRubric;
import ar.edu.utn.frc.tup.p4.engine.rubric.GradingRubricVersion;
import ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity;
import ar.edu.utn.frc.tup.p4.entities.GradingPlanLlmProjectionEntity;
import ar.edu.utn.frc.tup.p4.entities.GradingPlanSelectionEntity;
import ar.edu.utn.frc.tup.p4.entities.GradingPlanVersionEntity;
import ar.edu.utn.frc.tup.p4.entities.LanguageEntity;
import ar.edu.utn.frc.tup.p4.entities.LlmGradingPromptApprovalEntity;
import ar.edu.utn.frc.tup.p4.entities.LlmGradingVersionEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.entities.ProfileEntity;
import ar.edu.utn.frc.tup.p4.enums.GradingEvaluator;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Testcontainers;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The real variant configuration copy on the Flyway-migrated PostgreSQL schema: the composite foreign keys of the
 * rubrics, plans and prompt bindings, the plan and rubric uniqueness rules, and the evaluator check constraint.
 */
@Testcontainers(disabledWithoutDocker = true)
@DataJpaTest(properties = {
        "spring.jpa.hibernate.ddl-auto=validate",
        "spring.flyway.enabled=true",
        "spring.flyway.locations=classpath:db/migration",
        "spring.jpa.database-platform=org.hibernate.dialect.PostgreSQLDialect",
        "spring.datasource.hikari.maximum-pool-size=3", "spring.jpa.show-sql=false",
        "spring.sql.init.mode=never",
        "spring.jpa.defer-datasource-initialization=false",
        "spring.datasource.driver-class-name=org.postgresql.Driver"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({PoolVariantEvaluationConfigCopier.class, LlmGradingPromptApprovalService.class,
        LlmGradingPromptReviewService.class, GradingPlanPromptApprovals.class,
        ChallengeAccessPolicy.class, RequestTeachingMemberships.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@SuppressWarnings("PMD.CommentSize")
class PoolVariantEvaluationConfigPostgresTest {

    private static final UUID ORGANIZATION_ID = UUID.fromString("7e570000-0000-4000-8000-000000000001");

    /** Catalog identifier of the repository programming type. */
    private static final String CHALLENGE_TYPE_ID = "java-algorithms-auto-tests-v1";

    /** The READY provisioning state of the challenge requires a template commit. */
    private static final String SHA = "b".repeat(40);

    /** Approval instant of the base, which an inherited approval must keep. */
    private static final Instant APPROVED_AT = Instant.parse("2026-01-02T03:04:05Z");

    /** Codec of the stored rubric content, as the production writers use. */
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /** How the base's rubric approval is stored before the copy. */
    private enum Approval { CURRENT, STALE, NONE }

    @org.springframework.test.context.bean.override.mockito.MockitoBean
    private TeachingMembershipPort memberships;

    private static final SharedPostgresTestDatabase POSTGRES =
            SharedPostgresTestDatabase.forTestClass(PoolVariantEvaluationConfigPostgresTest.class);

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @Autowired
    private PoolVariantEvaluationConfigCopier copier;

    @Autowired
    private LlmGradingPromptApprovalService approvals;

    @Autowired
    private PracticalChallengeJpaRepository challenges;

    @Autowired
    private PlatformTransactionManager transactions;

    @Autowired
    private EntityManager em;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void aVariantGetsAClonedRubricPlanAndInheritedApprovalOnTheMigratedSchema() {
        Base base = new TransactionTemplate(transactions).execute(transaction -> configuredBase(Approval.CURRENT));

        String variant = copyToNewVariant(base.id());

        Map<String, Object> row = jdbc.queryForMap("SELECT grading_evaluator, llm_grading_version_id"
                + " FROM practical_challenges WHERE practical_challenge_id = ?", variant);
        assertThat(row).containsEntry("grading_evaluator", "LLM");
        UUID clonedRubric = (UUID) row.get("llm_grading_version_id");
        assertThat(clonedRubric).isNotEqualTo(base.rubric());
        assertThat(jdbc.queryForObject("SELECT version FROM llm_grading_versions WHERE llm_grading_version_id = ?",
                Integer.class, clonedRubric)).isEqualTo(1);
        assertThat(jdbc.queryForMap("SELECT approved_by, approved_at, inherited_from_llm_grading_version_id"
                + " FROM llm_grading_prompt_approvals WHERE llm_grading_version_id = ?", clonedRubric))
                .containsEntry("approved_by", "teacher-base")
                .containsEntry("inherited_from_llm_grading_version_id", base.rubric());
        assertThat(jdbc.queryForObject("SELECT approved_at FROM llm_grading_prompt_approvals"
                + " WHERE llm_grading_version_id = ?", java.sql.Timestamp.class, clonedRubric).toInstant())
                .isEqualTo(APPROVED_AT);
        assertThat(jdbc.queryForObject("SELECT llm_grading_version_id FROM grading_plan_llm_projections"
                + " WHERE challenge_id = ?", UUID.class, variant)).isEqualTo(clonedRubric);
        Map<String, Object> selection = jdbc.queryForMap("SELECT candidate_version_id, active_version_id"
                + " FROM grading_plan_selections WHERE challenge_id = ?", variant);
        assertThat(selection.get("active_version_id")).isNotNull().isEqualTo(selection.get("candidate_version_id"));
        assertThat(jdbc.queryForObject("SELECT content_hash FROM grading_plan_versions WHERE challenge_id = ?",
                String.class, variant)).isEqualTo(base.planHash());
    }

    @Test
    void aStaleApprovalIsNotInheritedAndTheVariantFallsBackToTheInternalEvaluator() {
        Base base = new TransactionTemplate(transactions).execute(transaction -> configuredBase(Approval.STALE));

        String variant = copyToNewVariant(base.id());

        assertThat(jdbc.queryForObject("SELECT grading_evaluator FROM practical_challenges"
                + " WHERE practical_challenge_id = ?", String.class, variant)).isEqualTo("INTERNAL");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM llm_grading_prompt_approvals"
                + " WHERE inherited_from_llm_grading_version_id IS NOT NULL", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT active_version_id FROM grading_plan_selections"
                + " WHERE challenge_id = ?", UUID.class, variant)).isNull();
    }

    @Test
    void aBaseWithoutApprovalGetsAPendingPlanAndTheInternalEvaluator() {
        Base base = new TransactionTemplate(transactions).execute(transaction -> configuredBase(Approval.NONE));

        String variant = copyToNewVariant(base.id());

        assertThat(jdbc.queryForObject("SELECT grading_evaluator FROM practical_challenges"
                + " WHERE practical_challenge_id = ?", String.class, variant)).isEqualTo("INTERNAL");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM llm_grading_prompt_approvals a"
                + " JOIN llm_grading_versions v ON v.llm_grading_version_id = a.llm_grading_version_id"
                + " WHERE v.practical_challenge_id = ?", Integer.class, variant)).isZero();
        assertThat(jdbc.queryForObject("SELECT active_version_id FROM grading_plan_selections"
                + " WHERE challenge_id = ?", UUID.class, variant)).isNull();
    }

    /** Inserts the variant row and copies the base's configuration in the transaction that inserts it. */
    private String copyToNewVariant(String baseId) {
        return new TransactionTemplate(transactions).execute(transaction -> {
            var base = challenges.findByIdForUpdate(baseId).orElseThrow();
            var variant = challenges.saveAndFlush(PracticalChallengeEntity.builder()
                    .id(UUID.randomUUID().toString()).organizationId(base.getOrganizationId())
                    .challengeId(baseId).challengeType(base.getChallengeType())
                    .statement("Variant statement.").repositoryUrl("local://pool-variant-config")
                    .userCreatorId("teacher-variant").courseId("course-1").versionCommitSha(SHA)
                    .creationDatetime(Instant.now()).version(1).build());
            copier.copy(base, variant);
            em.flush();
            return variant.getId();
        });
    }

    /**
     * A base with an LLM rubric selected and evaluated by the LLM, its plan (one AI item bound to the rubric)
     * and the rubric approval in the requested state.
     * @param approval the state of the rubric approval stored for the base
     * @return the base identifiers needed by the assertions
     */
    private Base configuredBase(Approval approval) {
        String baseId = stagingChallenge("teacher-base");
        var base = challenges.findById(baseId).orElseThrow();
        UUID rubricId = UUID.randomUUID();
        var version = new GradingRubricVersion(rubricId, baseId, 1, DefaultGradingRubric.PROMPT_TEMPLATE_VERSION,
                DefaultGradingRubric.create());
        var rubric = LlmGradingVersionEntity.builder().id(rubricId).practicalChallengeId(baseId).version(1)
                .promptTemplateVersion(version.promptTemplateVersion())
                .rubricContent(JSON.writeValueAsString(version.rubric())).createdAt(Instant.now()).build();
        em.persist(rubric);
        em.flush();
        if (approval != Approval.NONE) {
            String hash = approval == Approval.CURRENT ? approvals.preview(version).previewSha256() : "0".repeat(64);
            em.persist(LlmGradingPromptApprovalEntity.builder().id(rubricId).previewSha256(hash)
                    .approvedBy("teacher-base").approvedAt(APPROVED_AT).build());
        }
        base.selectLlmGradingVersion(rubric);
        base.selectGradingEvaluator(GradingEvaluator.LLM);
        var plan = new GradingPlanVersionEntity(UUID.randomUUID(), baseId, 1, "{\"schema_version\":1}",
                "c".repeat(64), "teacher-base", "grading-plan-adapters-v1");
        em.persist(plan);
        em.flush();
        jdbc.update("INSERT INTO grading_plan_items (id, plan_version_id, item_id, source, weight, priority)"
                + " VALUES (?, ?, 'essay', 'NON_DETERMINISTIC', 100, 100)", UUID.randomUUID(), plan.getId());
        em.persist(new GradingPlanLlmProjectionEntity(plan, "essay", rubricId));
        var selection = new GradingPlanSelectionEntity(baseId, plan.getId());
        selection.activate(plan.getId());
        em.persist(selection);
        em.flush();
        return new Base(baseId, rubricId, "c".repeat(64));
    }

    private String stagingChallenge(String creator) {
        PracticalChallengeEntity challenge = challenges.saveAndFlush(PracticalChallengeEntity.builder()
                .id(UUID.randomUUID().toString()).organizationId(ORGANIZATION_ID).challengeType(catalogType())
                .statement("Base statement.").repositoryUrl("local://pool-base-config")
                .userCreatorId(creator).courseId("course-1").versionCommitSha(SHA).testsVersionCommitSha(SHA)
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
        ProfileEntity profile = ProfileEntity.builder().id(UUID.randomUUID().toString()).name("pool-variant-config")
                .language(language).version(1).active(true).build();
        em.persist(profile);
        ChallengeTypeEntity type = ChallengeTypeEntity.builder().id(CHALLENGE_TYPE_ID).profile(profile)
                .active(true).version(1).modificationDatetime(Instant.now()).build();
        em.persist(type);
        return type;
    }

    /** Identifiers of a configured base. */
    private record Base(String id, UUID rubric, String planHash) { }
}
