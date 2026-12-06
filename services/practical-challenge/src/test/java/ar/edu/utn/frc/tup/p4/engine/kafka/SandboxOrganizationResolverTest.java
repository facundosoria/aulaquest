package ar.edu.utn.frc.tup.p4.engine.kafka;

import ar.edu.utn.frc.tup.p4.authz.ResourceNotFoundException;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabase;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Resolves sandbox organization from the durable owner rows. */
class SandboxOrganizationResolverTest {

    private static final UUID ORGANIZATION_ID = UUID.fromString("e1111111-1111-4111-8111-111111111111");
    private static final UUID OTHER_ORGANIZATION_ID = UUID.fromString("e2222222-2222-4222-8222-222222222222");
    private static final String ATTEMPT_ID = "attempt-1";
    private static final String EXECUTION_ID = "sandbox-run-1";

    private EmbeddedDatabase database;
    private JdbcTemplate jdbc;
    private SandboxOrganizationResolver resolver;

    @BeforeEach
    void setUp() {
        database = new EmbeddedDatabaseBuilder().setType(EmbeddedDatabaseType.H2).build();
        jdbc = new JdbcTemplate(database);
        schema();
        resolver = new SandboxOrganizationResolver(jdbc);
    }

    @AfterEach
    void tearDown() {
        database.shutdown();
    }

    @Test
    void resolvesTheOwnerOfARetestRunFromItsBatchItem() {
        UUID itemId = UUID.randomUUID();
        jdbc.update("INSERT INTO challenge_retest_items (item_id, organization_id) VALUES (?, ?)", itemId,
                ORGANIZATION_ID);

        assertThat(resolver.requireOrganization("retest:" + itemId)).isEqualTo(ORGANIZATION_ID);
    }

    @Test
    void rejectsARetestRunWhoseItemDoesNotExistOrIsMalformed() {
        assertThatThrownBy(() -> resolver.requireOrganization("retest:" + UUID.randomUUID()))
                .isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> resolver.requireOrganization("retest:not-a-uuid"))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void resolvesTheAttemptOwnerBeforeDispatch() {
        jdbc.update("INSERT INTO attempts (attempt_id, organization_id) VALUES (?, ?)", ATTEMPT_ID, ORGANIZATION_ID);

        assertThat(resolver.requireOrganization(ATTEMPT_ID)).isEqualTo(ORGANIZATION_ID);
    }

    @Test
    void resolvesThePersistedOwnerOfACompletedSandboxRun() {
        jdbc.update("INSERT INTO practical_challenges (practical_challenge_id, organization_id) VALUES (?, ?)",
                "challenge-1", ORGANIZATION_ID);
        jdbc.update("INSERT INTO attempts (attempt_id, organization_id) VALUES (?, ?)", ATTEMPT_ID, ORGANIZATION_ID);
        jdbc.update("INSERT INTO executions (attempt_id, sandbox_execution_id) VALUES (?, ?)", ATTEMPT_ID,
                EXECUTION_ID);

        assertThat(resolver.requireExecutionOrganization(EXECUTION_ID)).isEqualTo(ORGANIZATION_ID);
    }

    @Test
    void resolvesTheOwningChallengeForBaselineRuns() {
        UUID baselineId = UUID.randomUUID();
        jdbc.update("INSERT INTO practical_challenges (practical_challenge_id, organization_id) VALUES (?, ?)",
                "challenge-1", ORGANIZATION_ID);
        jdbc.update("INSERT INTO bug_fix_baselines (baseline_id, challenge_id, sandbox_execution_id) VALUES (?, ?, ?)",
                baselineId, "challenge-1", EXECUTION_ID);

        assertThat(resolver.requireOrganization("bug-fix-baseline:" + baselineId)).isEqualTo(ORGANIZATION_ID);
        assertThat(resolver.requireExecutionOrganization(EXECUTION_ID)).isEqualTo(ORGANIZATION_ID);
    }

