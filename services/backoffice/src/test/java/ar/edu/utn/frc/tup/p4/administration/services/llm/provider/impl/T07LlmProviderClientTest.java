package ar.edu.utn.frc.tup.p4.administration.services.llm.provider.impl;

import ar.edu.utn.frc.tup.p4.administration.configs.llm.client.T07ClientProperties;
import ar.edu.utn.frc.tup.p4.administration.dtos.llm.provider.CreateProviderCredentialRequestDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.llm.provider.DiscoveredModelDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.llm.provider.ProviderCredentialSummaryDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.llm.provider.ProviderSummaryDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.llm.provider.TestModelRequestDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.llm.provider.TestModelResponseDto;
import ar.edu.utn.frc.tup.p4.administration.exceptions.llm.provider.LlmProviderException;
import ar.edu.utn.frc.tup.p4.administration.services.llm.client.T07ErrorTranslator;
import ar.edu.utn.frc.tup.p4.administration.services.llm.client.T07RestClientFactory;
import ar.edu.utn.frc.tup.p4.common.integration.ServiceTokenProvider;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder;
import com.github.tomakehurst.wiremock.http.Fault;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.RestClient;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.delete;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.noContent;
import static com.github.tomakehurst.wiremock.client.WireMock.ok;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Tests of the real {@link T07LlmProviderClient} against WireMock
 * (04-T2): provider listing, credentials management, model discovery and
 * connectivity testing, verifying both ApiPage wrapper and bare array
 * shapes, plus snake_case and camelCase wire deserialization. The
 * {@code T07_*} fixtures copy what T07 really answers (audit BO-003,
 * BO-004, BO-005).
 */
@Tag("unit")
class T07LlmProviderClientTest {

    private static final String ADMIN = "/api/llm/admin";
    private static final UUID CREDENTIAL_ID = UUID.fromString("9b1e2c3a-0000-4000-8000-000000000020");
    private static final String CREDENTIALS_URL = ADMIN + "/provider-credentials";
    private static final String DISCOVER_MODELS_URL = CREDENTIALS_URL + "/" + CREDENTIAL_ID + "/discover-models";
    private static final String TEST_MODEL_URL = CREDENTIALS_URL + "/" + CREDENTIAL_ID + "/test-model";
    private static final String SECRET_API_KEY = "sk-secret-12345";
    private static final String CREDENTIAL_DISABLED_DETAIL = "The provider credential is disabled";
    private static final String CREDENTIAL_NOT_FOUND_DETAIL = "Provider credential not found";

    private static final String PROVIDER_SNAKE_JSON = """
            {
              "provider_key": "openai",
              "display_name": "OpenAI",
              "status": "ACTIVE"
            }
            """;

    private static final String PROVIDER_CAMEL_JSON = """
            {
              "providerKey": "openai",
              "displayName": "OpenAI",
              "status": "ACTIVE"
            }
            """;

    private static final String CREDENTIAL_SNAKE_JSON = """
            {
              "credential_id": "9b1e2c3a-0000-4000-8000-000000000020",
              "provider_key": "openai",
              "display_name": "Prod OpenAI Key",
              "status": "ACTIVE",
              "created_at": "2026-09-01T12:00:00Z"
            }
            """;

    private static final String CREDENTIAL_CAMEL_JSON = """
            {
              "credentialId": "9b1e2c3a-0000-4000-8000-000000000020",
              "providerKey": "openai",
              "displayName": "Prod OpenAI Key",
              "status": "ACTIVE",
              "createdAt": "2026-09-01T12:00:00Z"
            }
            """;

    /** ProviderDescriptorResponse of T07: the key travels as "key". */
    private static final String T07_PROVIDER_JSON = """
            {
              "key": "openai-compatible",
              "display_name": "OpenAI compatible",
              "adapter_version": "1",
              "credential_fields": [
                {"key": "apiKey", "label": "API key", "secret": true, "required": true, "hint": "sk-..."}
              ],
              "capabilities": {
                "model_discovery": true, "streaming": true, "structured_json": true, "seed": true,
                "temperature": true, "top_p": true, "top_k": false, "provider_fingerprint": false
              }
            }
            """;

    /** CredentialSummaryResponse of T07: the id travels as "id" and the status as "state". */
    private static final String T07_CREDENTIAL_JSON = """
            {
              "id": "9b1e2c3a-0000-4000-8000-000000000020",
              "provider_key": "openai-compatible",
              "display_name": "OpenAI plataforma",
              "configuration": {"baseUrl": "https://api.openai.com/v1"},
              "mask": "sk-****2345",
              "state": "ACTIVE",
              "created_at": "2026-10-30T12:00:00Z",
              "rotated_at": "2026-10-31T09:00:00Z",
              "models": [
                {"id": "9b1e2c3a-0000-4000-8000-000000000010", "model_id": "gpt-4o-mini", "kind": "chat"}
              ],
              "usage": [
                {"function": "EVALUATOR", "role": "principal",
                 "deployment_id": "9b1e2c3a-0000-4000-8000-000000000010", "model_id": "gpt-4o-mini"}
              ]
            }
            """;

