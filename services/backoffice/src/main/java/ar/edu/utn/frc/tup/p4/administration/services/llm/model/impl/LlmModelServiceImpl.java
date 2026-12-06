package ar.edu.utn.frc.tup.p4.administration.services.llm.model.impl;

import ar.edu.utn.frc.tup.p4.administration.dtos.llm.model.DeployModelRequestDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.llm.model.LlmModelDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.llm.model.LlmModelStatus;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditInvocationContext;
import ar.edu.utn.frc.tup.p4.administration.services.audit.llm.LlmModelAuditor;
import ar.edu.utn.frc.tup.p4.administration.services.llm.model.LlmAdminClient;
import ar.edu.utn.frc.tup.p4.administration.services.llm.model.LlmModelService;
import ar.edu.utn.frc.tup.p4.common.dtos.PageDto;
import ar.edu.utn.frc.tup.p4.common.dtos.PageQueryDto;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Implementation of {@link LlmModelService} that orchestrates the ADMIN model
 * screen delegating to the LLM service client. Input is validated once, at the
 * HTTP edge, by Bean Validation on {@link DeployModelRequestDto}; lifecycle rules
 * belong to T07.
 */
@Service
@RequiredArgsConstructor
public class LlmModelServiceImpl implements LlmModelService {

    /** Page size of the model list when the caller sends none. */
    private static final int DEFAULT_PAGE_SIZE = 10;

    /** Outbound client to the LLM service admin endpoints. */
    private final LlmAdminClient client;

    /** Safe audit records written only after successful remote mutations. */
    private final LlmModelAuditor auditor;

    /**
     * {@inheritDoc}
     */
    @Override
    public PageDto<LlmModelDto> getModels(PageQueryDto query) {
        List<LlmModelDto> models = client.listEvaluatorModels();
        return PageDto.of(models, query.resolvedPage(), query.resolvedSize(DEFAULT_PAGE_SIZE));
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Optional<LlmModelDto> getActiveModel() {
        return client.findActiveModel();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public LlmModelDto activateModel(UUID modelId) {
        AuditInvocationContext auditContext = auditor.captureContext();
        List<LlmModelDto> models = modelsBeforeMutation();
        LlmModelDto before = findModel(models, modelId);
        LlmModelDto previousActive = models.stream()
                .filter(model -> model.getStatus() == LlmModelStatus.ACTIVE)
                .findFirst().orElse(null);
        LlmModelDto activated = client.activateModel(modelId);
        if (before == null || before.getStatus() != LlmModelStatus.ACTIVE) {
            auditor.activated(auditContext, modelId, before, previousActive, activated);
        }
        return activated;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void deleteModel(UUID modelId) {
        AuditInvocationContext auditContext = auditor.captureContext();
        LlmModelDto before = findModel(modelsBeforeMutation(), modelId);
        client.deleteModel(modelId);
        auditor.deleted(auditContext, modelId, before);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public LlmModelDto deployModel(DeployModelRequestDto request) {
        AuditInvocationContext auditContext = auditor.captureContext();
        LlmModelDto deployed = client.deployModel(request);
        auditor.created(auditContext, deployed, request.getCredentialId());
        return deployed;
    }

    /** Reads optional audit metadata without blocking a remote mutation.
     * @return available models, or an empty list on a failed pre-read
     */
    private List<LlmModelDto> modelsBeforeMutation() {
        try {
            List<LlmModelDto> models = client.listEvaluatorModels();
            return models == null ? List.of() : models.stream().filter(Objects::nonNull).toList();
        } catch (RuntimeException exception) {
            // Only this read is best-effort; mutation errors propagate unchanged.
            return List.of();
        }
    }

    /** Finds optional prior metadata without treating absence as a failure.
     * @param models available remote models
     * @param modelId requested identifier
     * @return matching model, or null
     */
    private LlmModelDto findModel(List<LlmModelDto> models, UUID modelId) {
        return models.stream().filter(model -> Objects.equals(model.getId(), modelId))
                .findFirst().orElse(null);
    }
}
