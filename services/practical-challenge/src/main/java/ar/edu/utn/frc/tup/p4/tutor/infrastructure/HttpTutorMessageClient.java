package ar.edu.utn.frc.tup.p4.tutor.infrastructure;

import ar.edu.utn.frc.tup.p4.config.CohortOrganizationResolver;
import ar.edu.utn.frc.tup.p4.config.PersistedOrganizationLookup;
import ar.edu.utn.frc.tup.p4.config.ServiceTokenClient;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorConversation;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorConversationCommand;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorMaterial;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorMaterialsQuery;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorMessage;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorMessageClient;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorChallengeContext;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorMessageCommand;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorState;
import ar.edu.utn.frc.tup.p4.tutor.domain.exception.TutorDocumentSelectionInvalidException;
import ar.edu.utn.frc.tup.p4.tutor.domain.exception.TutorMaterialsUnavailableException;
import ar.edu.utn.frc.tup.p4.tutor.domain.exception.TutorProviderContractException;
import ar.edu.utn.frc.tup.p4.tutor.domain.exception.TutorServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.tutor.domain.exception.TutorUsageLimitReachedException;
import ar.edu.utn.frc.tup.p4.tutor.domain.exception.TutorResultUncertainException;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import lombok.extern.slf4j.Slf4j;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.Set;

/**
 * LLM tutor adapter that calls the canonical endpoint through the Gateway.
 */
@Slf4j
@Component
@ConditionalOnProperty(prefix = "app.tutor", name = "client", havingValue = "http")
@SuppressWarnings("PMD.GodClass")
public class HttpTutorMessageClient implements TutorMessageClient {

    /** Safe detail of a failed material listing. */
    private static final String MATERIALS_NOT_LISTED = "The tutor material could not be listed";
    /** Closed origin vocabulary agreed with T07 for teacher evidence. */
    private static final Set<String> ORIGINS = Set.of("model", "guardrail_input", "guardrail_output", "unavailable", "rules");
    /** Future reasons are classified without retaining provider diagnostics. */
    private static final Set<String> INCIDENT_REASONS = Set.of("jailbreak", "intent_asks_solution",
            "intent_manipulation", "intent_off_topic", "intent_offensive", "fuga_solucion", "codigo_oculto",
            "codigo_reemplazado", "provider_unavailable");

    /** Timeout-aware client pointed at the Gateway. */
    private final RestClient http;
    /** Client-credentials token provider. */
    private final ServiceTokenClient tokenClient;
    /** Endpoint and contract configuration. */
    private final TutorClientProperties properties;
    /** Persisted owner of the attempt, the only source of the selector. */
    private final PersistedOrganizationLookup organizations;

    /**
     * Creates the adapter.
     * @param tutorRestClient timeout-aware Gateway client
     * @param serviceTokenClient service token provider
     * @param clientProperties endpoint contract configuration
     * @param organizationLookup persisted owner of the attempt and challenge
     */
    public HttpTutorMessageClient(
            @Qualifier(TutorHttpConfiguration.CLIENT_BEAN) RestClient tutorRestClient,
            ServiceTokenClient serviceTokenClient,
            TutorClientProperties clientProperties, PersistedOrganizationLookup organizationLookup) {
        this.http = tutorRestClient;
        this.tokenClient = serviceTokenClient;
        this.properties = clientProperties;
        this.organizations = organizationLookup;
    }

    /** {@inheritDoc} */
    @Override
    public TutorMessage sendMessage(TutorMessageCommand command) {
        return sendMessage(command, UUID.randomUUID());
    }

    /** {@inheritDoc} */
    @Override
    public TutorMessage sendMessage(TutorMessageCommand command, UUID requestKey) {
        if (command.riskLevel() == null) {
            throw new TutorProviderContractException("riskLevel is required by the LLM contract");
        }
        String idempotencyKey = (requestKey == null ? UUID.randomUUID() : requestKey).toString();
        InteractionRequest body = request(command);
        UUID organizationId = organizationOf(command.attemptId(), command.challengeId());
        String uri = CohortOrganizationResolver.withOrganization(properties.interactionsPath(),
                organizationId);
        try {
            return invoke(command, body, uri, idempotencyKey,
                    tokenClient.token(properties.audience(), properties.scope(), organizationId));
        } catch (HttpClientErrorException.TooManyRequests quota) {
            throw quotaFailure(quota);
        } catch (HttpClientErrorException.UnprocessableContent rejected) {
            throw rejectedFailure(command, rejected);
        } catch (HttpClientErrorException.Unauthorized unauthorized) {
            log.warn("LLM tutor call for attempt {} was unauthorized, retrying with a fresh token",
                    command.attemptId());
            tokenClient.invalidate(properties.audience(), properties.scope(), organizationId);
            try {
                return invoke(command, body, uri, idempotencyKey,
                        tokenClient.token(properties.audience(), properties.scope(), organizationId));
            } catch (HttpClientErrorException.TooManyRequests quota) {
                TutorUsageLimitReachedException rejection = quotaFailure(quota);
                rejection.addSuppressed(unauthorized);
                throw rejection;
            } catch (HttpClientErrorException.UnprocessableContent rejected) {
                RuntimeException failure = rejectedFailure(command, rejected);
                failure.addSuppressed(unauthorized);
                throw failure;
            } catch (RestClientException retryFailure) {
                retryFailure.addSuppressed(unauthorized);
                throw unavailable(command.attemptId(), retryFailure);
            }
        } catch (RestClientException failure) {
            throw unavailable(command.attemptId(), failure);
        }
    }