    /** ModelDescriptorResponse of T07, as listed in its ModelPage. */
    private static final String T07_MODEL_JSON = """
            {
              "model_id": "gpt-4o",
              "display_name": "GPT-4o",
              "revision": "2024-08-06",
              "capabilities": {
                "model_discovery": true, "streaming": true, "structured_json": true, "seed": true,
                "temperature": true, "top_p": true, "top_k": false, "provider_fingerprint": false
              },
              "metadata": {"context_window_tokens": 128000}
            }
            """;

    /** A discovered model without display name nor metadata (Anthropic adapter). */
    private static final String T07_BARE_MODEL_JSON = """
            {
              "model_id": "claude-sonnet-4",
              "capabilities": {"model_discovery": true, "streaming": true},
              "metadata": {}
            }
            """;

    /** ChatResponse of T07 to the connectivity test. */
    private static final String T07_CHAT_RESPONSE_JSON = """
            {
              "text": "conexión operativa.",
              "input_tokens": 12,
              "output_tokens": 4
            }
            """;

    private WireMockServer gateway;
    private ObjectMapper objectMapper;
    private T07LlmProviderClient client;
    private RestClient restClient;
    private T07ErrorTranslator translator;

    @BeforeEach
    void setUp() {
        gateway = new WireMockServer(options().dynamicPort());
        gateway.start();
        ServiceTokenProvider tokenProvider = mock(ServiceTokenProvider.class);
        when(tokenProvider.tokenFor("llm-service", "llm.golden-set.manage")).thenReturn("tok-1");
        T07ClientProperties properties = new T07ClientProperties();
        properties.setRetryBackoffMs(0);
        restClient = T07RestClientFactory.create(RestClient.builder(), gateway.baseUrl(),
                properties, tokenProvider);

        objectMapper = new ObjectMapper();
        objectMapper.registerModule(new JavaTimeModule());
        translator = new T07ErrorTranslator(objectMapper);
        client = new T07LlmProviderClient(restClient, translator, objectMapper);
    }

    @AfterEach
    void tearDown() {
        gateway.stop();
    }

    @Test
    @DisplayName("Listing installed providers with ApiPage wrapper maps to DTO list")
    void listInstalledProviders_t07AnswersApiPage_listIsMapped() {
        gateway.stubFor(get(urlEqualTo(ADMIN + "/providers"))
                .willReturn(okJson("{\"items\": [" + PROVIDER_SNAKE_JSON + "]}")));

        List<ProviderSummaryDto> providers = client.listInstalledProviders();

        assertEquals(1, providers.size());
        assertEquals("openai", providers.get(0).getProviderKey());
        assertEquals("OpenAI", providers.get(0).getDisplayName());
        assertEquals("ACTIVE", providers.get(0).getStatus());
    }

    @Test
    @DisplayName("Listing installed providers with bare array fallback maps to DTO list")
    void listInstalledProviders_bareArray_listIsMapped() {
        gateway.stubFor(get(urlEqualTo(ADMIN + "/providers"))
                .willReturn(okJson("[" + PROVIDER_SNAKE_JSON + "]")));

        List<ProviderSummaryDto> providers = client.listInstalledProviders();

        assertEquals(1, providers.size());
        assertEquals("openai", providers.get(0).getProviderKey());
        assertEquals("OpenAI", providers.get(0).getDisplayName());
        assertEquals("ACTIVE", providers.get(0).getStatus());
    }

    @Test
    @DisplayName("Listing installed providers with camelCase fields maps to DTO list")
    void listInstalledProviders_camelCase_listIsMapped() {
        gateway.stubFor(get(urlEqualTo(ADMIN + "/providers"))
                .willReturn(okJson("{\"items\": [" + PROVIDER_CAMEL_JSON + "]}")));

        List<ProviderSummaryDto> providers = client.listInstalledProviders();

        assertEquals(1, providers.size());
        assertEquals("openai", providers.get(0).getProviderKey());
        assertEquals("OpenAI", providers.get(0).getDisplayName());
        assertEquals("ACTIVE", providers.get(0).getStatus());
    }

    @Test
    @DisplayName("Listing installed providers reads the T07 ProviderDescriptorResponse: key becomes provider_key")
    void listInstalledProviders_t07ProviderDescriptor_keyIsMapped() {
        // GIVEN T07 answers its ProviderPage
        gateway.stubFor(get(urlEqualTo(ADMIN + "/providers"))
                .willReturn(okJson("{\"items\": [" + T07_PROVIDER_JSON + "]}")));

        // WHEN
        List<ProviderSummaryDto> providers = client.listInstalledProviders();

        // THEN the extra T07 fields are ignored; T07 sends no provider status
        assertEquals(1, providers.size());
        assertEquals("openai-compatible", providers.get(0).getProviderKey());
        assertEquals("OpenAI compatible", providers.get(0).getDisplayName());
        assertNull(providers.get(0).getStatus());
    }

