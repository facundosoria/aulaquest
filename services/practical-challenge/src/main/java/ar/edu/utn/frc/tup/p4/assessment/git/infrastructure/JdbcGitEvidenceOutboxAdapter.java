package ar.edu.utn.frc.tup.p4.assessment.git.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.git.domain.GitEvidencePort;
import ar.edu.utn.frc.tup.p4.assessment.git.domain.GitHeadPort;
import ar.edu.utn.frc.tup.p4.assessment.git.domain.GitPushComparisonPort;
import ar.edu.utn.frc.tup.p4.assessment.git.domain.GitPushDelta;
import ar.edu.utn.frc.tup.p4.assessment.git.domain.PktLineRefUpdateParser;
import ar.edu.utn.frc.tup.p4.assessment.git.domain.RefUpdate;
import ar.edu.utn.frc.tup.p4.assessment.git.domain.RefUpdateKind;
import ar.edu.utn.frc.tup.p4.assessment.store.JdbcServerEventAppender;
import ar.edu.utn.frc.tup.p4.workspace.domain.RepositorySlug;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.springframework.context.annotation.Primary;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Transactional PostgreSQL journal for observed Git operations (V22). */
@Component
@Primary
@SuppressWarnings({"PMD.AvoidDuplicateLiterals", "PMD.CommentSize", "PMD.AvoidInstantiatingObjectsInLoops",
        "PMD.GodClass"})
public final class JdbcGitEvidenceOutboxAdapter implements GitEvidencePort {

    /** JDBC access to the evidence journal. */
    private final JdbcTemplate jdbc;
    /** Data source used to verify that the journal migration is present. */
    private final DataSource dataSource;
    /** JSON serializer for durable event payloads. */
    private final ObjectMapper json;
    /** Transaction boundary for journal writes and state transitions. */
    private final TransactionTemplate transactions;
    /** Provider comparison of accepted commit heads. */
    private final GitPushComparisonPort comparisons;
    /** Append-only writer of the SERVER evidence stream. */
    private final JdbcServerEventAppender serverEvents;
    /** Retryable reconciliation of the cached delivery-branch head. */
    private final GitHeadPort heads;
    /** Source of the server-observed Git fact. */
    private static final String GIT_PROXY = "GIT_PROXY";

    /**
     * Creates the JDBC-backed evidence outbox adapter.
     * @param jdbcTemplate JDBC template
     * @param source application data source
     * @param objectMapper JSON serializer
     * @param transactionManager transaction manager
     * @param comparisonPort provider diff facts
     * @param serverEventAppender SERVER stream writer
     * @param headPort reconciles the cached attempt head
     */
    public JdbcGitEvidenceOutboxAdapter(JdbcTemplate jdbcTemplate, DataSource source, ObjectMapper objectMapper,
            PlatformTransactionManager transactionManager, GitPushComparisonPort comparisonPort,
            JdbcServerEventAppender serverEventAppender, GitHeadPort headPort) {
        this.jdbc = jdbcTemplate;
        this.dataSource = source;
        this.json = objectMapper;
        this.transactions = new TransactionTemplate(transactionManager);
        this.comparisons = comparisonPort;
        this.serverEvents = serverEventAppender;
        this.heads = headPort;
    }

    /** Durable when V22 exists: the journal can record. Stuck receipts are judged per session. */
    @Override
    public boolean isDurable() {
        try (Connection connection = dataSource.getConnection();
                ResultSet tables = connection.getMetaData()
                        .getTables(null, "public", "git_evidence_outbox", null)) {
            return tables.next();
        } catch (SQLException | DataAccessException unavailable) {
            return false;
        }
    }

    /** Durable for the session when V22 exists and that session has no unresolved acceptance state. */
    @Override
    public boolean isDurable(UUID sessionId) {
        if (!isDurable()) {
            return false;
        }
        try {
            return Boolean.TRUE.equals(jdbc.queryForObject("""
                    select count(*) = 0 from git_evidence_outbox
                    where session_id = ?
                      and (delivery_state = 'INDETERMINATE'
                           or (delivery_state = 'PENDING' and accepted_at < now() - interval '1 minute'))
                    """, Boolean.class, sessionId));
        } catch (DataAccessException unavailable) {
            return false;
        }
    }

    /** Records a successful Git fetch. */
    @Override
    public void recordFetch(UUID sessionId) {
        persist(sessionId, Map.of("event_type", "GIT_FETCH"), "DELIVERED");
    }