    /** {@inheritDoc} */
    @Override
    public TutorConversation createConversation(TutorConversationCommand command, UUID idempotencyKey) {
        String key = (idempotencyKey == null ? UUID.randomUUID() : idempotencyKey).toString();
        ConversationRequest body = conversationRequest(command);
        UUID organizationId = organizationOf(command.attemptId(), command.challengeId());
        String uri = CohortOrganizationResolver.withOrganization(properties.conversationsPath(),
                organizationId);
        try {
            return open(command, body, uri, key, tokenClient.token(properties.audience(), properties.scope(), organizationId));
        } catch (HttpClientErrorException.Unauthorized unauthorized) {
            log.warn("LLM tutor conversation call was unauthorized, retrying with a fresh token");
            tokenClient.invalidate(properties.audience(), properties.scope(), organizationId);
            try {
                return open(command, body, uri, key,
                        tokenClient.token(properties.audience(), properties.scope(), organizationId));
            } catch (RestClientException retryFailure) {
                retryFailure.addSuppressed(unauthorized);
                throw conversationFailure(retryFailure);
            }
        } catch (RestClientException failure) {
            throw conversationFailure(failure);
        }
    }

    /** {@inheritDoc} */
    @Override
    public List<TutorMaterial> listMaterials(TutorMaterialsQuery query) {
        UUID organizationId = organizationOf(query.attemptId(), query.challengeId());
        String uri = materialsUri(query, organizationId);
        try {
            return fetchMaterials(uri, tokenClient.token(properties.audience(), properties.scope(), organizationId));
        } catch (HttpClientErrorException.Unauthorized unauthorized) {
            log.warn("LLM tutor material call was unauthorized, retrying with a fresh token");
            tokenClient.invalidate(properties.audience(), properties.scope(), organizationId);
            try {
                return fetchMaterials(uri,
                        tokenClient.token(properties.audience(), properties.scope(), organizationId));
            } catch (RestClientException retryFailure) {
                retryFailure.addSuppressed(unauthorized);
                throw materialsFailure(retryFailure);
            }
        } catch (RestClientException failure) {
            throw materialsFailure(failure);
        }
    }

    private String materialsUri(TutorMaterialsQuery query, UUID organizationId) {
        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(
                CohortOrganizationResolver.withOrganization(properties.materialsPath(), organizationId))
                .queryParam("course_cohort_id", uuid(query.courseCohortId(), "courseCohortId"))
                .queryParam("learner_id", uuid(query.learnerId(), "learnerId"));
        UUID section = optionalUuid(query.courseSectionId(), "courseSectionId");
        if (section != null) {
            builder.queryParam("course_section_id", section);
        }
        return builder.build().toUriString();
    }

    private List<TutorMaterial> fetchMaterials(String uri, String token) {
        MaterialsResponse response = http.get()
                .uri(uri)
                .header("Authorization", "Bearer " + token)
                .retrieve()
                .body(MaterialsResponse.class);
        if (response == null || response.items() == null) {
            throw new TutorProviderContractException("The LLM tutor returned an invalid material list");
        }
        return response.items().stream()
                .filter(item -> item != null && !blank(item.id()))
                .map(item -> new TutorMaterial(item.id(), item.name()))
                .toList();
    }

    /**
     * Classifies a failed material listing: 404, 403 and 503 keep their meaning,
     * anything else (even a 401 after the retry) is an unavailable provider.
     * @param failure the provider failure
     * @return the controlled failure to throw, never carrying the provider body
     */
    private RuntimeException materialsFailure(RestClientException failure) {
        HttpStatusCode status = failure instanceof HttpStatusCodeException statusFailure
                ? statusFailure.getStatusCode() : null;
        log.warn("LLM tutor material call failed ({}, status {})", failure.getClass().getSimpleName(),
                status == null ? "none" : String.valueOf(status.value()));
        if (status == null) {
            return new TutorServiceUnavailableException(MATERIALS_NOT_LISTED, failure);
        }
        if (status.isSameCodeAs(HttpStatus.NOT_FOUND)) {
            return materialsUnavailable(TutorMaterialsUnavailableException.Reason.NOT_FOUND, failure);
        }
        if (status.isSameCodeAs(HttpStatus.FORBIDDEN)) {
            return materialsUnavailable(TutorMaterialsUnavailableException.Reason.FORBIDDEN, failure);
        }
        if (status.isSameCodeAs(HttpStatus.SERVICE_UNAVAILABLE)) {
            return materialsUnavailable(TutorMaterialsUnavailableException.Reason.UNAVAILABLE, failure);
        }
        return new TutorServiceUnavailableException(MATERIALS_NOT_LISTED, failure);
    }

