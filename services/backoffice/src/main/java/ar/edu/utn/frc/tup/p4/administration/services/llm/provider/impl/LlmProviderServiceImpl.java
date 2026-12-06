package ar.edu.utn.frc.tup.p4.administration.services.llm.provider.impl;

import ar.edu.utn.frc.tup.p4.administration.dtos.llm.provider.CreateProviderCredentialRequestDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.llm.provider.DiscoveredModelDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.llm.provider.ProviderCredentialSummaryDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.llm.provider.ProviderSummaryDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.llm.provider.TestModelRequestDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.llm.provider.TestModelResponseDto;
import ar.edu.utn.frc.tup.p4.administration.exceptions.llm.provider.LlmProviderException;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditInvocationContext;
import ar.edu.utn.frc.tup.p4.administration.services.audit.llm.LlmCredentialAuditor;
import ar.edu.utn.frc.tup.p4.administration.services.llm.provider.LlmProviderClient;
import ar.edu.utn.frc.tup.p4.administration.services.llm.provider.LlmProviderService;
import ar.edu.utn.frc.tup.p4.common.dtos.PageDto;
import ar.edu.utn.frc.tup.p4.common.dtos.PageQueryDto;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/**
 * Implementation of {@link LlmProviderService} that orchestrates credential
 * management and validation through the upstream LLM service client.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class LlmProviderServiceImpl implements LlmProviderService {

    /**
     * Page size of the provider and credential lists when the caller sends none.
     */
    private static final int DEFAULT_PAGE_SIZE = 10;

    /**
     * Outbound client to the upstream LLM service.
     */
    private final LlmProviderClient client;

    /** Builds safe credential audit records after remote success. */
    private final LlmCredentialAuditor auditor;

    /**
     * {@inheritDoc}
     */
    @Override
    public PageDto<ProviderSummaryDto> getProviders(PageQueryDto query) {
        List<ProviderSummaryDto> providers = client.listInstalledProviders();
        if (providers == null) {
            providers = List.of();
        }
        List<ProviderSummaryDto> ordered = providers.stream()
                .sorted(Comparator.comparing(ProviderSummaryDto::getProviderKey,
                        Comparator.nullsLast(Comparator.naturalOrder())))
                .toList();
        return PageDto.of(ordered, query.resolvedPage(), query.resolvedSize(DEFAULT_PAGE_SIZE));
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public PageDto<ProviderCredentialSummaryDto> getCredentials(PageQueryDto query) {
        List<ProviderCredentialSummaryDto> credentials = client.listProviderCredentials();
        if (credentials == null) {
            credentials = List.of();
        }
        List<ProviderCredentialSummaryDto> ordered = credentials.stream()
                .sorted(Comparator.comparing(ProviderCredentialSummaryDto::getCredentialId,
                        Comparator.nullsLast(Comparator.naturalOrder())))
                .toList();
        return PageDto.of(ordered, query.resolvedPage(), query.resolvedSize(DEFAULT_PAGE_SIZE));
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public ProviderCredentialSummaryDto createCredential(CreateProviderCredentialRequestDto request) {
        if (request == null) {
            throw new LlmProviderException(HttpStatus.BAD_REQUEST, "Credential request body cannot be null");
        }
        if (request.getProviderKey() == null || request.getProviderKey().isBlank()) {
            throw new LlmProviderException(HttpStatus.BAD_REQUEST, "provider_key cannot be blank");
        }
        if (request.getDisplayName() == null || request.getDisplayName().isBlank()) {
            throw new LlmProviderException(HttpStatus.BAD_REQUEST, "display_name cannot be blank");
        }

        AuditInvocationContext auditContext = auditor.captureContext();
        ProviderCredentialSummaryDto created = client.createProviderCredential(request);
        auditor.created(auditContext, created);
        return created;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void disableCredential(UUID credentialId) {
        if (credentialId == null) {
            throw new LlmProviderException(HttpStatus.BAD_REQUEST, "credential_id cannot be null");
        }
        AuditInvocationContext auditContext = auditor.captureContext();
        ProviderCredentialSummaryDto before = credentialBeforeDisable(credentialId);
        client.disableProviderCredential(credentialId);
        if (before == null || !"DISABLED".equalsIgnoreCase(before.getStatus())) {
            auditor.deleted(auditContext, credentialId, before);
        }
    }

    /** Reads optional audit metadata without blocking the remote mutation.
     * @param credentialId credential whose prior state is requested
     * @return safe prior summary, or null when unavailable
     */
    private ProviderCredentialSummaryDto credentialBeforeDisable(final UUID credentialId) {
        try {
            List<ProviderCredentialSummaryDto> credentials = client.listProviderCredentials();
            return credentials == null ? null : credentials.stream()
                    .filter(credential -> credentialId.equals(credential.getCredentialId()))
                    .findFirst().orElse(null);
        } catch (RuntimeException exception) {
            log.warn("Credential audit metadata unavailable; proceeding with disable");
            return null;
        }
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public List<DiscoveredModelDto> discoverModels(UUID credentialId) {
        if (credentialId == null) {
            throw new LlmProviderException(HttpStatus.BAD_REQUEST, "credential_id cannot be null");
        }
        List<DiscoveredModelDto> models = client.discoverProviderModels(credentialId);
        if (models == null) {
            return List.of();
        }
        return models;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public TestModelResponseDto testModel(UUID credentialId, TestModelRequestDto request) {
        if (credentialId == null) {
            throw new LlmProviderException(HttpStatus.BAD_REQUEST, "credential_id cannot be null");
        }
        if (request == null || request.getModelId() == null || request.getModelId().isBlank()) {
            throw new LlmProviderException(HttpStatus.BAD_REQUEST, "model_id cannot be blank");
        }
        return client.testProviderModel(credentialId, request);
    }
}
