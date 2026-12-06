package ar.edu.utn.frc.tup.p4.administration.services.audit.llm;

import ar.edu.utn.frc.tup.p4.administration.dtos.llm.provider.ProviderCredentialSummaryDto;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditActions;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditActorResolver;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditCorrelationResolver;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditEntityTypes;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditInvocationContext;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditKeys;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditRecord;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditRecord.AuditRecordBuilder;
import ar.edu.utn.frc.tup.p4.administration.services.audit.FacadeAuditWriter;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/** Records remote credential mutations using only safe summary metadata. */
@Component
@RequiredArgsConstructor
public class LlmCredentialAuditor {

    /** Independent transaction writer for already completed remote actions. */
    private final FacadeAuditWriter writer;
    /** Shared trusted actor identity policy. */
    private final AuditActorResolver actorResolver;
    /** Trusted request and trace correlation. */
    private final AuditCorrelationResolver correlationResolver;

    /** Resolves tenant and actor before calling T07 so missing context fails first.
     * @return immutable context snapshot for audit persistence
     */
    public AuditInvocationContext captureContext() {
        return AuditInvocationContext.capture(actorResolver, correlationResolver);
    }

    /** Records successful creation without access to configuration or secrets.
     * @param summary safe metadata returned by T07
     */
    public void created(final ProviderCredentialSummaryDto summary) {
        created(captureContext(), summary);
    }

    /** Records creation using context captured prior to the T07 call.
     * @param context pre-captured tenant and actor metadata
     * @param summary safe metadata returned by T07
     */
    public void created(final AuditInvocationContext context, final ProviderCredentialSummaryDto summary) {
        Map<String, Object> after = metadata(summary.getCredentialId(), summary);
        after.put("credentials_provided", true);
        writer.write(record(context, summary.getCredentialId(), summary)
                .eventType(AuditActions.LLM_CREDENTIAL_CREATED).newValue(after).build());
    }

    /** Records successful disabling using metadata read before the remote call.
     * @param credentialId disabled credential identifier
     * @param summary prior metadata, or null when absent from the remote list
     */
    public void deleted(final UUID credentialId, final ProviderCredentialSummaryDto summary) {
        deleted(captureContext(), credentialId, summary);
    }

    /** Records disabling using context captured prior to the T07 call.
     * @param context pre-captured tenant and actor metadata
     * @param credentialId disabled credential identifier
     * @param summary prior metadata, or null when absent from the remote list
     */
    public void deleted(final AuditInvocationContext context, final UUID credentialId,
                        final ProviderCredentialSummaryDto summary) {
        writer.write(record(context, credentialId, summary).eventType(AuditActions.LLM_CREDENTIAL_DELETED)
                .oldValue(summary == null ? null : metadata(credentialId, summary))
                .newValue(Map.of("status", "DISABLED")).build());
    }

    /** Explicitly allowlists metadata instead of serializing upstream objects.
     * @param credentialId credential identifier
     * @param summary optional safe summary
     * @return plain snapshot with no request data
     */
    private Map<String, Object> metadata(final UUID credentialId, final ProviderCredentialSummaryDto summary) {
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("credential_id", credentialId.toString());
        if (summary != null) {
            values.put("provider_key", summary.getProviderKey());
            values.put("display_name", summary.getDisplayName());
            values.put("status", summary.getStatus());
        }
        return values;
    }

    /** Builds trusted routing fields after the remote mutation has succeeded.
     * @param context pre-captured tenant and actor metadata
     * @param credentialId credential identifier for the readable fallback
     * @param summary optional safe display metadata
     * @return common fields without snapshots or an action
     */
    private AuditRecordBuilder record(final AuditInvocationContext context, final UUID credentialId,
                                      final ProviderCredentialSummaryDto summary) {
        AuditInvocationContext resolved = Objects.requireNonNull(context, "Audit context must not be null");
        String key = entityKey(credentialId, summary);
        String label = summary != null && StringUtils.hasText(summary.getDisplayName())
                ? summary.getDisplayName() : null;
        return AuditRecord.builder()
                .organizationId(resolved.getOrganizationId())
                .entityType(AuditEntityTypes.LLM_CREDENTIAL)
                .entityKey(key)
                .entityLabel(label)
                .actorId(resolved.getActor().getActorId())
                .actorRole(resolved.getActor().getActorRole())
                .actorKind(resolved.getActor().getActorKind())
                .correlationId(resolved.getCorrelationId());
    }

    /** Uses human metadata when complete, otherwise a prefixed short ID.
     * @param credentialId credential identifier
     * @param summary optional safe display metadata
     * @return readable credential key, never a bare UUID
     */
    private String entityKey(final UUID credentialId, final ProviderCredentialSummaryDto summary) {
        if (summary != null && StringUtils.hasText(summary.getProviderKey())
                && StringUtils.hasText(summary.getDisplayName())) {
            return AuditKeys.credential(summary.getProviderKey(), summary.getDisplayName());
        }
        return AuditKeys.credential(credentialId);
    }
}