    private TutorMaterialsUnavailableException materialsUnavailable(
            TutorMaterialsUnavailableException.Reason reason, RestClientException failure) {
        return new TutorMaterialsUnavailableException(reason, MATERIALS_NOT_LISTED, failure);
    }

    private TutorConversation open(TutorConversationCommand command, ConversationRequest body, String uri,
            String key, String token) {
        var spec = http.post()
                .uri(uri)
                .header("Authorization", "Bearer " + token)
                .header("Idempotency-Key", key);
        if (!blank(command.acceptLanguage())) {
            spec = spec.header(HttpHeaders.ACCEPT_LANGUAGE, command.acceptLanguage());
        }
        ConversationResponse response = spec
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(ConversationResponse.class);
        if (response == null || response.id() == null) {
            throw new TutorProviderContractException("The LLM tutor returned an invalid conversation");
        }
        return new TutorConversation(response.id().toString(),
                blank(response.welcomeMessage()) ? null : response.welcomeMessage());
    }

    private ConversationRequest conversationRequest(TutorConversationCommand command) {
        if (blank(command.title())) {
            throw new TutorProviderContractException("title is required by the LLM contract");
        }
        return new ConversationRequest(uuid(command.courseCohortId(), "courseCohortId"),
                uuid(command.learnerId(), "learnerId"), uuid(command.challengeId(), "challengeId"),
                command.title(), optionalUuid(command.courseSectionId(), "courseSectionId"));
    }

    private TutorServiceUnavailableException conversationFailure(RestClientException failure) {
        String status = failure instanceof HttpStatusCodeException statusFailure
                ? String.valueOf(statusFailure.getStatusCode().value()) : "none";
        log.warn("LLM tutor conversation call failed ({}, status {})", failure.getClass().getSimpleName(), status);
        return new TutorServiceUnavailableException("The LLM tutor conversation could not be opened", failure);
    }

    /**
     * A 422 on a message with a selection means the selection is unusable.
     * Any other 422 stays an unavailable provider.
     * @param command the message that was rejected
     * @param rejected the provider rejection
     * @return the controlled failure to throw
     */
    private RuntimeException rejectedFailure(TutorMessageCommand command, HttpClientErrorException rejected) {
        if (command.documentIds() == null) {
            return unavailable(command.attemptId(), rejected);
        }
        log.warn("LLM tutor rejected the material selection of attempt {}", command.attemptId());
        return new TutorDocumentSelectionInvalidException("The selected material is not available for this attempt",
                rejected);
    }

    private TutorUsageLimitReachedException quotaFailure(HttpClientErrorException.TooManyRequests failure) {
        return new TutorUsageLimitReachedException(failure.getResponseHeaders() == null
                ? null : failure.getResponseHeaders().getFirst("Retry-After"), failure);
    }

    private UUID organizationOf(String attemptId, String challengeId) {
        return organizations.ofAttemptInChallenge(attemptId, challengeId)
                .orElseThrow(() -> new TutorProviderContractException(
                        "The attempt has no consistent persisted organization"));
    }

    private TutorMessage invoke(TutorMessageCommand command, InteractionRequest body, String uri,
                                String idempotencyKey, String token) {
        var spec = http.post()
                .uri(uri)
                .header("Authorization", "Bearer " + token)
                .header("Idempotency-Key", idempotencyKey);
        if (command.acceptLanguage() != null && !command.acceptLanguage().isBlank()) {
            spec = spec.header(HttpHeaders.ACCEPT_LANGUAGE, command.acceptLanguage());
        }
        InteractionResponse response = spec
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(InteractionResponse.class);
        if (response == null || blank(response.message()) || response.state() == null
                || response.conversationId() == null) {
            throw new TutorProviderContractException("The LLM tutor returned an invalid response");
        }
        if (response.origin() != null && !ORIGINS.contains(response.origin())) {
            throw new TutorProviderContractException("The LLM tutor returned invalid evidence metadata");
        }
        String reason = response.incidentReason();
        if (reason != null && !INCIDENT_REASONS.contains(reason)) {
            reason = "unclassified";
        }
        return new TutorMessage(response.message(), response.state(), response.conversationId().toString(),
                response.origin(), reason, usageOf(response.usage()));
    }

