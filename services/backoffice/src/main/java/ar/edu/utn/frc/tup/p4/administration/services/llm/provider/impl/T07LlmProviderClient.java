package ar.edu.utn.frc.tup.p4.administration.services.llm.provider.impl;

import ar.edu.utn.frc.tup.p4.administration.configs.llm.client.T07ClientConfig;
import ar.edu.utn.frc.tup.p4.administration.dtos.llm.provider.CreateProviderCredentialRequestDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.llm.provider.DiscoveredModelDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.llm.provider.ProviderCredentialSummaryDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.llm.provider.ProviderSummaryDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.llm.provider.T07ChatResponseDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.llm.provider.T07ModelDescriptorDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.llm.provider.TestModelRequestDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.llm.provider.TestModelResponseDto;
import ar.edu.utn.frc.tup.p4.administration.exceptions.llm.provider.LlmProviderException;
import ar.edu.utn.frc.tup.p4.administration.services.llm.client.T07ErrorTranslator;
import ar.edu.utn.frc.tup.p4.administration.services.llm.provider.LlmProviderClient;
import com.fasterxml.jackson.databind.JavaType;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.UUID;
import java.util.function.Supplier;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Real {@link LlmProviderClient} communicating with the upstream LLM service
 * (T07) admin endpoints (04-T2): installed providers, provider credentials,
 * model discovery and connectivity testing. Active only when
 * {@code app.integration.t07.enabled=true}. Lists come in a {@code {items}}
 * page; discovered models and test answers are read with the T07 DTOs and
 * mapped to the facade ones.
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "app.integration.t07.enabled", havingValue = "true")
public class T07LlmProviderClient implements LlmProviderClient {

    /** Path to list supported LLM providers on T07. */
    static final String PROVIDERS_PATH = "/admin/providers";

    /** Path to manage provider credentials on T07. */
    static final String CREDENTIALS_PATH = "/admin/provider-credentials";

    /** Path to discover models via credential on T07. */
    static final String DISCOVER_MODELS_PATH = CREDENTIALS_PATH + "/{credentialId}/discover-models";

    /** Path to test model connectivity via credential on T07. */
    static final String TEST_MODEL_PATH = CREDENTIALS_PATH + "/{credentialId}/test-model";

    /** Message when T07 returns an unparseable response. */
    static final String UNREADABLE_MESSAGE =
            "The LLM service (T07) answered an unreadable provider response";

    /** Property name of the items list wrapper in ApiPage. */
    private static final String ITEMS_FIELD = "items";

    /** Metadata key where T07 adapters publish the context window. */
    static final String CONTEXT_WINDOW_METADATA = "context_window_tokens";

    /** Metadata key of an optional model description. */
    static final String DESCRIPTION_METADATA = "description";

    /** RestClient targeted to T07 behind the API Gateway. */
    private final RestClient t07RestClient;

    /** Translator mapping T07 problem+json responses into domain exceptions. */
    private final T07ErrorTranslator errorTranslator;

    /** Jackson ObjectMapper for parsing wrapped or bare list payloads. */
    private final ObjectMapper objectMapper;