    /** Records a push accepted by the upstream repository. */
    @Override
    public void recordPushAccepted(UUID sessionId, List<RefUpdate> updates, String clientTrigger, long packBytes) {
        List<Map<String, Object>> serializedUpdates = updates.stream()
                .map(JdbcGitEvidenceOutboxAdapter::serializeUpdate)
                .toList();
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("event_type", "GIT_PUSH_ACCEPTED");
        payload.put("updates", serializedUpdates);
        payload.put("pack_bytes", packBytes);
        if (clientTrigger != null && !clientTrigger.isBlank()) {
            payload.put("client_trigger", clientTrigger);
        }
        // A pending row is the durable receipt; recovery can complete it after a crash.
        persistPush(sessionId, payload, "PENDING");
    }

    /** Records an upstream operation whose accepted refs could not be proven. */
    @Override
    public void recordPushIndeterminate(UUID sessionId, List<RefUpdate> updates, String reasonCode) {
        List<Map<String, Object>> serializedUpdates = updates.stream().map(JdbcGitEvidenceOutboxAdapter::serializeUpdate)
                .toList();
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("event_type", "GIT_PUSH_INDETERMINATE");
        payload.put("updates", serializedUpdates);
        payload.put("reason_code", reasonCode);
        persistPush(sessionId, payload, "INDETERMINATE");
    }

    /** Records a push rejected by the upstream repository. */
    @Override
    public void recordPushRejected(UUID sessionId, String reasonCode) {
        persist(sessionId, Map.of("event_type", "GIT_PUSH_REJECTED", "reason_code", reasonCode), "DELIVERED");
    }

    private void persist(UUID sessionId, Map<String, Object> payload, String deliveryState) {
        UUID evidenceId = UUID.randomUUID();
        UUID requestId = UUID.randomUUID();
        Instant acceptedAt = Instant.now();
        String encoded = encode(payload);
        transactions.executeWithoutResult(status -> {
            if (!TransactionSynchronizationManager.isActualTransactionActive()) {
                throw new IllegalStateException("Git evidence receipt requires an active transaction");
            }
            Map<String, Object> ownership = jdbc.queryForMap("""
                    select a.attempt_id, a.organization_id
                    from assessment_sessions s join attempts a on a.attempt_id = s.attempt_id
                    where s.session_id = ?
                    """, sessionId);
            String attemptId = String.valueOf(ownership.get("attempt_id"));
            UUID organizationId = (UUID) ownership.get("organization_id");
            jdbc.update("""
                    insert into git_evidence_outbox
                        (evidence_id, session_id, attempt_id, organization_id, request_id, accepted_at, payload,
                         delivery_state, attempts, delivered_at)
                    values (?, ?, ?, ?, ?, ?, cast(? as jsonb), ?, 1, ?)
                    """, evidenceId, sessionId, attemptId, organizationId, requestId, offset(acceptedAt), encoded,
                    deliveryState, "DELIVERED".equals(deliveryState) ? offset(acceptedAt) : null);
        });
    }

    private void persistPush(UUID sessionId, Map<String, Object> payload, String deliveryState) {
        Map<String, Object> binding = jdbc.queryForMap("""
                select s.attempt_id, a.repository_url, a.course_cohort_id
                from assessment_sessions s join attempts a on a.attempt_id = s.attempt_id
                where s.session_id = ?
                """, sessionId);
        RepositorySlug slug = RepositorySlug.of(String.valueOf(binding.get("repository_url")));
        payload.put("repository_id", slug.owner() + "/" + slug.name());
        payload.put("course_cohort_id", String.valueOf(binding.get("course_cohort_id")));
        persist(sessionId, payload, deliveryState);
    }

    private static Map<String, Object> serializeUpdate(RefUpdate update) {
        Map<String, Object> value = new LinkedHashMap<>();
        value.put("ref", update.refName());
        value.put("old_sha", update.oldSha());
        value.put("new_sha", update.newSha());
        value.put("kind", update.kind().name());
        return Map.copyOf(value);
    }