    private TutorMessage.Usage usageOf(InteractionUsage usage) {
        if (usage == null) {
            return null;
        }
        return new TutorMessage.Usage(tokens(usage.promptTokens()), tokens(usage.completionTokens()));
    }

    // A missing or negative token count is noise, never a reason to drop it.
    private long tokens(Long value) {
        return value == null ? 0L : Math.max(0L, value);
    }

    private InteractionRequest request(TutorMessageCommand command) {
        return new InteractionRequest(
                uuid(command.attemptId(), "attemptId"),
                uuid(command.challengeId(), "challengeId"),
                uuid(command.courseCohortId(), "courseCohortId"),
                uuid(command.learnerId(), "learnerId"),
                command.content(),
                command.riskLevel().name().toLowerCase(Locale.ROOT),
                optionalUuid(command.conversationId(), "conversacionId"), command.expectedSolution(),
                optionalUuid(command.courseSectionId(), "courseSectionId"), command.documentIds(),
                command.assistance(), command.hintStep(),
                challengeContextOf(command.challengeContext()));
    }

    private ChallengeContextBody challengeContextOf(TutorChallengeContext context) {
        if (context == null || context.isEmpty()) {
            return null;
        }
        List<ChallengeFileBody> files = context.files() == null ? null : context.files().stream()
                .map(file -> new ChallengeFileBody(file.path(), file.content())).toList();
        return new ChallengeContextBody(context.statement(), context.language(), files);
    }

    private UUID uuid(String value, String field) {
        if (blank(value)) {
            throw new TutorProviderContractException(field + " is required by the LLM contract");
        }
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException invalid) {
            throw new TutorProviderContractException(field + " must be a UUID", invalid);
        }
    }

    private UUID optionalUuid(String value, String field) {
        return blank(value) ? null : uuid(value, field);
    }

    private TutorServiceUnavailableException unavailable(String attemptId, RestClientException failure) {
        log.warn("LLM tutor call failed for attempt {} ({})", attemptId, failure.getClass().getSimpleName());
        if (failure instanceof ResourceAccessException || failure instanceof HttpServerErrorException
                || failure instanceof HttpClientErrorException.Conflict) {
            return new TutorResultUncertainException(failure);
        }
        return new TutorServiceUnavailableException("The LLM tutor call failed", failure);
    }

    private boolean blank(String value) {
        return value == null || value.isBlank();
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private record InteractionRequest(@JsonProperty("attempt_id") UUID attemptId,
                                      @JsonProperty("challenge_id") UUID challengeId,
                                      @JsonProperty("course_cohort_id") UUID courseCohortId,
                                      @JsonProperty("learner_id") UUID learnerId, String message,
                                      @JsonProperty("risk_level") String riskLevel,
                                      @JsonProperty("conversacion_id") UUID conversationId,
                                      @JsonProperty("expected_solution") String expectedSolution,
                                      @JsonProperty("course_section_id") UUID courseSectionId,
                                      @JsonProperty("document_ids") List<String> documentIds,
                                      @JsonProperty("assistance") String assistance,
                                      @JsonProperty("hint_step") Integer hintStep,
                                      @JsonProperty("challenge_context") ChallengeContextBody challengeContext) {
        /** {@inheritDoc} */
        @Override
        public String toString() {
            return "InteractionRequest[attemptId=" + attemptId + ", expectedSolution=[REDACTED]]";
        }
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private record ChallengeContextBody(String statement, String language, List<ChallengeFileBody> files) {
        /** {@inheritDoc} */
        @Override
        public String toString() {
            return "ChallengeContextBody[REDACTED]";
        }
    }

    private record ChallengeFileBody(String path, String content) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private record ConversationRequest(@JsonProperty("course_cohort_id") UUID courseCohortId,
                                       @JsonProperty("learner_id") UUID learnerId,
                                       @JsonProperty("challenge_id") UUID challengeId, String titulo,
                                       @JsonProperty("course_section_id") UUID courseSectionId) {
    }

    private record MaterialsResponse(List<MaterialItem> items) {
    }

    private record MaterialItem(String id, String name) {
    }

    private record ConversationResponse(UUID id, @JsonProperty("welcome_message") String welcomeMessage) {
    }

    private record InteractionResponse(String message, TutorState state,
                                       @JsonProperty("conversacion_id") UUID conversationId,
                                       String origin, @JsonProperty("incident_reason") String incidentReason,
                                       InteractionUsage usage) {
    }

    private record InteractionUsage(@JsonProperty("prompt_tokens") Long promptTokens,
                                    @JsonProperty("completion_tokens") Long completionTokens) {
    }
}
