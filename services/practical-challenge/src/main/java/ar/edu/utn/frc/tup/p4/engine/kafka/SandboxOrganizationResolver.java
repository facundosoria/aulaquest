package ar.edu.utn.frc.tup.p4.engine.kafka;

import ar.edu.utn.frc.tup.p4.authz.ResourceNotFoundException;
import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixBaselineRunner;
import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixPreviewRunner;
import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringBaselineRunner;
import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringPreviewRunner;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

/** Resolves a sandbox correlation to its persisted owner's organization. */
@Component
public class SandboxOrganizationResolver {

    /** Prefix identifying a persisted regrade correlation. */
    private static final String REGRADE_PREFIX = "regrade:";

    /** Prefix of the label a retest run is dispatched under. */
    private static final String RETEST_PREFIX = "retest:";

    /** Organization lookup for a retest item id. */
    private static final String RETEST_ITEM_QUERY =
            "SELECT organization_id FROM challenge_retest_items WHERE item_id = ?";

    /** Organization lookup for a persisted practical attempt id. */
    private static final String ATTEMPT_QUERY = "SELECT organization_id FROM attempts WHERE attempt_id = ?";

    /** Organization lookup for a regrade correlation id. */
    private static final String REGRADE_QUERY = """
            SELECT a.organization_id
            FROM attempt_regrades r JOIN attempts a ON a.attempt_id = r.attempt_id
            WHERE r.regrade_id = ?
            """;

    /** Organization lookup for an execution id across owner records. */
    private static final String EXECUTION_ORGANIZATION_QUERY = """
            SELECT a.organization_id
            FROM executions e JOIN attempts a ON a.attempt_id = e.attempt_id
            WHERE e.sandbox_execution_id = ?
            UNION
            SELECT a.organization_id
            FROM attempt_regrades r JOIN attempts a ON a.attempt_id = r.attempt_id
            WHERE r.sandbox_execution_id = ?
            UNION
            SELECT c.organization_id
            FROM bug_fix_baselines b JOIN practical_challenges c ON c.practical_challenge_id = b.challenge_id
            WHERE b.sandbox_execution_id = ?
            UNION
            SELECT c.organization_id
            FROM bug_fix_previews p JOIN practical_challenges c ON c.practical_challenge_id = p.challenge_id
            WHERE p.sandbox_execution_id = ?
            UNION
            SELECT c.organization_id
            FROM refactoring_baselines b JOIN practical_challenges c ON c.practical_challenge_id = b.challenge_id
            WHERE b.sandbox_execution_id = ?
            UNION
            SELECT c.organization_id
            FROM refactoring_previews p JOIN practical_challenges c ON c.practical_challenge_id = p.challenge_id
            WHERE p.sandbox_execution_id = ?
            """;

    /** Owner keys of the records that already received an execution id. */
    private static final String EXECUTION_CLAIMS_QUERY = """
            SELECT 'attempt:' || attempt_id FROM executions WHERE sandbox_execution_id = ?
            UNION
            SELECT 'regrade:' || LOWER(CAST(regrade_id AS VARCHAR)) FROM attempt_regrades WHERE sandbox_execution_id = ?
            UNION
            SELECT 'bug-fix-baseline:' || LOWER(CAST(baseline_id AS VARCHAR)) FROM bug_fix_baselines WHERE sandbox_execution_id = ?
            UNION
            SELECT 'bug-fix-preview:' || LOWER(CAST(preview_id AS VARCHAR)) FROM bug_fix_previews WHERE sandbox_execution_id = ?
            UNION
            SELECT 'refactoring-baseline:' || LOWER(CAST(baseline_id AS VARCHAR)) FROM refactoring_baselines WHERE sandbox_execution_id = ?
            UNION
            SELECT 'refactoring-preview:' || LOWER(CAST(preview_id AS VARCHAR)) FROM refactoring_previews WHERE sandbox_execution_id = ?
            """;

    /** Execution id already recorded by a regrade. */
    private static final String REGRADE_BINDING_QUERY =
            "SELECT sandbox_execution_id FROM attempt_regrades WHERE regrade_id = ?";

    /** Execution id already recorded by a bug-fix baseline. */
    private static final String BUG_FIX_BASELINE_BINDING_QUERY =
            "SELECT sandbox_execution_id FROM bug_fix_baselines WHERE baseline_id = ?";

