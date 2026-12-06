package ar.edu.utn.frc.tup.p4.administration.services.llm.provider.impl;

import ar.edu.utn.frc.tup.p4.administration.dtos.llm.provider.CreateProviderCredentialRequestDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.llm.provider.DiscoveredModelDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.llm.provider.ProviderCredentialSummaryDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.llm.provider.ProviderSummaryDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.llm.provider.TestModelRequestDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.llm.provider.TestModelResponseDto;
import ar.edu.utn.frc.tup.p4.administration.services.llm.provider.LlmProviderClient;
import java.util.List;
import java.util.UUID;
import lombok.NoArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * Default fallback implementation of {@link LlmProviderClient}.
 * Supplies safe in-memory defaults and backs off when a dedicated M2M
 * client is registered.
 */
@Slf4j
@NoArgsConstructor
public class DefaultLlmProviderClient implements LlmProviderClient {

    /**
     * {@inheritDoc}
     */
    @Override
    public List<ProviderSummaryDto> listInstalledProviders() {
        return List.of();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public List<ProviderCredentialSummaryDto> listProviderCredentials() {
        return List.of();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public ProviderCredentialSummaryDto createProviderCredential(CreateProviderCredentialRequestDto request) {
        String providerKey = (request != null && request.getProviderKey() != null)
                ? request.getProviderKey()
                : "unknown";
        String displayName = (request != null && request.getDisplayName() != null)
                ? request.getDisplayName()
                : "default";

        return ProviderCredentialSummaryDto.builder()
                .credentialId(UUID.randomUUID())
                .providerKey(providerKey)
                .displayName(displayName)
                .status("ACTIVE")
                .build();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void disableProviderCredential(UUID credentialId) {
        log.debug("disableProviderCredential called for ID: {}", credentialId);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public List<DiscoveredModelDto> discoverProviderModels(UUID credentialId) {
        return List.of();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public TestModelResponseDto testProviderModel(UUID credentialId, TestModelRequestDto request) {
        String modelId = (request != null && request.getModelId() != null)
                ? request.getModelId()
                : "unknown";

        return TestModelResponseDto.builder()
                .modelId(modelId)
                .success(true)
                .latencyMs(0L)
                .build();
    }
}