    @Test
    void resolvesACorrelationWhoseExecutionIsNotStoredYet() {
        UUID baselineId = UUID.randomUUID();
        jdbc.update("INSERT INTO practical_challenges (practical_challenge_id, organization_id) VALUES (?, ?)",
                "challenge-1", ORGANIZATION_ID);
        jdbc.update("INSERT INTO bug_fix_baselines (baseline_id, challenge_id, sandbox_execution_id) VALUES (?, ?, NULL)",
                baselineId, "challenge-1");

        assertThat(resolver.requireOrganizationFor("bug-fix-baseline:" + baselineId, EXECUTION_ID))
                .isEqualTo(ORGANIZATION_ID);
    }

    @Test
    void acceptsAnExecutionOnlyWhenTheCorrelationOwnerClaimsIt() {
        UUID baselineId = UUID.randomUUID();
        jdbc.update("INSERT INTO practical_challenges (practical_challenge_id, organization_id) VALUES (?, ?)",
                "challenge-1", ORGANIZATION_ID);
        jdbc.update("INSERT INTO bug_fix_baselines (baseline_id, challenge_id, sandbox_execution_id) VALUES (?, ?, ?)",
                baselineId, "challenge-1", EXECUTION_ID);

        assertThat(resolver.requireOrganizationFor("bug-fix-baseline:" + baselineId, EXECUTION_ID))
                .isEqualTo(ORGANIZATION_ID);
    }