    @Test
    @DisplayName("Listing provider credentials reads the T07 CredentialSummaryResponse: id and state are mapped")
    void listProviderCredentials_t07CredentialSummary_idAndStateAreMapped() {
        // GIVEN T07 answers its CredentialPage
        gateway.stubFor(get(urlEqualTo(CREDENTIALS_URL))
                .willReturn(okJson("{\"items\": [" + T07_CREDENTIAL_JSON + "]}")));

        // WHEN
        List<ProviderCredentialSummaryDto> credentials = client.listProviderCredentials();

        // THEN
        assertEquals(1, credentials.size());
        assertEquals(CREDENTIAL_ID, credentials.get(0).getCredentialId());
        assertEquals("openai-compatible", credentials.get(0).getProviderKey());
        assertEquals("OpenAI plataforma", credentials.get(0).getDisplayName());
        assertEquals("ACTIVE", credentials.get(0).getStatus());
        assertEquals(Instant.parse("2026-10-30T12:00:00Z"), credentials.get(0).getCreatedAt());
    }

    @Test
    @DisplayName("Creating a credential reads the T07 CredentialSummaryResponse and keeps the facade wire")
    void createProviderCredential_t07CredentialSummary_facadeWireIsKept() throws Exception {
        // GIVEN T07 answers the created credential
        gateway.stubFor(post(urlEqualTo(CREDENTIALS_URL))
                .willReturn(okJson(T07_CREDENTIAL_JSON)));

        // WHEN
        ProviderCredentialSummaryDto created = client.createProviderCredential(createCredentialRequest());

        // THEN the facade still answers credential_id and status
        String serialized = objectMapper.writeValueAsString(created);
        assertEquals(CREDENTIAL_ID, created.getCredentialId());
        assertEquals("ACTIVE", created.getStatus());
        assertTrue(serialized.contains("\"credential_id\":\"" + CREDENTIAL_ID + "\""));
        assertTrue(serialized.contains("\"status\":\"ACTIVE\""));
        assertFalse(serialized.contains("\"state\""));
    }

    @Test
    @DisplayName("Listing installed providers with empty body answers an empty list")
    void listInstalledProviders_noBody_returnsEmptyList() {
        gateway.stubFor(get(urlEqualTo(ADMIN + "/providers"))
                .willReturn(ok()));

        List<ProviderSummaryDto> providers = client.listInstalledProviders();

        assertNotNull(providers);
        assertTrue(providers.isEmpty());
    }

    @Test
    @DisplayName("Listing installed providers with unreadable body throws 502 BAD_GATEWAY")
    void listInstalledProviders_unreadableBody_throws502() {
        gateway.stubFor(get(urlEqualTo(ADMIN + "/providers"))
                .willReturn(ok("invalid-json")));

        LlmProviderException exception = assertThrows(LlmProviderException.class,
                () -> client.listInstalledProviders());

        assertEquals(HttpStatus.BAD_GATEWAY, exception.getStatusCode());
    }

    @Test
    @DisplayName("Listing installed providers with object missing items throws 502 BAD_GATEWAY")
    void listInstalledProviders_missingItemsField_throws502() {
        gateway.stubFor(get(urlEqualTo(ADMIN + "/providers"))
                .willReturn(okJson("{\"invalid\": true}")));

        LlmProviderException exception = assertThrows(LlmProviderException.class,
                () -> client.listInstalledProviders());

        assertEquals(HttpStatus.BAD_GATEWAY, exception.getStatusCode());
    }

    @Test
    @DisplayName("Listing provider credentials with ApiPage wrapper maps to DTOs")
    void listProviderCredentials_t07AnswersApiPage_listIsMapped() {
        gateway.stubFor(get(urlEqualTo(ADMIN + "/provider-credentials"))
                .willReturn(okJson("{\"items\": [" + CREDENTIAL_SNAKE_JSON + "]}")));

        List<ProviderCredentialSummaryDto> credentials = client.listProviderCredentials();

        assertEquals(1, credentials.size());
        assertEquals(CREDENTIAL_ID, credentials.get(0).getCredentialId());
        assertEquals("openai", credentials.get(0).getProviderKey());
        assertEquals("Prod OpenAI Key", credentials.get(0).getDisplayName());
        assertEquals("ACTIVE", credentials.get(0).getStatus());
        assertEquals(Instant.parse("2026-09-01T12:00:00Z"), credentials.get(0).getCreatedAt());
    }

    @Test
    @DisplayName("Listing provider credentials with bare array fallback maps to DTOs")
    void listProviderCredentials_bareArray_listIsMapped() {
        gateway.stubFor(get(urlEqualTo(ADMIN + "/provider-credentials"))
                .willReturn(okJson("[" + CREDENTIAL_SNAKE_JSON + "]")));

        List<ProviderCredentialSummaryDto> credentials = client.listProviderCredentials();

        assertEquals(1, credentials.size());
        assertEquals(CREDENTIAL_ID, credentials.get(0).getCredentialId());
        assertEquals("openai", credentials.get(0).getProviderKey());
        assertEquals("Prod OpenAI Key", credentials.get(0).getDisplayName());
        assertEquals("ACTIVE", credentials.get(0).getStatus());
        assertEquals(Instant.parse("2026-09-01T12:00:00Z"), credentials.get(0).getCreatedAt());
    }