    /**
     * Constructs the real provider client with the configured RestClient,
     * error translator, and Jackson ObjectMapper.
     *
     * @param restClient client bean connecting to T07
     * @param translator error translator for problem+json responses
     * @param mapper     object mapper for parsing API responses
     */
    public T07LlmProviderClient(@Qualifier(T07ClientConfig.T07_REST_CLIENT) RestClient restClient,
                                T07ErrorTranslator translator,
                                ObjectMapper mapper) {
        this.t07RestClient = restClient;
        this.errorTranslator = translator;
        this.objectMapper = mapper;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public List<ProviderSummaryDto> listInstalledProviders() {
        String rawBody = execute(() -> t07RestClient.get()
                .uri(PROVIDERS_PATH)
                .retrieve()
                .onStatus(HttpStatusCode::isError, this::throwUpstreamError)
                .body(String.class));
        return parseList(rawBody, ProviderSummaryDto.class);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public List<ProviderCredentialSummaryDto> listProviderCredentials() {
        String rawBody = execute(() -> t07RestClient.get()
                .uri(CREDENTIALS_PATH)
                .retrieve()
                .onStatus(HttpStatusCode::isError, this::throwUpstreamError)
                .body(String.class));
        return parseList(rawBody, ProviderCredentialSummaryDto.class);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public ProviderCredentialSummaryDto createProviderCredential(CreateProviderCredentialRequestDto request) {
        log.debug("Creating provider credential on T07 for providerKey={}", request.getProviderKey());
        ProviderCredentialSummaryDto created = execute(() -> t07RestClient.post()
                .uri(CREDENTIALS_PATH)
                .contentType(MediaType.APPLICATION_JSON)
                .body(request)
                .retrieve()
                .onStatus(HttpStatusCode::isError, this::throwUpstreamError)
                .body(ProviderCredentialSummaryDto.class));
        if (created == null) {
            throw new LlmProviderException(HttpStatus.BAD_GATEWAY, UNREADABLE_MESSAGE);
        }
        return created;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void disableProviderCredential(UUID credentialId) {
        log.debug("Disabling provider credential on T07 credentialId={}", credentialId);
        execute(() -> {
            t07RestClient.delete()
                    .uri(CREDENTIALS_PATH + "/{credentialId}", credentialId)
                    .retrieve()
                    .onStatus(HttpStatusCode::isError, this::throwUpstreamError)
                    .toBodilessEntity();
            return null;
        });
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public List<DiscoveredModelDto> discoverProviderModels(UUID credentialId) {
        log.debug("Discovering models on T07 for credentialId={}", credentialId);
        String rawBody = execute(() -> t07RestClient.post()
                .uri(DISCOVER_MODELS_PATH, credentialId)
                .retrieve()
                .onStatus(HttpStatusCode::isError, this::throwUpstreamError)
                .body(String.class));
        return parseList(rawBody, T07ModelDescriptorDto.class).stream()
                .filter(Objects::nonNull)
                .map(T07LlmProviderClient::toDiscoveredModel)
                .toList();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public TestModelResponseDto testProviderModel(UUID credentialId, TestModelRequestDto request) {
        log.debug("Testing model connectivity on T07 for credentialId={}, modelId={}",
                credentialId, request.getModelId());
        long start = System.nanoTime();
        T07ChatResponseDto answer = execute(() -> t07RestClient.post()
                .uri(TEST_MODEL_PATH, credentialId)
                .contentType(MediaType.APPLICATION_JSON)
                .body(request)
                .retrieve()
                .onStatus(HttpStatusCode::isError, this::throwUpstreamError)
                .body(T07ChatResponseDto.class));
        long latencyMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
        if (answer == null) {
            throw new LlmProviderException(HttpStatus.BAD_GATEWAY, UNREADABLE_MESSAGE);
        }
        // T07 answers 200 only when the model replied; a failure is an error status.
        return TestModelResponseDto.builder()
                .modelId(request.getModelId())
                .success(true)
                .message(answer.getText())
                .latencyMs(latencyMs)
                .build();
    }

    /**
     * Maps a model discovered by T07 to the facade DTO.
     *
     * @param model the model as T07 lists it
     * @return the discovered model; the name falls back to the model id
     */
    private static DiscoveredModelDto toDiscoveredModel(T07ModelDescriptorDto model) {
        Map<String, Object> metadata = model.getMetadata() == null ? Map.of() : model.getMetadata();
        Object contextWindow = metadata.get(CONTEXT_WINDOW_METADATA);
        Object description = metadata.get(DESCRIPTION_METADATA);
        return DiscoveredModelDto.builder()
                .modelId(model.getModelId())
                .name(model.getDisplayName() == null ? model.getModelId() : model.getDisplayName())
                .description(description instanceof String text ? text : null)
                .contextWindow(contextWindow instanceof Number tokens ? tokens.intValue() : null)
                .build();
    }

    /**
     * Parses a list response tolerant to ApiPage and bare arrays.
     *
     * @param rawBody      raw JSON response string
     * @param elementClass class of list items
     * @param <T>          item type
     * @return parsed list
     */
    private <T> List<T> parseList(String rawBody, Class<T> elementClass) {
        if (rawBody == null || rawBody.isBlank()) {
            return List.of();
        }
        try {
            JsonNode root = objectMapper.readTree(rawBody);
            JsonNode itemsNode;
            if (root.isObject() && root.has(ITEMS_FIELD)) {
                itemsNode = root.get(ITEMS_FIELD);
            } else if (root.isArray()) {
                itemsNode = root;
            } else {
                throw new LlmProviderException(HttpStatus.BAD_GATEWAY, UNREADABLE_MESSAGE);
            }
            if (itemsNode == null || !itemsNode.isArray()) {
                throw new LlmProviderException(HttpStatus.BAD_GATEWAY, UNREADABLE_MESSAGE);
            }
            JavaType listType = objectMapper.getTypeFactory().constructCollectionType(List.class, elementClass);
            List<T> result = objectMapper.readerFor(listType).readValue(itemsNode);
            if (result == null) {
                return List.of();
            }
            return result.stream().filter(Objects::nonNull).toList();
        } catch (IOException e) {
            log.error("Failed to parse T07 list response: {}", e.getMessage());
            throw new LlmProviderException(HttpStatus.BAD_GATEWAY, UNREADABLE_MESSAGE, e);
        }
    }

    /**
     * Runs an HTTP call protecting against IO failures and unreadable
     * responses.
     *
     * @param call the supplier executing the request
     * @param <T>  expected response type
     * @return response value
     */
    private <T> T execute(Supplier<T> call) {
        try {
            return call.get();
        } catch (ResourceAccessException unreachable) {
            throw errorTranslator.fromIoFailure(unreachable, LlmProviderException::new);
        } catch (RestClientException unreadable) {
            log.error("T07 answer does not respect the contract: {}", unreadable.getMessage());
            throw new LlmProviderException(HttpStatus.BAD_GATEWAY, UNREADABLE_MESSAGE, unreadable);
        }
    }

    /**
     * Turns an upstream T07 error response into an
     * {@link LlmProviderException}.
     *
     * @param request  the HTTP request
     * @param response the client HTTP response
     * @throws IOException if response reading fails
     */
    private void throwUpstreamError(HttpRequest request, ClientHttpResponse response) throws IOException {
        log.debug("T07 rejected the call to {}", request.getURI());
        throw errorTranslator.fromResponse(response, LlmProviderException::new);
    }
}
