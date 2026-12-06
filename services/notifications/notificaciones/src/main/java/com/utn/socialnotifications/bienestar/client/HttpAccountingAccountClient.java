package com.utn.socialnotifications.bienestar.client;

import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.utn.socialnotifications.bienestar.port.AccountingAccountPort;
import com.utn.socialnotifications.bienestar.port.AccountingAccountSnapshot;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.restclient.RestTemplateBuilder;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;

/**
 * HTTP adapter for Accounting's public account detail.
 *
 * <p>It is used to backfill the lives of students enrolled before the Accounting consumer started.
 * A missing account or an unavailable dependency is an empty answer, never zero lives.</p>
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public final class HttpAccountingAccountClient implements AccountingAccountPort {

    /** Logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(HttpAccountingAccountClient.class);

    /** Accounting endpoint base URL. */
    private final String endpoint;

    /** Accounting service audience. */
    private final String audience;

    /** Scope required to read the account. */
    private final String scope;

    /** HTTP client. */
    private final RestTemplate restTemplate;

    /** M2M token provider. */
    private final ServiceTokenProvider tokenProvider;

    /**
     * Creates the adapter from application configuration.
     *
     * @param baseUrl Accounting endpoint base URL.
     * @param targetAudience Accounting service audience.
     * @param targetScope scope required to read the account.
     * @param timeoutMs HTTP timeout.
     * @param restTemplateBuilder HTTP client builder.
     * @param provider M2M token provider.
     */
    @Autowired
    public HttpAccountingAccountClient(
            @Value("${app.accounting.accounts.endpoint:${app.gateway-url}/api/accounting}") final String baseUrl,
            @Value("${app.accounting.accounts.audience:accounting-service}") final String targetAudience,
            @Value("${app.accounting.accounts.scope:accounting.account.read}") final String targetScope,
            @Value("${app.accounting.accounts.timeout-ms:1500}") final long timeoutMs,
            final RestTemplateBuilder restTemplateBuilder,
            final ServiceTokenProvider provider) {
        this(baseUrl, targetAudience, targetScope,
                restTemplateBuilder
                        .connectTimeout(Duration.ofMillis(timeoutMs))
                        .readTimeout(Duration.ofMillis(timeoutMs))
                        .build(),
                provider);
    }

    /**
     * Testing constructor.
     *
     * @param baseUrl endpoint base URL.
     * @param targetAudience Accounting service audience.
     * @param targetScope scope required to read the account.
     * @param template HTTP client.
     * @param provider M2M token provider.
     */
    HttpAccountingAccountClient(final String baseUrl, final String targetAudience, final String targetScope,
                                final RestTemplate template, final ServiceTokenProvider provider) {
        this.endpoint = Objects.requireNonNull(baseUrl, "baseUrl must not be null");
        this.audience = Objects.requireNonNull(targetAudience, "targetAudience must not be null");
        this.scope = Objects.requireNonNull(targetScope, "targetScope must not be null");
        this.restTemplate = Objects.requireNonNull(template, "template must not be null");
        this.tokenProvider = Objects.requireNonNull(provider, "provider must not be null");
    }

    @Override
    public Optional<AccountingAccountSnapshot> accountFor(final UUID courseId, final UUID organizationId,
                                                          final UUID studentId) {
        Objects.requireNonNull(courseId, "courseId must not be null");
        Objects.requireNonNull(organizationId, "organizationId must not be null");
        Objects.requireNonNull(studentId, "studentId must not be null");

        final String url = endpointWithoutTrailingSlash() + "/courses/" + courseId
                + "/accounts/" + studentId + "/public-detail";
        final String token = tokenProvider.token(audience, List.of(scope), null, organizationId);
        try {
            return exchange(url, token);
        } catch (HttpStatusCodeException refused) {
            LOGGER.warn("Accounting account of student {} in course {} answered {}", studentId, courseId,
                    refused.getStatusCode());
            return Optional.empty();
        } catch (ResourceAccessException unavailable) {
            LOGGER.warn("Accounting account of student {} in course {} is unavailable: {}", studentId, courseId,
                    unavailable.getMessage());
            return Optional.empty();
        } catch (RestClientException unavailable) {
            LOGGER.warn("Accounting account of student {} in course {} could not be read: {}", studentId, courseId,
                    unavailable.getMessage());
            return Optional.empty();
        }
    }

    private Optional<AccountingAccountSnapshot> exchange(final String url, final String token) {
        final HttpHeaders headers = new HttpHeaders();
        headers.setAccept(List.of(MediaType.APPLICATION_JSON));
        headers.setBearerAuth(token);
        final ResponseEntity<AccountingAccountResponse> response = restTemplate.exchange(
                url, HttpMethod.GET, new HttpEntity<>(headers), AccountingAccountResponse.class);
        if (response.getBody() == null) {
            return Optional.empty();
        }
        final AccountingAccountResponse body = response.getBody();
        return Optional.of(new AccountingAccountSnapshot(body.currentLives(), body.neverLostALife(),
                body.totalLivesLost()));
    }

    private String endpointWithoutTrailingSlash() {
        return endpoint.endsWith("/") ? endpoint.substring(0, endpoint.length() - 1) : endpoint;
    }

    /**
     * Wire shape of Accounting's public account detail.
     *
     * @param currentLives current lives.
     * @param neverLostALife true while the student never lost a life.
     * @param totalLivesLost lives lost during the course.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    private record AccountingAccountResponse(
            @JsonProperty("current_lives") Integer currentLives,
            @JsonProperty("never_lost_a_life") Boolean neverLostALife,
            @JsonProperty("total_lives_lost") Integer totalLivesLost) {
    }
}