    @Test
    @DisplayName("Listing provider credentials with camelCase fields maps to DTOs")
    void listProviderCredentials_camelCase_listIsMapped() {
        gateway.stubFor(get(urlEqualTo(ADMIN + "/provider-credentials"))
                .willReturn(okJson("{\"items\": [" + CREDENTIAL_CAMEL_JSON + "]}")));

        List<ProviderCredentialSummaryDto> credentials = client.listProviderCredentials();

        assertEquals(1, credentials.size());
        assertEquals(CREDENTIAL_ID, credentials.get(0).getCredentialId());
        assertEquals("openai", credentials.get(0).getProviderKey());
        assertEquals("Prod OpenAI Key", credentials.get(0).getDisplayName());
        assertEquals("ACTIVE", credentials.get(0).getStatus());
        assertEquals(Instant.parse("2026-09-01T12:00:00Z"), credentials.get(0).getCreatedAt());
    }

    @Test
    @DisplayName("Listing provider credentials with empty body returns an empty list")
    void listProviderCredentials_noBody_returnsEmptyList() {
        gateway.stubFor(get(urlEqualTo(ADMIN + "/provider-credentials"))
                .willReturn(ok()));

        List<ProviderCredentialSummaryDto> credentials = client.listProviderCredentials();

        assertNotNull(credentials);
        assertTrue(credentials.isEmpty());
    }

    @Test
    @DisplayName("Listing provider credentials with unreadable body throws 502 BAD_GATEWAY")
    void listProviderCredentials_unreadableBody_throws502() {
        gateway.stubFor(get(urlEqualTo(ADMIN + "/provider-credentials"))
                .willReturn(ok("not-json")));

        LlmProviderException exception = assertThrows(LlmProviderException.class,
                () -> client.listProviderCredentials());

        assertEquals(HttpStatus.BAD_GATEWAY, exception.getStatusCode());
    }

    @Test
    @DisplayName("Creating provider credential posts snake_case and returns summary DTO without secrets")
    void createProviderCredential_t07Accepts_returnsCreatedCredential() {
        gateway.stubFor(post(urlEqualTo(ADMIN + "/provider-credentials"))
                .withRequestBody(matchingJsonPath("$.provider_key", equalTo("openai")))
                .withRequestBody(matchingJsonPath("$.display_name", equalTo("Prod OpenAI Key")))
                .withRequestBody(matchingJsonPath("$.secrets.apiKey", equalTo("sk-secret-12345")))
                .willReturn(okJson(CREDENTIAL_SNAKE_JSON)));

        CreateProviderCredentialRequestDto request = CreateProviderCredentialRequestDto.builder()
                .providerKey("openai")
                .displayName("Prod OpenAI Key")
                .secrets(Map.of("apiKey", "sk-secret-12345"))
                .build();

        ProviderCredentialSummaryDto created = client.createProviderCredential(request);

        assertEquals(CREDENTIAL_ID, created.getCredentialId());
        assertEquals("openai", created.getProviderKey());
        assertEquals("Prod OpenAI Key", created.getDisplayName());
        assertEquals("ACTIVE", created.getStatus());
        assertEquals(Instant.parse("2026-09-01T12:00:00Z"), created.getCreatedAt());
    }

    @Test
    @DisplayName("Creating provider credential parses camelCase response via aliases")
    void createProviderCredential_camelCaseResponse_returnsCreatedCredential() {
        gateway.stubFor(post(urlEqualTo(ADMIN + "/provider-credentials"))
                .willReturn(okJson(CREDENTIAL_CAMEL_JSON)));

        CreateProviderCredentialRequestDto request = CreateProviderCredentialRequestDto.builder()
                .providerKey("openai")
                .displayName("Prod OpenAI Key")
                .build();

        ProviderCredentialSummaryDto created = client.createProviderCredential(request);

        assertEquals(CREDENTIAL_ID, created.getCredentialId());
        assertEquals("openai", created.getProviderKey());
        assertEquals("Prod OpenAI Key", created.getDisplayName());
        assertEquals("ACTIVE", created.getStatus());
    }

    @Test
    @DisplayName("Creating provider credential with unreadable answer throws 502 BAD_GATEWAY")
    void createProviderCredential_unreadableBody_throws502() {
        gateway.stubFor(post(urlEqualTo(ADMIN + "/provider-credentials"))
                .willReturn(ok("invalid-response")));

        CreateProviderCredentialRequestDto request = CreateProviderCredentialRequestDto.builder()
                .providerKey("openai")
                .displayName("Prod OpenAI Key")
                .build();

        LlmProviderException exception = assertThrows(LlmProviderException.class,
                () -> client.createProviderCredential(request));

        assertEquals(HttpStatus.BAD_GATEWAY, exception.getStatusCode());
    }