    /** Execution id already recorded by a bug-fix preview. */
    private static final String BUG_FIX_PREVIEW_BINDING_QUERY =
            "SELECT sandbox_execution_id FROM bug_fix_previews WHERE preview_id = ?";

    /** Execution id already recorded by a refactoring baseline. */
    private static final String REFACTORING_BASELINE_BINDING_QUERY =
            "SELECT sandbox_execution_id FROM refactoring_baselines WHERE baseline_id = ?";

    /** Execution id already recorded by a refactoring preview. */
    private static final String REFACTORING_PREVIEW_BINDING_QUERY =
            "SELECT sandbox_execution_id FROM refactoring_previews WHERE preview_id = ?";

    /** Organization lookup for a bug-fix baseline correlation id. */
    private static final String BUG_FIX_BASELINE_QUERY = """
            SELECT c.organization_id
            FROM bug_fix_baselines b JOIN practical_challenges c ON c.practical_challenge_id = b.challenge_id
            WHERE b.baseline_id = ?
            """;

    /** Organization lookup for a bug-fix preview correlation id. */
    private static final String BUG_FIX_PREVIEW_QUERY = """
            SELECT c.organization_id
            FROM bug_fix_previews p JOIN practical_challenges c ON c.practical_challenge_id = p.challenge_id
            WHERE p.preview_id = ?
            """;

    /** Organization lookup for a refactoring baseline correlation id. */
    private static final String REFACTORING_BASELINE_QUERY = """
            SELECT c.organization_id
            FROM refactoring_baselines b JOIN practical_challenges c ON c.practical_challenge_id = b.challenge_id
            WHERE b.baseline_id = ?
            """;

    /** Organization lookup for a refactoring preview correlation id. */
    private static final String REFACTORING_PREVIEW_QUERY = """
            SELECT c.organization_id
            FROM refactoring_previews p JOIN practical_challenges c ON c.practical_challenge_id = p.challenge_id
            WHERE p.preview_id = ?
            """;

    /** Organization query of each supported correlation prefix. */
    private static final Map<String, String> ORGANIZATION_QUERIES = Map.of(
            REGRADE_PREFIX, REGRADE_QUERY,
            BugFixBaselineRunner.CORRELATION_PREFIX, BUG_FIX_BASELINE_QUERY,
            BugFixPreviewRunner.CORRELATION_PREFIX, BUG_FIX_PREVIEW_QUERY,
            RefactoringBaselineRunner.CORRELATION_PREFIX, REFACTORING_BASELINE_QUERY,
            RefactoringPreviewRunner.CORRELATION_PREFIX, REFACTORING_PREVIEW_QUERY);

    /** Bound-execution query of each supported correlation prefix. */
    private static final Map<String, String> BINDING_QUERIES = Map.of(
            REGRADE_PREFIX, REGRADE_BINDING_QUERY,
            BugFixBaselineRunner.CORRELATION_PREFIX, BUG_FIX_BASELINE_BINDING_QUERY,
            BugFixPreviewRunner.CORRELATION_PREFIX, BUG_FIX_PREVIEW_BINDING_QUERY,
            RefactoringBaselineRunner.CORRELATION_PREFIX, REFACTORING_BASELINE_BINDING_QUERY,
            RefactoringPreviewRunner.CORRELATION_PREFIX, REFACTORING_PREVIEW_BINDING_QUERY);

    /** Format required before parsing a UUID from a correlation. */
    private static final Pattern UUID_FORMAT = Pattern.compile(
            "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");

    /** Local database access for resolving persisted run owners. */
    private final JdbcTemplate jdbc;

    /**
     * Creates the organization lookup.
     * @param jdbcTemplate local database access
     */
    public SandboxOrganizationResolver(JdbcTemplate jdbcTemplate) {
        this.jdbc = jdbcTemplate;
    }

    /** Resolves an attempt id or a durable preview or regrade correlation.
     * @param correlationId idempotency identity stored by the use case
     * @return organization persisted on the owning attempt or challenge
     * @throws ResourceNotFoundException when the owner cannot be resolved
     */
    public UUID requireOrganization(String correlationId) {
        if (correlationId == null || correlationId.isBlank()) {
            throw new ResourceNotFoundException();
        }
        List<UUID> organizationIds = jdbc.queryForList(ATTEMPT_QUERY, UUID.class, correlationId);
        if (!organizationIds.isEmpty()) {
            return requireSingleOrganization(organizationIds);
        }
        if (correlationId.startsWith(RETEST_PREFIX)) {
            return queryOrganization(RETEST_ITEM_QUERY, idAfter(correlationId, RETEST_PREFIX));
        }
        return organizationForKnownCorrelation(correlationId);
    }

