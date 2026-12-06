package ar.edu.utn.frc.tup.p4.administration.services.llm.provider.impl;

import ar.edu.utn.frc.tup.p4.administration.dtos.llm.provider.CreateProviderCredentialRequestDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.llm.provider.DiscoveredModelDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.llm.provider.ProviderCredentialSummaryDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.llm.provider.ProviderSummaryDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.llm.provider.TestModelRequestDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.llm.provider.TestModelResponseDto;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class DefaultLlmProviderClientTest {

    private DefaultLlmProviderClient client;

    @BeforeEach
    void setUp() {
        client = new DefaultLlmProviderClient();
    }

    @Test
    @DisplayName("listInstalledProviders returns empty list")
    void listInstalledProviders_defaultInvocation_returnsEmptyList() {
        // GIVEN

        // WHEN
        List<ProviderSummaryDto> result = client.listInstalledProviders();

        // THEN
        assertThat(result).isNotNull().isEmpty();
    }

    @Test
    @DisplayName("listProviderCredentials returns empty list")
    void listProviderCredentials_defaultInvocation_returnsEmptyList() {
        // GIVEN

        // WHEN
        List<ProviderCredentialSummaryDto> result = client.listProviderCredentials();

        // THEN
        assertThat(result).isNotNull().isEmpty();
    }

    @Test
    @DisplayName("createProviderCredential with valid payload returns populated summary")
    void createProviderCredential_validRequest_returnsPopulatedSummary() {
        // GIVEN
        CreateProviderCredentialRequestDto request = CreateProviderCredentialRequestDto.builder()
                .providerKey("openai")
                .displayName("OpenAI Prod")
                .secrets(Map.of("apiKey", "sk-test-12345"))
                .build();

        // WHEN
        ProviderCredentialSummaryDto result = client.createProviderCredential(request);

        // THEN
        assertThat(result).isNotNull();
        assertThat(result.getCredentialId()).isNotNull();
        assertThat(result.getProviderKey()).isEqualTo("openai");
        assertThat(result.getDisplayName()).isEqualTo("OpenAI Prod");
        assertThat(result.getStatus()).isEqualTo("ACTIVE");
    }

    @Test
    @DisplayName("createProviderCredential with null values returns fallback defaults")
    void createProviderCredential_nullRequestAndFields_returnsFallbackDefaults() {
        // GIVEN
        CreateProviderCredentialRequestDto nullFieldsRequest = CreateProviderCredentialRequestDto.builder().build();

        // WHEN
        ProviderCredentialSummaryDto fromNull = client.createProviderCredential(null);
        ProviderCredentialSummaryDto fromEmpty = client.createProviderCredential(nullFieldsRequest);

        // THEN
        assertThat(fromNull).isNotNull();
        assertThat(fromNull.getProviderKey()).isEqualTo("unknown");
        assertThat(fromNull.getDisplayName()).isEqualTo("default");
        assertThat(fromNull.getStatus()).isEqualTo("ACTIVE");

        assertThat(fromEmpty).isNotNull();
        assertThat(fromEmpty.getProviderKey()).isEqualTo("unknown");
        assertThat(fromEmpty.getDisplayName()).isEqualTo("default");
        assertThat(fromEmpty.getStatus()).isEqualTo("ACTIVE");
    }

    @Test
    @DisplayName("disableProviderCredential executes without exception")
    void disableProviderCredential_givenId_executesSilently() {
        // GIVEN
        UUID credentialId = UUID.randomUUID();

        // WHEN & THEN
        client.disableProviderCredential(credentialId);
        client.disableProviderCredential(null);
    }

    @Test
    @DisplayName("discoverProviderModels returns empty list")
    void discoverProviderModels_defaultInvocation_returnsEmptyList() {
        // GIVEN
        UUID credentialId = UUID.randomUUID();

        // WHEN
        List<DiscoveredModelDto> result = client.discoverProviderModels(credentialId);

        // THEN
        assertThat(result).isNotNull().isEmpty();
    }

    @Test
    @DisplayName("testProviderModel with valid request returns OK outcome")
    void testProviderModel_validRequest_returnsOkOutcome() {
        // GIVEN
        UUID credentialId = UUID.randomUUID();
        TestModelRequestDto request = TestModelRequestDto.builder()
                .modelId("gpt-4o")
                .build();

        // WHEN
        TestModelResponseDto response = client.testProviderModel(credentialId, request);

        // THEN
        assertThat(response).isNotNull();
        assertThat(response.getModelId()).isEqualTo("gpt-4o");
        assertThat(response.isSuccess()).isTrue();
        assertThat(response.getLatencyMs()).isZero();
    }

    @Test
    @DisplayName("testProviderModel with null request uses fallback defaults")
    void testProviderModel_nullRequestAndFields_returnsFallbackDefaults() {
        // GIVEN
        UUID credentialId = UUID.randomUUID();
        TestModelRequestDto emptyRequest = TestModelRequestDto.builder().build();

        // WHEN
        TestModelResponseDto nullResponse = client.testProviderModel(credentialId, null);
        TestModelResponseDto emptyResponse = client.testProviderModel(credentialId, emptyRequest);

        // THEN
        assertThat(nullResponse).isNotNull();
        assertThat(nullResponse.getModelId()).isEqualTo("unknown");
        assertThat(emptyResponse).isNotNull();
        assertThat(emptyResponse.getModelId()).isEqualTo("unknown");
    }
}