    @Test
    @DisplayName("Disabling provider credential sends DELETE and completes successfully on 204")
    void disableProviderCredential_t07Answers204_doesNotThrow() {
        gateway.stubFor(delete(urlEqualTo(ADMIN + "/provider-credentials/" + CREDENTIAL_ID))
                .willReturn(noContent()));

        Executable call = () -> client.disableProviderCredential(CREDENTIAL_ID);

        assertDoesNotThrow(call);
    }

    @Test
    @DisplayName("Disabling provider credential mapping 404 from upstream RFC 7807 problem")
    void disableProviderCredential_upstreamNotFound_throws404() {
        gateway.stubFor(delete(urlEqualTo(ADMIN + "/provider-credentials/" + CREDENTIAL_ID))
                .willReturn(aResponse()
                        .withStatus(404)
                        .withHeader("Content-Type", "application/problem+json")
                        .withBody("""
                                {
                                  "type": "about:blank",
                                  "title": "Not Found",
                                  "detail": "Credential not found"
                                }
                                """)));

        LlmProviderException exception = assertThrows(LlmProviderException.class,
                () -> client.disableProviderCredential(CREDENTIAL_ID));

        assertEquals(HttpStatus.NOT_FOUND, exception.getStatusCode());
    }

    @Test
    @DisplayName("Discovering models reads the T07 ModelPage: display_name and context_window_tokens reach the DTO")
    void discoverProviderModels_t07AnswersModelPage_listIsMapped() {
        // GIVEN T07 answers its ModelPage
        gateway.stubFor(post(urlEqualTo(DISCOVER_MODELS_URL))
                .willReturn(okJson("{\"items\": [" + T07_MODEL_JSON + "]}")));

        // WHEN
        List<DiscoveredModelDto> models = client.discoverProviderModels(CREDENTIAL_ID);

        // THEN
        assertEquals(1, models.size());
        assertEquals("gpt-4o", models.get(0).getModelId());
        assertEquals("GPT-4o", models.get(0).getName());
        assertNull(models.get(0).getDescription());
        assertEquals(128000, models.get(0).getContextWindow());
    }

    @Test
    @DisplayName("A null entry in the discovered models is skipped instead of failing the mapping")
    void discoverProviderModels_pageWithNullEntry_skipsTheNull() {
        // GIVEN T07 answers a ModelPage with a null entry
        gateway.stubFor(post(urlEqualTo(DISCOVER_MODELS_URL))
                .willReturn(okJson("{\"items\": [null, " + T07_MODEL_JSON + "]}")));

        // WHEN
        List<DiscoveredModelDto> models = client.discoverProviderModels(CREDENTIAL_ID);

        // THEN
        assertEquals(1, models.size());
        assertEquals("gpt-4o", models.get(0).getModelId());
    }

    @Test
    @DisplayName("Discovering models with bare array fallback maps the T07 descriptors")
    void discoverProviderModels_bareArray_listIsMapped() {
        // GIVEN T07 answers the descriptors without the page
        gateway.stubFor(post(urlEqualTo(DISCOVER_MODELS_URL))
                .willReturn(okJson("[" + T07_MODEL_JSON + "]")));

        // WHEN
        List<DiscoveredModelDto> models = client.discoverProviderModels(CREDENTIAL_ID);

        // THEN
        assertEquals(1, models.size());
        assertEquals("GPT-4o", models.get(0).getName());
        assertEquals(128000, models.get(0).getContextWindow());
    }

    @Test
    @DisplayName("A discovered model without display name nor metadata keeps its id as name")
    void discoverProviderModels_noDisplayNameNorMetadata_nameFallsBackToModelId() {
        // GIVEN T07 lists a model as the Anthropic adapter does, with a description in another one
        String described = T07_MODEL_JSON.replace("{\"context_window_tokens\": 128000}",
                "{\"description\": \"Flagship model\"}");
        gateway.stubFor(post(urlEqualTo(DISCOVER_MODELS_URL))
                .willReturn(okJson("{\"items\": [" + T07_BARE_MODEL_JSON + "," + described + "]}")));

        // WHEN
        List<DiscoveredModelDto> models = client.discoverProviderModels(CREDENTIAL_ID);

        // THEN
        assertEquals("claude-sonnet-4", models.get(0).getName());
        assertNull(models.get(0).getContextWindow());
        assertNull(models.get(0).getDescription());
        assertEquals("Flagship model", models.get(1).getDescription());
        assertNull(models.get(1).getContextWindow());
    }

    @Test
    @DisplayName("Discovering provider models with empty body returns empty list")
    void discoverProviderModels_noBody_returnsEmptyList() {
        gateway.stubFor(post(urlEqualTo(ADMIN + "/provider-credentials/" + CREDENTIAL_ID + "/discover-models"))
                .willReturn(ok()));

        List<DiscoveredModelDto> models = client.discoverProviderModels(CREDENTIAL_ID);

        assertNotNull(models);
        assertTrue(models.isEmpty());
    }

