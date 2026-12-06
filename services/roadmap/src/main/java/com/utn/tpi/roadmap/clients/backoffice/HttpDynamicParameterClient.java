package com.utn.tpi.roadmap.clients.backoffice;

import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.authz.ServiceTokenUnavailableException;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.tpi.roadmap.parameters.DynamicParameterClient;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.util.List;
import java.util.Objects;

/**
 * Authenticated Gateway read used only at startup. The platform catalog route
 * needs no organization, so its service token carries none.
 */
public final class HttpDynamicParameterClient implements DynamicParameterClient {

    /** Client with bounded connection and read timeouts. */
    private final RestClient client;
    /** Existing routing and M2M settings. */
    private final ParCatalogProperties properties;
    /** Shared service token provider; never forwards user identity. */
    private final ServiceTokenProvider tokens;
    /** Preserves raw JSON types. */
    private final ObjectMapper mapper;

    /** Creates the cold-start adapter.
     * @param clientBuilder bounded HTTP client builder
     * @param settings routing and token configuration
     * @param tokenProvider service token provider
     * @param objectMapper JSON parser
     */
    public HttpDynamicParameterClient(RestClient.Builder clientBuilder, ParCatalogProperties settings,
                                      ServiceTokenProvider tokenProvider, ObjectMapper objectMapper) {
        client = clientBuilder.build();
        properties = settings;
        tokens = tokenProvider;
        mapper = objectMapper;
    }

    @Override
    public JsonNode currentValues() {
        try {
            String token = tokens.token(properties.tokenAudience(), List.of(properties.tokenScope()), null, null);
            String body = client.get().uri(properties.baseUrl() + properties.parametersPath())
                    .accept(MediaType.APPLICATION_JSON).headers(headers -> headers.setBearerAuth(token))
                    .retrieve().body(String.class);
            JsonNode response = mapper.readTree(Objects.toString(body, ""));
            if (response == null || !response.isArray()) {
                throw new ParUnavailableException("Dynamic parameter snapshot is not an array");
            }
            return response;
        } catch (RestClientException | ServiceTokenUnavailableException | IllegalArgumentException
                 | JsonProcessingException exception) {
            throw new ParUnavailableException(exception);
        }
    }
}