    /** Reconciles accepted main-branch pushes against the latest head after write-back. */
    @Scheduled(fixedDelayString = "${app.assessment.git.evidence-recovery-interval:1000}")
    public void recoverPending() {
        List<Map<String, Object>> pending;
        try {
            pending = jdbc.queryForList("""
                select evidence_id, session_id, attempt_id, organization_id, payload, accepted_at
                from git_evidence_outbox
                where delivery_state = 'PENDING'
                order by accepted_at, evidence_id
                limit 100
                """);
        } catch (DataAccessException unavailable) {
            return;
        }
        for (Map<String, Object> row : pending) {
            dispatch(row);
        }
    }

    private void dispatch(Map<String, Object> row) {
        UUID evidenceId = (UUID) row.get("evidence_id");
        UUID sessionId = (UUID) row.get("session_id");
        String attemptId = String.valueOf(row.get("attempt_id"));
        UUID organizationId = (UUID) row.get("organization_id");
        Instant acceptedAt = instant(row.get("accepted_at"));
        if (!organizationMatches(evidenceId, sessionId, attemptId, organizationId)) {
            transition(evidenceId, "INDETERMINATE", "ORGANIZATION_SCOPE_MISMATCH");
            return;
        }
        try {
            com.fasterxml.jackson.databind.JsonNode payload = json.readTree(String.valueOf(row.get("payload")));
            List<ProjectedPush> pushes = projectedPushes(payload);
            project(evidenceId, sessionId, attemptId, organizationId, acceptedAt, payload, pushes);
        } catch (JsonProcessingException | IllegalArgumentException malformed) {
            transition(evidenceId, "INDETERMINATE", "MALFORMED_RECEIPT");
        } catch (RuntimeException unavailable) {
            recordAttempt(evidenceId);
        }
    }

    private List<ProjectedPush> projectedPushes(com.fasterxml.jackson.databind.JsonNode payload) {
        String repositoryId = requiredText(payload, "repository_id");
        String cohortId = requiredText(payload, "course_cohort_id");
        List<ProjectedPush> pushes = new ArrayList<>();
        for (com.fasterxml.jackson.databind.JsonNode update : payload.path("updates")) {
            String oldSha = requiredText(update, "old_sha");
            String newSha = requiredText(update, "new_sha");
            GitPushDelta delta = PktLineRefUpdateParser.ZERO_SHA.equals(oldSha)
                    || PktLineRefUpdateParser.ZERO_SHA.equals(newSha)
                    ? GitPushDelta.unavailable()
                    : comparisons.compare(repositoryId, cohortId, oldSha, newSha);
            RefUpdate refUpdate = new RefUpdate(requiredText(update, "ref"), oldSha, newSha,
                    RefUpdateKind.valueOf(requiredText(update, "kind")));
            pushes.add(new ProjectedPush(refUpdate, delta));
        }
        return List.copyOf(pushes);
    }

    private void project(UUID evidenceId, UUID sessionId, String attemptId, UUID organizationId, Instant acceptedAt,
            com.fasterxml.jackson.databind.JsonNode receipt, List<ProjectedPush> pushes) {
        transactions.executeWithoutResult(status -> {
            List<String> states = jdbc.queryForList("""
                    select evidence_row.delivery_state
                    from git_evidence_outbox evidence_row
                    join attempts attempt_row on attempt_row.attempt_id = evidence_row.attempt_id
                    join practical_challenges challenge_row
                        on challenge_row.practical_challenge_id = attempt_row.practical_challenge_id
                    join assessment_sessions session_row on session_row.session_id = evidence_row.session_id
                        and session_row.attempt_id = evidence_row.attempt_id
                    where evidence_row.evidence_id = ? and evidence_row.delivery_state = 'PENDING'
                        and evidence_row.organization_id = ?
                        and attempt_row.organization_id = evidence_row.organization_id
                        and challenge_row.organization_id = evidence_row.organization_id
                    for update of evidence_row
                    """, String.class, evidenceId, organizationId);
            if (states.isEmpty()) {
                transitionInTransaction(evidenceId, "INDETERMINATE", "ORGANIZATION_SCOPE_MISMATCH");
                return;
            }
            reconcileProviderHead(receipt, attemptId, pushes);
            if (!serverEvents.lockSession(sessionId)) {
                throw new IllegalStateException("The Git evidence session no longer exists");
            }
            for (ProjectedPush push : pushes) {
                serverEvents.append(sessionId, "GIT_PUSH_ACCEPTED", GIT_PROXY,
                        GitPushEventPayload.build(push.update(), push.delta(), receipt), acceptedAt);
            }
            heads.reconcileHead(attemptId, pushes.stream().map(ProjectedPush::update).toList());
            transitionInTransaction(evidenceId, "DELIVERED", null);
        });
    }