    @Test
    @DisplayName("Discovering provider models with unreadable body throws 502 BAD_GATEWAY")
    void discoverProviderModels_unreadableBody_throws502() {
        gateway.stubFor(post(urlEqualTo(ADMIN + "/provider-credentials/" + CREDENTIAL_ID + "/discover-models"))
                .willReturn(ok("invalid-json")));

        LlmProviderException exception = assertThrows(LlmProviderException.class,
                () -> client.discoverProviderModels(CREDENTIAL_ID));

        assertEquals(HttpStatus.BAD_GATEWAY, exception.getStatusCode());
    }

    @Test
    @DisplayName("Testing a model sends model_id and turns the T07 ChatResponse into a successful result")
    void testProviderModel_t07AnswersChatResponse_returnsSuccess() {
        // GIVEN T07 answers 200 with the reply of the model
        gateway.stubFor(post(urlEqualTo(TEST_MODEL_URL))
                .withRequestBody(matchingJsonPath("$.model_id", equalTo("gpt-4o")))
                .willReturn(okJson(T07_CHAT_RESPONSE_JSON)));

        // WHEN
        TestModelResponseDto response = client.testProviderModel(CREDENTIAL_ID, gpt4oTestRequest());

        // THEN the 200 is the success, the reply is the message and the latency is measured here
        assertEquals("gpt-4o", response.getModelId());
        assertTrue(response.isSuccess());
        assertEquals("conexión operativa.", response.getMessage());
        assertNotNull(response.getLatencyMs());
        assertTrue(response.getLatencyMs() >= 0);
    }

    @Test
    @DisplayName("Testing provider model with unreadable body throws 502 BAD_GATEWAY")
    void testProviderModel_unreadableBody_throws502() {
        gateway.stubFor(post(urlEqualTo(ADMIN + "/provider-credentials/" + CREDENTIAL_ID + "/test-model"))
                .willReturn(ok("malformed-json")));

        TestModelRequestDto request = TestModelRequestDto.builder()
                .modelId("gpt-4o")
                .build();

        LlmProviderException exception = assertThrows(LlmProviderException.class,
                () -> client.testProviderModel(CREDENTIAL_ID, request));

        assertEquals(HttpStatus.BAD_GATEWAY, exception.getStatusCode());
    }

