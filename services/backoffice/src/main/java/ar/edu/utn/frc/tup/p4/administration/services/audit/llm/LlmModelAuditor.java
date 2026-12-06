package ar.edu.utn.frc.tup.p4.administration.services.audit.llm;

import ar.edu.utn.frc.tup.p4.administration.dtos.llm.model.LlmModelDto;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditActions;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditActorResolver;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditCorrelationResolver;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditEntityTypes;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditInvocationContext;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditKeys;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditRecord;
import ar.edu.utn.frc.tup.p4.administration.services.audit.FacadeAuditWriter;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/** Records successful T07 model mutations in independent local transactions. */
@Component
@RequiredArgsConstructor
public class LlmModelAuditor {

    /** Explicit marker for display metadata unavailable from T07. */
    private static final String UNKNOWN = "unknown";
    /** Independent writer for actions which cannot be rolled back remotely. */
    private final FacadeAuditWriter writer;
    /** Shared trusted identity policy. */
    private final AuditActorResolver actorResolver;
    /** Shared trusted request correlation. */
    private final AuditCorrelationResolver correlationResolver;

    /** Resolves tenant and actor before calling T07 so missing context fails first.
     * @return immutable context snapshot for audit persistence
     */
    public AuditInvocationContext captureContext() {
        return AuditInvocationContext.capture(actorResolver, correlationResolver);
    }

    /** Records the deployed model, never credential contents.
     * @param model successful T07 response
     * @param credentialId safe reference from the deployment request
     */
    public void created(LlmModelDto model, UUID credentialId) {
        created(captureContext(), model, credentialId);
    }

    /** Records the deployed model using context captured prior to the T07 call.
     * @param context pre-captured tenant and actor metadata
     * @param model successful T07 response
     * @param credentialId safe reference from the deployment request
     */
    public void created(AuditInvocationContext context, LlmModelDto model, UUID credentialId) {
        Map<String, Object> after = snapshot(model.getId(), model);
        after.put("credential_id", text(credentialId));
        writer.write(entry(context, AuditActions.LLM_MODEL_CREATED, model.getId(), model)
                .newValue(after).build());
    }

    /** Records activation using prior metadata when the pre-read succeeded.
     * @param modelId requested model identifier
     * @param before target before activation, or null
     * @param previousActive displaced model, or null
     * @param after successful activation response
     */
    public void activated(UUID modelId, LlmModelDto before,
                          LlmModelDto previousActive, LlmModelDto after) {
        activated(captureContext(), modelId, before, previousActive, after);
    }

    /** Records activation using context captured prior to the T07 call.
     * @param context pre-captured tenant and actor metadata
     * @param modelId requested model identifier
     * @param before target before activation, or null
     * @param previousActive displaced model, or null
     * @param after successful activation response */
    public void activated(AuditInvocationContext context, UUID modelId, LlmModelDto before,
                          LlmModelDto previousActive, LlmModelDto after) {
        Map<String, Object> oldValue = new LinkedHashMap<>();
        oldValue.put("id", text(modelId));
        oldValue.put("status", before == null ? null : text(before.getStatus()));
        oldValue.put("previous_active_model_id", previousActive == null ? null : text(previousActive.getId()));
        oldValue.put("previous_active_label", previousActive == null ? null : label(previousActive.getId(), previousActive));
        Map<String, Object> newValue = new LinkedHashMap<>();
        newValue.put("id", text(modelId));
        newValue.put("status", text(after.getStatus()));
        writer.write(entry(context, AuditActions.LLM_MODEL_ACTIVATED, modelId,
                before == null ? after : before).oldValue(oldValue).newValue(newValue).build());
    }

    /** Records successful deletion with safe metadata from its pre-read.
     * @param modelId requested model identifier
     * @param before target before deletion, or null
     */
    public void deleted(UUID modelId, LlmModelDto before) {
        deleted(captureContext(), modelId, before);
    }

    /** Records deletion using context captured prior to the T07 call.
     * @param context pre-captured tenant and actor metadata
     * @param modelId requested model identifier
     * @param before target before deletion, or null
     */
    public void deleted(AuditInvocationContext context, UUID modelId, LlmModelDto before) {
        writer.write(entry(context, AuditActions.LLM_MODEL_DELETED, modelId, before)
                .oldValue(snapshot(modelId, before)).build());
    }

    /** Builds only allowlisted plain values, including readable max_tokens.
     * @param modelId known remote identifier
     * @param model optional remote metadata
     * @return independent snapshot, never a DTO
     */
    private Map<String, Object> snapshot(UUID modelId, LlmModelDto model) {
        Map<String, Object> value = new LinkedHashMap<>();
        value.put("id", text(modelId));
        value.put("provider", model == null ? null : model.getProvider());
        value.put("model_name", model == null ? null : model.getModelName());
        value.put("model_version", model == null ? null : model.getModelVersion());
        value.put("function", model == null ? null : text(model.getFunction()));
        value.put("status", model == null ? null : text(model.getStatus()));
        value.put("temperature", model == null ? null : model.getTemperature());
        value.put("max_tokens", model == null ? null : model.getMaxTokens());
        return value;
    }

    /** Builds common routing fields after remote success.
     * @param context pre-captured tenant and actor metadata
     * @param action successful action
     * @param modelId remote identifier
     * @param model optional display metadata
     * @return builder pre-populated with routing fields */
    private AuditRecord.AuditRecordBuilder entry(AuditInvocationContext context, String action,
                                                 UUID modelId, LlmModelDto model) {
        AuditInvocationContext resolved = Objects.requireNonNull(context, "Audit context must not be null");
        String provider = known(model == null ? null : model.getProvider(), UNKNOWN);
        String name = known(model == null ? null : model.getModelName(), "model-" + modelId);
        String version = known(model == null ? null : model.getModelVersion(), UNKNOWN);
        return AuditRecord.builder()
                .organizationId(resolved.getOrganizationId())
                .eventType(action).entityType(AuditEntityTypes.LLM_MODEL)
                .entityKey(AuditKeys.model(provider, name, version))
                .entityLabel(label(modelId, model))
                .actorId(resolved.getActor().getActorId())
                .actorRole(resolved.getActor().getActorRole())
                .actorKind(resolved.getActor().getActorKind())
                .correlationId(resolved.getCorrelationId());
    }

    /** Keeps the human label available even when T07 omits optional metadata.
     * @param modelId known identifier
     * @param model optional display metadata
     * @return label at the moment of the action
     */
    private String label(UUID modelId, LlmModelDto model) {
        return known(model == null ? null : model.getModelName(), "model-" + modelId) + " "
                + known(model == null ? null : model.getModelVersion(), UNKNOWN) + " ("
                + known(model == null ? null : model.getProvider(), UNKNOWN) + ")";
    }

    /** Converts identifiers and enums to plain nullable strings.
     * @param value identifier or enum
     * @return plain string, or null
     */
    private String text(Object value) {
        return value == null ? null : value.toString();
    }

    /** Supplies an explicit fallback without altering snapshot values.
     * @param value optional display component
     * @param fallback known fallback component
     * @return nonblank display component
     */
    private String known(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }
}
