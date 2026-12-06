package ar.edu.utn.frc.tup.p4.administration.services.llm.provider;

import ar.edu.utn.frc.tup.p4.administration.dtos.llm.provider.CreateProviderCredentialRequestDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.llm.provider.DiscoveredModelDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.llm.provider.ProviderCredentialSummaryDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.llm.provider.ProviderSummaryDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.llm.provider.TestModelRequestDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.llm.provider.TestModelResponseDto;
import ar.edu.utn.frc.tup.p4.common.dtos.PageDto;
import ar.edu.utn.frc.tup.p4.common.dtos.PageQueryDto;
import java.util.List;
import java.util.UUID;

/**
 * Application service for managing LLM providers, credentials and model discovery.
 */
public interface LlmProviderService {

    /**
     * Retrieves one page of the available LLM providers, ordered by provider key.
     *
     * @param query page and size requested, the default size is 10
     * @return page envelope of provider summaries
     */
    PageDto<ProviderSummaryDto> getProviders(PageQueryDto query);

    /**
     * Retrieves one page of the configured credentials without secret values,
     * ordered by credential id.
     *
     * @param query page and size requested, the default size is 10
     * @return page envelope of credential summaries
     */
    PageDto<ProviderCredentialSummaryDto> getCredentials(PageQueryDto query);

    /**
     * Registers a new provider credential.
     *
     * @param request configuration and secret material
     * @return summary of the created credential
     */
    ProviderCredentialSummaryDto createCredential(CreateProviderCredentialRequestDto request);

    /**
     * Disables a provider credential by ID.
     *
     * @param credentialId identifier of the credential
     */
    void disableCredential(UUID credentialId);

    /**
     * Discovers models available for a given credential.
     *
     * @param credentialId identifier of the credential
     * @return list of discovered models
     */
    List<DiscoveredModelDto> discoverModels(UUID credentialId);

    /**
     * Executes a connectivity test for a model using a credential.
     *
     * @param credentialId identifier of the credential
     * @param request      test parameters
     * @return test outcome
     */
    TestModelResponseDto testModel(UUID credentialId, TestModelRequestDto request);
}