    @Test
    @DisplayName("A connection reset by T07 maps to a 503 SERVICE_UNAVAILABLE")
    void listInstalledProviders_connectionReset_throws503() {
        gateway.stubFor(get(urlEqualTo(ADMIN + "/providers"))
                .willReturn(aResponse().withFault(Fault.CONNECTION_RESET_BY_PEER)));

        LlmProviderException exception = assertThrows(LlmProviderException.class,
                () -> client.listInstalledProviders());

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, exception.getStatusCode());
    }

    @Test
    @DisplayName("An unavailable T07 maps to 503 SERVICE_UNAVAILABLE")
    void listInstalledProviders_t07Down_throws503() {
        gateway.stubFor(get(urlEqualTo(ADMIN + "/providers"))
                .willReturn(aResponse().withStatus(503)));

        LlmProviderException exception = assertThrows(LlmProviderException.class,
                () -> client.listInstalledProviders());

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, exception.getStatusCode());
    }

    @Test
    @DisplayName("A 401 response from T07 maps to 502 BAD_GATEWAY")
    void listInstalledProviders_t07Unauthorized_throws502() {
        gateway.stubFor(get(urlEqualTo(ADMIN + "/providers"))
                .willReturn(aResponse().withStatus(401)));

        LlmProviderException exception = assertThrows(LlmProviderException.class,
                () -> client.listInstalledProviders());

        assertEquals(HttpStatus.BAD_GATEWAY, exception.getStatusCode());
    }

    @Test
    @DisplayName("Listing installed providers with a blank body answers an empty list")
    void listInstalledProviders_blankBody_returnsEmptyList() {
        // GIVEN T07 answers a whitespace-only body
        gateway.stubFor(get(urlEqualTo(ADMIN + "/providers"))
                .willReturn(ok("   ")));

        // WHEN
        List<ProviderSummaryDto> providers = client.listInstalledProviders();

        // THEN the blank body is treated as no items
        assertNotNull(providers);
        assertTrue(providers.isEmpty());
    }

    @Test
    @DisplayName("Listing installed providers with a non-array items field throws 502 BAD_GATEWAY")
    void listInstalledProviders_itemsNotAnArray_throws502() {
        // GIVEN T07 answers an object whose items field is a scalar
        gateway.stubFor(get(urlEqualTo(ADMIN + "/providers"))
                .willReturn(okJson("{\"items\": 5}")));

        // WHEN
        LlmProviderException exception = assertThrows(LlmProviderException.class,
                () -> client.listInstalledProviders());

        // THEN the unreadable wrapper is a 502
        assertEquals(HttpStatus.BAD_GATEWAY, exception.getStatusCode());
    }

    @Test
    @DisplayName("Creating provider credential with an empty body throws 502 BAD_GATEWAY")
    void createProviderCredential_emptyBody_throws502() {
        // GIVEN T07 answers 200 without a body
        gateway.stubFor(post(urlEqualTo(ADMIN + "/provider-credentials"))
                .willReturn(ok()));
        CreateProviderCredentialRequestDto request = CreateProviderCredentialRequestDto.builder()
                .providerKey("openai")
                .displayName("Prod OpenAI Key")
                .build();

        // WHEN
        LlmProviderException exception = assertThrows(LlmProviderException.class,
                () -> client.createProviderCredential(request));

        // THEN an unreadable answer is a 502
        assertEquals(HttpStatus.BAD_GATEWAY, exception.getStatusCode());
    }

    @Test
    @DisplayName("Testing provider model with an empty body throws 502 BAD_GATEWAY")
    void testProviderModel_emptyBody_throws502() {
        // GIVEN T07 answers 200 without a body
        gateway.stubFor(post(urlEqualTo(ADMIN + "/provider-credentials/" + CREDENTIAL_ID + "/test-model"))
                .willReturn(ok()));
        TestModelRequestDto request = TestModelRequestDto.builder().modelId("gpt-4o").build();

        // WHEN
        LlmProviderException exception = assertThrows(LlmProviderException.class,
                () -> client.testProviderModel(CREDENTIAL_ID, request));

        // THEN an unreadable answer is a 502
        assertEquals(HttpStatus.BAD_GATEWAY, exception.getStatusCode());
    }

    @Test
    @DisplayName("Discovering models with a disabled credential maps the T07 409 to CONFLICT with its detail")
    void discoverProviderModels_credentialNotActive_throwsConflictWithDetail() {
        // GIVEN T07 answers 409 because the credential is disabled
        gateway.stubFor(post(urlEqualTo(DISCOVER_MODELS_URL))
                .willReturn(problem(409, "provider_credential_not_active", CREDENTIAL_DISABLED_DETAIL)));

        // WHEN the discovery is requested
        LlmProviderException exception = assertThrows(LlmProviderException.class,
                () -> client.discoverProviderModels(CREDENTIAL_ID));

        // THEN the conflict reaches the ADMIN with the reason of T07
        assertEquals(HttpStatus.CONFLICT, exception.getStatusCode());
        assertTrue(exception.getReason().contains(CREDENTIAL_DISABLED_DETAIL));
    }

    @Test
    @DisplayName("Testing a model with a disabled credential maps the T07 409 to CONFLICT with its detail")
    void testProviderModel_credentialNotActive_throwsConflictWithDetail() {
        // GIVEN T07 answers 409 because the credential is disabled
        gateway.stubFor(post(urlEqualTo(TEST_MODEL_URL))
                .willReturn(problem(409, "provider_credential_not_active", CREDENTIAL_DISABLED_DETAIL)));

        // WHEN the connectivity test is requested
        LlmProviderException exception = assertThrows(LlmProviderException.class,
                () -> client.testProviderModel(CREDENTIAL_ID, gpt4oTestRequest()));

        // THEN the conflict reaches the ADMIN with the reason of T07
        assertEquals(HttpStatus.CONFLICT, exception.getStatusCode());
        assertTrue(exception.getReason().contains(CREDENTIAL_DISABLED_DETAIL));
    }

    @Test
    @DisplayName("Discovering models of an unknown credential maps the T07 404 to NOT_FOUND")
    void discoverProviderModels_unknownCredential_throwsNotFound() {
        // GIVEN T07 does not know the credential
        gateway.stubFor(post(urlEqualTo(DISCOVER_MODELS_URL))
                .willReturn(problem(404, "not_found", CREDENTIAL_NOT_FOUND_DETAIL)));

        // WHEN the discovery is requested
        LlmProviderException exception = assertThrows(LlmProviderException.class,
                () -> client.discoverProviderModels(CREDENTIAL_ID));

        // THEN the ADMIN gets a 404 with the reason of T07
        assertEquals(HttpStatus.NOT_FOUND, exception.getStatusCode());
        assertTrue(exception.getReason().contains(CREDENTIAL_NOT_FOUND_DETAIL));
    }

    @Test
    @DisplayName("Testing a model of an unknown credential maps the T07 404 to NOT_FOUND")
    void testProviderModel_unknownCredential_throwsNotFound() {
        // GIVEN T07 does not know the credential
        gateway.stubFor(post(urlEqualTo(TEST_MODEL_URL))
                .willReturn(problem(404, "not_found", CREDENTIAL_NOT_FOUND_DETAIL)));

        // WHEN the connectivity test is requested
        LlmProviderException exception = assertThrows(LlmProviderException.class,
                () -> client.testProviderModel(CREDENTIAL_ID, gpt4oTestRequest()));

        // THEN the ADMIN gets a 404 with the reason of T07
        assertEquals(HttpStatus.NOT_FOUND, exception.getStatusCode());
        assertTrue(exception.getReason().contains(CREDENTIAL_NOT_FOUND_DETAIL));
    }

    @ParameterizedTest(name = "T07 answers {0}")
    @ValueSource(ints = {400, 422})
    @DisplayName("Creating a credential that T07 rejects as invalid maps to BAD_REQUEST")
    void createProviderCredential_validationError_throwsBadRequest(int upstreamStatus) {
        // GIVEN T07 rejects the body with a validation_error
        gateway.stubFor(post(urlEqualTo(CREDENTIALS_URL))
                .willReturn(problem(upstreamStatus, "validation_error", "display_name is invalid")));

        // WHEN the credential is created
        LlmProviderException exception = assertThrows(LlmProviderException.class,
                () -> client.createProviderCredential(createCredentialRequest()));

        // THEN both 400 and 422 reach the ADMIN as a 400
        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatusCode());
        assertTrue(exception.getReason().contains("display_name is invalid"));
    }

    @Test
    @DisplayName("Creating a credential while T07 is unavailable maps to 503 and is not retried")
    void createProviderCredential_t07Down_throws503WithoutRetry() {
        // GIVEN T07 answers 503
        gateway.stubFor(post(urlEqualTo(CREDENTIALS_URL))
                .willReturn(aResponse().withStatus(503)));

        // WHEN the credential is created
        LlmProviderException exception = assertThrows(LlmProviderException.class,
                () -> client.createProviderCredential(createCredentialRequest()));

        // THEN the ADMIN gets a 503 and the write reached T07 exactly once
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, exception.getStatusCode());
        gateway.verify(1, postRequestedFor(urlEqualTo(CREDENTIALS_URL)));
    }

    @Test
    @DisplayName("Testing a model while the provider is down maps the T07 503 to SERVICE_UNAVAILABLE")
    void testProviderModel_providerUnavailable503_throws503() {
        // GIVEN T07 reports the LLM provider as unavailable with a 503
        gateway.stubFor(post(urlEqualTo(TEST_MODEL_URL))
                .willReturn(problem(503, "provider_unavailable", "The provider did not answer")));

        // WHEN the connectivity test is requested
        LlmProviderException exception = assertThrows(LlmProviderException.class,
                () -> client.testProviderModel(CREDENTIAL_ID, gpt4oTestRequest()));

        // THEN the ADMIN is told to try again later
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, exception.getStatusCode());
    }

    @Test
    @DisplayName("Testing a model the provider rejects maps the T07 422 validation_error to BAD_REQUEST with its detail")
    void testProviderModel_provider422ValidationError_throwsBadRequest() {
        // GIVEN T07 answers 422 because the provider rejected the submitted credential
        gateway.stubFor(post(urlEqualTo(TEST_MODEL_URL))
                .willReturn(problem(422, "validation_error", "The provider answered HTTP 401")));

        // WHEN the connectivity test is requested
        LlmProviderException exception = assertThrows(LlmProviderException.class,
                () -> client.testProviderModel(CREDENTIAL_ID, gpt4oTestRequest()));

        // THEN it is an input error of the ADMIN, with the reason of T07
        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatusCode());
        assertTrue(exception.getReason().contains("The provider answered HTTP 401"));
    }

    @Test
    @DisplayName("A credential answer that echoes secret fields never exposes the API key")
    void createProviderCredential_t07EchoesSecrets_apiKeyIsNotExposed() throws Exception {
        // GIVEN T07 answers the credential plus a secrets block and a masked key
        String echoedBody = CREDENTIAL_SNAKE_JSON.replaceFirst("\\}\\s*$",
                ", \"secrets\": {\"apiKey\": \"" + SECRET_API_KEY + "\"}, \"masked_key\": \"sk-****2345\"}");
        gateway.stubFor(post(urlEqualTo(CREDENTIALS_URL))
                .willReturn(okJson(echoedBody)));

        // WHEN the credential is created
        ProviderCredentialSummaryDto created = client.createProviderCredential(createCredentialRequest());

        // THEN the returned DTO, once serialized for the frontend, carries no key material
        String serialized = objectMapper.writeValueAsString(created);
        assertEquals(CREDENTIAL_ID, created.getCredentialId());
        assertFalse(serialized.contains(SECRET_API_KEY));
        assertFalse(serialized.contains("secrets"));
    }

    private static ResponseDefinitionBuilder problem(int status, String errorCode, String detail) {
        return aResponse()
                .withStatus(status)
                .withHeader("Content-Type", "application/problem+json")
                .withBody("{\"type\":\"about:blank\",\"title\":\"T07 problem\",\"status\":" + status
                        + ",\"error\":\"" + errorCode + "\",\"detail\":\"" + detail + "\"}");
    }

    private static CreateProviderCredentialRequestDto createCredentialRequest() {
        return CreateProviderCredentialRequestDto.builder()
                .providerKey("openai")
                .displayName("Prod OpenAI Key")
                .secrets(Map.of("apiKey", SECRET_API_KEY))
                .build();
    }

    private static TestModelRequestDto gpt4oTestRequest() {
        return TestModelRequestDto.builder()
                .modelId("gpt-4o")
                .build();
    }
}
