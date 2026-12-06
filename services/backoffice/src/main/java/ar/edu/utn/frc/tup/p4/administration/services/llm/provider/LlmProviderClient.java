package ar.edu.utn.frc.tup.p4.administration.services.llm.provider;

import ar.edu.utn.frc.tup.p4.administration.dtos.llm.provider.CreateProviderCredentialRequestDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.llm.provider.DiscoveredModelDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.llm.provider.ProviderCredentialSummaryDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.llm.provider.ProviderSummaryDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.llm.provider.TestModelRequestDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.llm.provider.TestModelResponseDto;
import java.util.List;
import java.util.UUID;

/**
 * Outbound client contract to manage LLM providers and credentials
 * on the upstream LLM Service (T07).
 */
public interface LlmProviderClient {

    /**
     * Lists all providers supported/installed on the LLM service.
     *
     * @return list of provider summaries
     */
    List<ProviderSummaryDto> listInstalledProviders();

    /**
     * Lists all configured provider credentials without revealing secret material.
     *
     * @return list of provider credential summaries
     */
    List<ProviderCredentialSummaryDto> listProviderCredentials();

    /**
     * Registers a new provider credential on the LLM service.
     *
     * @param request credential payload with secrets
     * @return summary of the created credential
     */
    ProviderCredentialSummaryDto createProviderCredential(CreateProviderCredentialRequestDto request);

    /**
     * Disables an active provider credential.
     *
     * @param credentialId unique identifier of the credential to disable
     */
    void disableProviderCredential(UUID credentialId);

    /**
     * Discovers available models using an active credential.
     *
     * @param credentialId unique identifier of the credential
     * @return list of discovered models
     */
    List<DiscoveredModelDto> discoverProviderModels(UUID credentialId);

    /**
     * Performs a short connectivity test for a specific model through a credential.
     *
     * @param credentialId unique identifier of the credential
     * @param request      model selection and testing configuration
     * @return test outcome and latency details
     */
    TestModelResponseDto testProviderModel(UUID credentialId, TestModelRequestDto request);
}