    @Test
    void rejectsAnExecutionWhenTheCorrelationOwnerIsAlreadyBoundToAnotherOne() {
        UUID baselineId = UUID.randomUUID();
        jdbc.update("INSERT INTO practical_challenges (practical_challenge_id, organization_id) VALUES (?, ?)",
                "challenge-1", ORGANIZATION_ID);
        jdbc.update("INSERT INTO bug_fix_baselines (baseline_id, challenge_id, sandbox_execution_id) VALUES (?, ?, ?)",
                baselineId, "challenge-1", "another-execution");

        assertThatThrownBy(() -> resolver.requireOrganizationFor("bug-fix-baseline:" + baselineId, EXECUTION_ID))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void rejectsAnExecutionClaimedByTwoOwnersOfTheSameOrganization() {
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        jdbc.update("INSERT INTO practical_challenges (practical_challenge_id, organization_id) VALUES (?, ?)",
                "challenge-1", ORGANIZATION_ID);
        jdbc.update("INSERT INTO bug_fix_baselines (baseline_id, challenge_id, sandbox_execution_id) VALUES (?, ?, ?)",
                first, "challenge-1", EXECUTION_ID);
        jdbc.update("INSERT INTO refactoring_baselines (baseline_id, challenge_id, sandbox_execution_id) VALUES (?, ?, ?)",
                second, "challenge-1", EXECUTION_ID);

        assertThatThrownBy(() -> resolver.requireOrganizationFor("bug-fix-baseline:" + first, EXECUTION_ID))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void rejectsAnExecutionBoundToAnotherOwnerEvenInTheSameOrganization() {
        UUID owner = UUID.randomUUID();
        UUID other = UUID.randomUUID();
        jdbc.update("INSERT INTO practical_challenges (practical_challenge_id, organization_id) VALUES (?, ?)",
                "challenge-1", ORGANIZATION_ID);
        jdbc.update("INSERT INTO bug_fix_baselines (baseline_id, challenge_id, sandbox_execution_id) VALUES (?, ?, NULL)",
                owner, "challenge-1");
        jdbc.update("INSERT INTO bug_fix_baselines (baseline_id, challenge_id, sandbox_execution_id) VALUES (?, ?, ?)",
                other, "challenge-1", EXECUTION_ID);

        assertThatThrownBy(() -> resolver.requireOrganizationFor("bug-fix-baseline:" + owner, EXECUTION_ID))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void rejectsAnExecutionBoundToAnOwnerOfAnotherOrganization() {
        UUID owner = UUID.randomUUID();
        UUID foreign = UUID.randomUUID();
        jdbc.update("INSERT INTO practical_challenges (practical_challenge_id, organization_id) VALUES (?, ?)",
                "challenge-1", ORGANIZATION_ID);
        jdbc.update("INSERT INTO practical_challenges (practical_challenge_id, organization_id) VALUES (?, ?)",
                "challenge-2", OTHER_ORGANIZATION_ID);
        jdbc.update("INSERT INTO bug_fix_previews (preview_id, challenge_id, sandbox_execution_id) VALUES (?, ?, NULL)",
                owner, "challenge-1");
        jdbc.update("INSERT INTO refactoring_baselines (baseline_id, challenge_id, sandbox_execution_id) VALUES (?, ?, ?)",
                foreign, "challenge-2", EXECUTION_ID);

        assertThatThrownBy(() -> resolver.requireOrganizationFor("bug-fix-preview:" + owner, EXECUTION_ID))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void reportsAnExecutionAsUnboundBeforeItsHandoffIsStored() {
        assertThat(resolver.findExecutionOrganization(EXECUTION_ID)).isEmpty();
        assertThat(resolver.findExecutionOrganization(null)).isEmpty();
        assertThat(resolver.findExecutionOrganization(" ")).isEmpty();
    }

    @Test
    void findsTheOwnerOfAnExecutionOnlyWhenItIsUnambiguous() {
        jdbc.update("INSERT INTO attempts (attempt_id, organization_id) VALUES (?, ?)", ATTEMPT_ID, ORGANIZATION_ID);
        jdbc.update("INSERT INTO executions (attempt_id, sandbox_execution_id) VALUES (?, ?)", ATTEMPT_ID,
                EXECUTION_ID);

        assertThat(resolver.findExecutionOrganization(EXECUTION_ID)).contains(ORGANIZATION_ID);

        jdbc.update("INSERT INTO practical_challenges (practical_challenge_id, organization_id) VALUES (?, ?)",
                "challenge-1", OTHER_ORGANIZATION_ID);
        jdbc.update("INSERT INTO bug_fix_baselines (baseline_id, challenge_id, sandbox_execution_id) VALUES (?, ?, ?)",
                UUID.randomUUID(), "challenge-1", EXECUTION_ID);

        assertThatThrownBy(() -> resolver.findExecutionOrganization(EXECUTION_ID))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void rejectsMissingAndAmbiguousOwnerRows() {
        assertThatThrownBy(() -> resolver.requireExecutionOrganization("missing"))
                .isInstanceOf(ResourceNotFoundException.class);
        jdbc.update("INSERT INTO practical_challenges (practical_challenge_id, organization_id) VALUES (?, ?)",
                "challenge-1", ORGANIZATION_ID);
        jdbc.update("INSERT INTO attempts (attempt_id, organization_id) VALUES (?, ?)", ATTEMPT_ID,
                OTHER_ORGANIZATION_ID);
        jdbc.update("INSERT INTO executions (attempt_id, sandbox_execution_id) VALUES (?, ?)", ATTEMPT_ID,
                EXECUTION_ID);
        jdbc.update("INSERT INTO bug_fix_baselines (baseline_id, challenge_id, sandbox_execution_id) VALUES (?, ?, ?)",
                UUID.randomUUID(), "challenge-1", EXECUTION_ID);

        assertThatThrownBy(() -> resolver.requireExecutionOrganization(EXECUTION_ID))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    private void schema() {
        jdbc.execute("CREATE TABLE attempts (attempt_id VARCHAR(36) PRIMARY KEY, organization_id UUID)");
        jdbc.execute("CREATE TABLE practical_challenges (practical_challenge_id VARCHAR(36) PRIMARY KEY, organization_id UUID)");
        jdbc.execute("CREATE TABLE executions (attempt_id VARCHAR(36), sandbox_execution_id VARCHAR(255))");
        jdbc.execute("CREATE TABLE challenge_retest_items (item_id UUID, organization_id UUID)");
        jdbc.execute("CREATE TABLE attempt_regrades (regrade_id UUID, attempt_id VARCHAR(36), sandbox_execution_id VARCHAR(255))");
        jdbc.execute("CREATE TABLE bug_fix_baselines (baseline_id UUID, challenge_id VARCHAR(36), sandbox_execution_id VARCHAR(100))");
        jdbc.execute("CREATE TABLE bug_fix_previews (preview_id UUID, challenge_id VARCHAR(36), sandbox_execution_id VARCHAR(100))");
        jdbc.execute("CREATE TABLE refactoring_baselines (baseline_id UUID, challenge_id VARCHAR(36), sandbox_execution_id VARCHAR(100))");
        jdbc.execute("CREATE TABLE refactoring_previews (preview_id UUID, challenge_id VARCHAR(36), sandbox_execution_id VARCHAR(100))");
    }
}
