package ar.edu.utn.frc.tup.p4.administration.services.audit;

import ar.edu.utn.frc.tup.p4.administration.entities.GitIntegration;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.LinkedHashMap;
import java.util.Map;

/** Records successful organization Git changes in their local transaction. */
@Component
@RequiredArgsConstructor
public class GitIntegrationAuditor {

    /** Role of the administrator who initiated the installation flow. */
    private static final String ADMIN_ROLE = "ADMIN";

    /** Audit role recorded when a service principal initiates a flow. */
    private static final String SERVICE_ROLE = "MS";

    /** Shared writer joining the business transaction. */
    private final AuditRecorder recorder;

    /** Trusted current and legacy actor classification. */
    private final AuditActorResolver actorResolver;

    /** Trusted request and trace correlation. */
    private final AuditCorrelationResolver correlationResolver;

    /** Records a persisted switch change without installation metadata.
     * @param integration persisted integration
     * @param enabledBefore switch captured before mutation
     */
    public void enabledChanged(final GitIntegration integration, final boolean enabledBefore) {
        record(integration, actorResolver.current(),
                Map.of("enabled", enabledBefore, "status", integration.getStatus().name()),
                Map.of("enabled", integration.isEnabled(), "status", integration.getStatus().name()));
    }

    /** Captures only detached, non-secret installation display values.
     * @param integration existing integration before mapper mutation
     * @return plain enabled, status and organization snapshot
     */
    public static Map<String, Object> installationSnapshot(final GitIntegration integration) {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("enabled", integration.isEnabled());
        snapshot.put("status", integration.getStatus().name());
        snapshot.put("organization", integration.getOrganization());
        return snapshot;
    }

    /** Records a verified link using the trusted flow initiator when present.
     * @param integration persisted integration owned by the flow tenant
     * @param before detached prior snapshot, or null for first installation
     * @param requestedBy initiator retained by the installation flow
     */
    public void installationCompleted(final GitIntegration integration,
                                      final Map<String, Object> before, final String requestedBy) {
        AuditActor actor = resolveFlowActor(requestedBy);
        Map<String, Object> after = installationSnapshot(integration);
        after.put("installation_linked", true);
        record(integration, actor, before, after);
    }

    /** Resolves persisted initiators without requiring callback authentication.
     * @param requestedBy trusted initiator identifier from the flow
     * @return explicit initiator or shared current-actor fallback
     */
    private AuditActor resolveFlowActor(final String requestedBy) {
        if (!StringUtils.hasText(requestedBy)) {
            return actorResolver.current();
        }
        String normalizedActorId = requestedBy.trim();
        AuditActorKind kind = AuditActorResolver.resolveKind(normalizedActorId);
        String role = switch (kind) {
            case PERSON -> ADMIN_ROLE;
            case SERVICE -> SERVICE_ROLE;
            case SYSTEM -> null;
        };
        return AuditActor.builder().actorId(normalizedActorId).actorKind(kind)
                .actorRole(role).build();
    }

    /** Writes an allowlisted record with the trusted persisted tenant.
     * @param integration source of tenant and human display label
     * @param actor resolved trusted identity
     * @param before prior plain values, or null on creation
     * @param after resulting plain values
     */
    private void record(final GitIntegration integration, final AuditActor actor,
                        final Map<String, Object> before, final Map<String, Object> after) {
        recorder.record(AuditRecord.builder()
                .organizationId(integration.getOrganizationId())
                .eventType(AuditActions.GIT_INTEGRATION_CHANGED)
                .entityType(AuditEntityTypes.GIT_INTEGRATION)
                .entityKey(AuditKeys.gitIntegration())
                .entityLabel(integration.getOrganization())
                .actorId(actor.getActorId())
                .actorRole(actor.getActorRole())
                .actorKind(actor.getActorKind())
                .correlationId(correlationResolver.current())
                .oldValue(before)
                .newValue(after)
                .build());
    }
}
