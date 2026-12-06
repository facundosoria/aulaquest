package ar.edu.utn.frc.tup.p4.administration.services.llm.model.impl;

import ar.edu.utn.frc.tup.p4.administration.configs.llm.client.T07ClientConfig;
import ar.edu.utn.frc.tup.p4.administration.dtos.llm.model.DeployModelRequestDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.llm.model.LlmFunction;
import ar.edu.utn.frc.tup.p4.administration.dtos.llm.model.LlmModelDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.llm.model.LlmModelStatus;
import ar.edu.utn.frc.tup.p4.administration.dtos.llm.model.T07DeployModelRequestDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.llm.model.T07EvaluatorModelDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.llm.model.T07EvaluatorModelPageDto;
import ar.edu.utn.frc.tup.p4.administration.exceptions.llm.model.LlmModelException;
import ar.edu.utn.frc.tup.p4.administration.services.llm.client.T07ErrorTranslator;
import ar.edu.utn.frc.tup.p4.administration.services.llm.model.EvaluatorDeployLock;
import ar.edu.utn.frc.tup.p4.administration.services.llm.model.LlmAdminClient;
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

import java.io.IOException;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/**
 * Real {@link LlmAdminClient} over the T07 admin endpoints (contract §2.3),
 * active with {@code app.integration.t07.enabled}. T07 lists its
 * DeploymentResponse in an {@code {items}} page; each one is an evaluator
 * candidate, so the function is EVALUATOR and the status derives from state.
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "app.integration.t07.enabled", havingValue = "true")
public class T07LlmAdminClient implements LlmAdminClient {

    /** Deployed evaluator models of T07, relative to the /api/llm base path. */
    static final String MODELS_PATH = "/admin/evaluator-models";

    /** Active evaluator model, if any. */
    static final String ACTIVE_PATH = MODELS_PATH + "/active";

    /** Activates an evaluator model. */
    static final String ACTIVATE_PATH = MODELS_PATH + "/{id}/activate";

    /** Deploys a model using a provider credential. */
    static final String DEPLOY_PATH = "/admin/provider-credentials/{credentialId}/deployments";

    /** Message of a T07 answer that could not be mapped. */
    static final String UNREADABLE_MESSAGE = "The LLM service (T07) answered an unreadable evaluator model";

    /** Message when the facade asks T07 to deploy a model for another function. */
    static final String NOT_EVALUATOR_MESSAGE = "T07 only deploys EVALUATOR models as evaluator candidates";

    /** Message when the three candidate slots of T07 are taken. */
    static final String NO_FREE_SLOT_MESSAGE =
            "The three evaluator candidate slots are taken: delete a candidate before deploying another";

    /** Candidate slots T07 offers (MAX_DEPLOYMENT_SLOT of its controller). */
    static final int MAX_CANDIDATE_SLOT = 3;

    /** T07 state of the evaluator in use. */
    private static final String STATE_ACTIVE = "ACTIVE";

    /** T07 state of a registered model that is not in use. */
    private static final String STATE_CANDIDATE = "CANDIDATE";

    /** T07 state of a disabled model. */
    private static final String STATE_DISABLED = "DISABLED";

    /** RestClient to the T07 admin endpoints, behind the Gateway. */
    private final RestClient t07RestClient;

    /** Turns T07 problem+json answers into domain exceptions. */
    private final T07ErrorTranslator errorTranslator;

    /** Serializes the deploys: choosing the slot and taking it is one step. */
    private final EvaluatorDeployLock deployLock;

    /**
     * Creates the real client; the qualifier names the T07 bean of #82.
     *
     * @param restClient client to the T07 admin endpoints
     * @param translator maps upstream errors to domain exceptions
     * @param lock serializes the deploys across instances
     */
    public T07LlmAdminClient(@Qualifier(T07ClientConfig.T07_REST_CLIENT) RestClient restClient,
                             T07ErrorTranslator translator, EvaluatorDeployLock lock) {
        this.t07RestClient = restClient;
        this.errorTranslator = translator;
        this.deployLock = lock;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public List<LlmModelDto> listEvaluatorModels() {
        return fetchCandidates().stream().map(this::toDto).filter(Objects::nonNull).toList();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Optional<LlmModelDto> findActiveModel() {
        try {
            T07EvaluatorModelDto active = execute(() -> t07RestClient.get().uri(ACTIVE_PATH)
                    .retrieve()
                    .onStatus(HttpStatusCode::isError, this::throwUpstreamError)
                    .body(T07EvaluatorModelDto.class));
            if (active == null) {
                return Optional.empty();
            }
            return Optional.of(requireReadable(active));
        } catch (LlmModelException noActive) {
            // A Gateway route-not-found also answers 404; distinguishing it from
            // "no active model" needs the problem type of T07 once C1 lands.
            if (noActive.getStatusCode().value() == HttpStatus.NOT_FOUND.value()) {
                return Optional.empty();
            }
            throw noActive;
        }
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public LlmModelDto activateModel(UUID modelId) {
        T07EvaluatorModelDto activated = execute(() -> t07RestClient.post()
                .uri(ACTIVATE_PATH, modelId)
                .retrieve()
                .onStatus(HttpStatusCode::isError, this::throwUpstreamError)
                .body(T07EvaluatorModelDto.class));
        return requireReadable(activated);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void deleteModel(UUID modelId) {
        execute(() -> {
            t07RestClient.delete().uri(MODELS_PATH + "/{id}", modelId)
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
    public LlmModelDto deployModel(DeployModelRequestDto request) {
        if (request.getFunction() != LlmFunction.EVALUATOR) {
            throw new LlmModelException(HttpStatus.BAD_REQUEST, NOT_EVALUATOR_MESSAGE);
        }
        T07EvaluatorModelDto deployed = deployLock.runExclusively(() -> deployInFreeSlot(request));
        return requireReadable(deployed);
    }

    /**
     * Deploys the model in the lowest free slot; runs under the deploy lock.
     *
     * @param request the facade deploy request
     * @return the candidate T07 registered
     */
    private T07EvaluatorModelDto deployInFreeSlot(DeployModelRequestDto request) {
        T07DeployModelRequestDto payload = T07DeployModelRequestDto.builder()
                .modelId(request.getModelName())
                .slot(freeSlot())
                .build();
        return execute(() -> t07RestClient.post()
                .uri(DEPLOY_PATH, request.getCredentialId())
                .contentType(MediaType.APPLICATION_JSON)
                .body(payload)
                .retrieve()
                .onStatus(HttpStatusCode::isError, this::throwUpstreamError)
                .body(T07EvaluatorModelDto.class));
    }

    /**
     * Reads the evaluator candidates of T07 from its {@code {items}} page.
     *
     * @return the candidates, never null
     */
    private List<T07EvaluatorModelDto> fetchCandidates() {
        T07EvaluatorModelPageDto page = execute(() -> t07RestClient.get().uri(MODELS_PATH)
                .retrieve()
                .onStatus(HttpStatusCode::isError, this::throwUpstreamError)
                .body(T07EvaluatorModelPageDto.class));
        if (page == null || page.getItems() == null) {
            return List.of();
        }
        return page.getItems().stream().filter(Objects::nonNull).toList();
    }

    /**
     * Picks the lowest free candidate slot (T07 archives the model of a taken
     * one). Called only under {@link EvaluatorDeployLock}, so two deploys
     * never pick the same slot, in this or another instance. A disabled
     * candidate also holds its slot in T07 until it is deleted.
     *
     * @return the free slot
     */
    private int freeSlot() {
        Set<Integer> taken = fetchCandidates().stream()
                .map(T07EvaluatorModelDto::getCandidateSlot)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        return IntStream.rangeClosed(1, MAX_CANDIDATE_SLOT)
                .filter(slot -> !taken.contains(slot))
                .findFirst()
                .orElseThrow(() -> new LlmModelException(HttpStatus.CONFLICT, NO_FREE_SLOT_MESSAGE));
    }

    /**
     * Runs a call distinguishing a T07 that did not answer from one that
     * answered something the client could not read.
     *
     * @param call the T07 call
     * @param <T> return type of the call
     * @return the answer of the call
     */
    private <T> T execute(Supplier<T> call) {
        try {
            return call.get();
        } catch (ResourceAccessException unreachable) {
            throw errorTranslator.fromIoFailure(unreachable, LlmModelException::new);
        } catch (RestClientException unreadable) {
            log.error("T07 answer does not respect the contract: {}", unreadable.getMessage());
            throw new LlmModelException(HttpStatus.BAD_GATEWAY, UNREADABLE_MESSAGE, unreadable);
        }
    }

    /**
     * Turns a T07 error answer into the domain exception.
     *
     * @param request the request that failed
     * @param response the T07 error answer
     * @throws IOException when the status cannot be read
     */
    private void throwUpstreamError(HttpRequest request, ClientHttpResponse response) throws IOException {
        log.debug("T07 rejected the call to {}", request.getURI());
        throw errorTranslator.fromResponse(response, LlmModelException::new);
    }

    /**
     * Maps a T07 evaluator model, rejecting one the client cannot represent.
     *
     * @param t07 the model as T07 answers
     * @return the mapped DTO
     */
    private LlmModelDto requireReadable(T07EvaluatorModelDto t07) {
        LlmModelDto mapped = toDto(t07);
        if (mapped == null) {
            throw new LlmModelException(HttpStatus.BAD_GATEWAY, UNREADABLE_MESSAGE);
        }
        return mapped;
    }

    /**
     * Maps a T07 evaluator model, or null when it cannot be represented. T07
     * sends neither a version nor inference settings, so those stay empty.
     *
     * @param t07 the model as T07 answers
     * @return the DTO, or null to skip an unrecognized model
     */
    private LlmModelDto toDto(T07EvaluatorModelDto t07) {
        LlmModelStatus status = toStatus(t07);
        if (t07.getId() == null || status == null) {
            log.warn("T07 answered an evaluator model without id or with unknown state '{}'; skipped",
                    t07.getState());
            return null;
        }
        return LlmModelDto.builder()
                .id(t07.getId())
                .provider(t07.getProviderKey())
                .modelName(t07.getModelId())
                .function(LlmFunction.EVALUATOR)
                .status(status)
                .build();
    }

    /**
     * Derives the facade status from the T07 state. A candidate is approved
     * once it answered the admin chat, the T07 precondition to activate it,
     * and pending review before; a disabled model is retired.
     *
     * @param t07 the model as T07 answers
     * @return the status, or null when the state is null or unknown
     */
    private LlmModelStatus toStatus(T07EvaluatorModelDto t07) {
        String state = t07.getState();
        if (STATE_ACTIVE.equals(state)) {
            return LlmModelStatus.ACTIVE;
        }
        if (STATE_CANDIDATE.equals(state)) {
            return t07.getChatVerifiedAt() == null ? LlmModelStatus.PENDING_REVIEW : LlmModelStatus.APPROVED;
        }
        if (STATE_DISABLED.equals(state)) {
            return LlmModelStatus.RETIRED;
        }
        return null;
    }
}