    /**
     * Resolves the owner of a correlation when the execution has no other claimant.
     * @param correlationId durable correlation persisted by the use case
     * @param executionId identifier assigned by the sandbox
     * @return organization persisted on the owning attempt or challenge
     * @throws ResourceNotFoundException when the owner is missing, malformed or bound
     *         to another execution, or the execution is claimed by another record
     */
    public UUID requireOrganizationFor(String correlationId, String executionId) {
        if (correlationId == null || correlationId.isBlank() || executionId == null || executionId.isBlank()) {
            throw new ResourceNotFoundException();
        }
        OwnerKey owner = ownerKeyOf(correlationId);
        UUID organizationId = queryOrganization(ORGANIZATION_QUERIES.get(owner.prefix()), owner.id());
        String boundExecution = storedExecution(BINDING_QUERIES.get(owner.prefix()), owner.id());
        if (boundExecution != null && !boundExecution.equals(executionId)) {
            throw new ResourceNotFoundException();
        }
        List<String> claims = jdbc.queryForList(EXECUTION_CLAIMS_QUERY, String.class,
                executionId, executionId, executionId, executionId, executionId, executionId);
        if (claims.size() > 1 || claims.size() == 1 && !claims.getFirst().equals(owner.prefix() + owner.id())) {
            throw new ResourceNotFoundException();
        }
        return organizationId;
    }

    /**
     * Finds the owner of an execution only when a record already received its id.
     * @param executionId identifier assigned by the sandbox
     * @return the persisted organization, or empty while the handoff is not stored
     * @throws ResourceNotFoundException when more than one owner claims the execution
     */
    public Optional<UUID> findExecutionOrganization(String executionId) {
        if (executionId == null || executionId.isBlank()) {
            return Optional.empty();
        }
        List<UUID> organizationIds = jdbc.queryForList(EXECUTION_ORGANIZATION_QUERY, UUID.class,
                executionId, executionId, executionId, executionId, executionId, executionId);
        if (organizationIds.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(requireSingleOrganization(organizationIds));
    }

    /**
     * Resolves the owner from the persisted row that received the execution id.
     * @param executionId identifier assigned by the sandbox
     * @return organization persisted on the owning attempt or challenge
     * @throws ResourceNotFoundException when the run has no organization
     */
    public UUID requireExecutionOrganization(String executionId) {
        return findExecutionOrganization(executionId).orElseThrow(ResourceNotFoundException::new);
    }

    private UUID organizationForKnownCorrelation(String correlationId) {
        OwnerKey owner = ownerKeyOf(correlationId);
        return queryOrganization(ORGANIZATION_QUERIES.get(owner.prefix()), owner.id());
    }

    private static OwnerKey ownerKeyOf(String correlationId) {
        for (String prefix : ORGANIZATION_QUERIES.keySet()) {
            if (correlationId.startsWith(prefix)) {
                return new OwnerKey(prefix, idAfter(correlationId, prefix));
            }
        }
        throw new ResourceNotFoundException();
    }

    private String storedExecution(String query, UUID ownerId) {
        List<String> executions = jdbc.queryForList(query, String.class, ownerId);
        if (executions.isEmpty()) {
            throw new ResourceNotFoundException();
        }
        return executions.getFirst();
    }

    private UUID queryOrganization(String query, UUID ownerId) {
        return requireSingleOrganization(jdbc.queryForList(query, UUID.class, ownerId));
    }

    private static UUID requireSingleOrganization(List<UUID> organizationIds) {
        if (organizationIds.size() != 1 || organizationIds.getFirst() == null) {
            throw new ResourceNotFoundException();
        }
        return organizationIds.getFirst();
    }

    private static UUID idAfter(String correlationId, String prefix) {
        String value = correlationId.substring(prefix.length());
        if (!UUID_FORMAT.matcher(value).matches()) {
            throw new ResourceNotFoundException();
        }
        return UUID.fromString(value);
    }

    /**
     * Prefix and identifier of a supported durable correlation.
     * @param prefix correlation prefix persisted by the use case
     * @param id owner identifier after the prefix
     */
    private record OwnerKey(String prefix, UUID id) { }
}