    private boolean organizationMatches(UUID evidenceId, UUID sessionId, String attemptId, UUID organizationId) {
        return organizationId != null && Boolean.TRUE.equals(jdbc.queryForObject("""
                select exists (
                    select 1
                    from git_evidence_outbox evidence_row
                    join attempts attempt_row on attempt_row.attempt_id = evidence_row.attempt_id
                    join practical_challenges challenge_row
                        on challenge_row.practical_challenge_id = attempt_row.practical_challenge_id
                    join assessment_sessions session_row on session_row.session_id = evidence_row.session_id
                        and session_row.attempt_id = evidence_row.attempt_id
                    where evidence_row.evidence_id = ? and evidence_row.session_id = ?
                        and evidence_row.attempt_id = ? and evidence_row.organization_id = ?
                        and attempt_row.organization_id = evidence_row.organization_id
                        and challenge_row.organization_id = evidence_row.organization_id
                        and evidence_row.delivery_state = 'PENDING'
                )
                """, Boolean.class, evidenceId, sessionId, attemptId, organizationId));
    }

    private void reconcileProviderHead(com.fasterxml.jackson.databind.JsonNode receipt, String attemptId,
            List<ProjectedPush> pushes) {
        List<RefUpdate> mainUpdates = pushes.stream().map(ProjectedPush::update)
                .filter(update -> "refs/heads/main".equals(update.refName()))
                .filter(update -> !PktLineRefUpdateParser.ZERO_SHA.equals(update.newSha())).toList();
        if (mainUpdates.isEmpty() || comparisons.skipsProviderConfirmation()) {
            return;
        }
        String repositoryId = requiredText(receipt, "repository_id");
        String cohortId = requiredText(receipt, "course_cohort_id");
        String receiptHead = mainUpdates.get(mainUpdates.size() - 1).newSha();
        if (comparisons.readMainHead(repositoryId, cohortId).filter(receiptHead::equals).isEmpty()) {
            throw new IllegalStateException("Provider main head does not confirm the accepted receipt");
        }
        heads.reconcileHead(attemptId, mainUpdates);
    }

    private static String requiredText(com.fasterxml.jackson.databind.JsonNode node, String field) {
        String value = node.path(field).asText("");
        if (value.isBlank()) {
            throw new IllegalArgumentException("Git evidence receipt is missing " + field);
        }
        return value;
    }

    private static Instant instant(Object value) {
        if (value instanceof OffsetDateTime offsetDateTime) {
            return offsetDateTime.toInstant();
        }
        if (value instanceof Timestamp timestamp) {
            return timestamp.toInstant();
        }
        if (value instanceof Instant instant) {
            return instant;
        }
        throw new IllegalStateException("The Git evidence timestamp has an unsupported database representation");
    }

    private void transition(UUID evidenceId, String state, String failureCode) {
        transactions.executeWithoutResult(status -> {
            if (!TransactionSynchronizationManager.isActualTransactionActive()) {
                throw new IllegalStateException("Git evidence recovery requires an active transaction");
            }
            transitionInTransaction(evidenceId, state, failureCode);
        });
    }

    private void transitionInTransaction(UUID evidenceId, String state, String failureCode) {
        jdbc.update("""
                update git_evidence_outbox
                set delivery_state = ?, attempts = attempts + 1, last_attempt_at = ?,
                    delivered_at = case when ? = 'DELIVERED' then ? else delivered_at end,
                    failure_code = ?
                where evidence_id = ? and delivery_state = 'PENDING'
                """, state, offset(Instant.now()), state, offset(Instant.now()), failureCode, evidenceId);
    }

    private void recordAttempt(UUID evidenceId) {
        jdbc.update("""
                update git_evidence_outbox set attempts = attempts + 1, last_attempt_at = ?
                where evidence_id = ? and delivery_state = 'PENDING'
                """, offset(Instant.now()), evidenceId);
    }

    private static OffsetDateTime offset(Instant instant) {
        return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    private String encode(Map<String, Object> payload) {
        try {
            return json.writeValueAsString(payload);
        } catch (JsonProcessingException invalidPayload) {
            throw new IllegalArgumentException("The Git evidence payload could not be encoded", invalidPayload);
        }
    }

    private record ProjectedPush(RefUpdate update, GitPushDelta delta) {
    }
}
