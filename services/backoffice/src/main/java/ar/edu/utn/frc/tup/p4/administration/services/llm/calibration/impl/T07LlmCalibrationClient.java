package ar.edu.utn.frc.tup.p4.administration.services.llm.calibration.impl;

import ar.edu.utn.frc.tup.p4.administration.configs.llm.client.T07ClientConfig;
import ar.edu.utn.frc.tup.p4.administration.exceptions.llm.calibration.LlmCalibrationException;
import ar.edu.utn.frc.tup.p4.administration.services.llm.calibration.LlmCalibrationClient;
import ar.edu.utn.frc.tup.p4.administration.services.llm.client.T07ErrorTranslator;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Real {@link LlmCalibrationClient} over the institutional calibration endpoints
 * of T07: the profile and the calibration runs as T07 sends them. Active only
 * with {@code app.integration.t07.enabled}.
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "app.integration.t07.enabled", havingValue = "true")
public class T07LlmCalibrationClient implements LlmCalibrationClient {

    /** Institutional calibration profile of T07, relative to the /api/llm base path. */
    static final String PROFILE_PATH = "/admin/institutional-calibration/profile";

    /** Institutional calibration runs of T07, relative to the /api/llm base path. */
    static final String RUNS_PATH = "/admin/institutional-calibration/runs";

    /** One institutional calibration run of T07, relative to the /api/llm base path. */
    static final String RUN_PATH = RUNS_PATH + "/{runId}";

    /** Message of a T07 answer that could not be read as an object. */
    static final String UNREADABLE_MESSAGE = "The LLM service (T07) answered an unreadable calibration profile";

    /** Message of a T07 answer that could not be read as a run or a list of runs. */
    static final String UNREADABLE_RUNS_MESSAGE = "The LLM service (T07) answered an unreadable calibration run";

    /** Active evaluator model of T07, relative to the /api/llm base path. */
    static final String ACTIVE_MODEL_PATH = "/admin/evaluator-models/active";

    /** Message of a T07 answer that could not be read as an evaluator model. */
    static final String UNREADABLE_MODEL_MESSAGE = "The LLM service (T07) answered an unreadable evaluator model";

    /** Header the ADMIN request may carry; forwarded to T07 only when present. */
    static final String IDEMPOTENCY_KEY_HEADER = "Idempotency-Key";

    /** Property that holds the runs when T07 wraps the list in a page object. */
    private static final String ITEMS_FIELD = "items";

    /** Property that holds the runs across every page when T07 paginates. */
    private static final String TOTAL_FIELD = "total";

    /** Query parameter of T07 with the runs per page. */
    private static final String LIMIT_PARAM = "limit";

    /** Query parameter of T07 with the runs to skip. */
    private static final String OFFSET_PARAM = "offset";

    /** RestClient to the T07 endpoints, behind the Gateway. */
    private final RestClient t07RestClient;

    /** Turns T07 problem+json answers into domain exceptions. */
    private final T07ErrorTranslator errorTranslator;

    /**
     * Creates the real client; the qualifier names the T07 bean.
     *
     * @param restClient client to the T07 endpoints
     * @param translator maps upstream errors to domain exceptions
     */
    public T07LlmCalibrationClient(@Qualifier(T07ClientConfig.T07_REST_CLIENT) RestClient restClient,
                                   T07ErrorTranslator translator) {
        this.t07RestClient = restClient;
        this.errorTranslator = translator;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Optional<Map<String, Object>> findInstitutionalProfile() {
        try {
            Map<String, Object> profile = execute(() -> t07RestClient.get().uri(PROFILE_PATH)
                    .retrieve()
                    .onStatus(HttpStatusCode::isError, this::throwUpstreamError)
                    .body(new ParameterizedTypeReference<>() {
                    }), UNREADABLE_MESSAGE);
            return Optional.ofNullable(profile);
        } catch (LlmCalibrationException noProfile) {
            // A Gateway route-not-found also answers 404; telling it apart from
            // "no profile configured" needs the problem type of T07.
            if (noProfile.getStatusCode().value() == HttpStatus.NOT_FOUND.value()) {
                return Optional.empty();
            }
            throw noProfile;
        }
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public List<Map<String, Object>> findRuns() {
        // The contract declares a free object: the list is read untyped so a
        // bare array and an items wrapper are both accepted.
        Object answer = execute(() -> t07RestClient.get().uri(RUNS_PATH)
                .retrieve()
                .onStatus(HttpStatusCode::isError, this::throwUpstreamError)
                .body(Object.class), UNREADABLE_RUNS_MESSAGE);
        return toRuns(answer);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public RunsPage findRunsPage(int limit, long offset) {
        Object answer = execute(() -> t07RestClient.get()
                .uri(uriBuilder -> uriBuilder.path(RUNS_PATH)
                        .queryParam(LIMIT_PARAM, limit).queryParam(OFFSET_PARAM, offset).build())
                .retrieve()
                .onStatus(HttpStatusCode::isError, this::throwUpstreamError)
                .body(Object.class), UNREADABLE_RUNS_MESSAGE);
        List<Map<String, Object>> runs = toRuns(answer);
        if (answer instanceof Map<?, ?> page && page.get(TOTAL_FIELD) instanceof Number total) {
            return new RunsPage(runs, total.longValue());
        }
        // An older T07 ignores limit and offset and answers every run: cut the page here.
        int from = (int) Math.min(offset, runs.size());
        int to = (int) Math.min((long) from + limit, runs.size());
        return new RunsPage(List.copyOf(runs.subList(from, to)), runs.size());
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Map<String, Object> startRun(String idempotencyKey) {
        log.debug("Starting an institutional calibration run on T07");
        Map<String, Object> accepted = execute(() -> t07RestClient.post().uri(RUNS_PATH)
                .headers(headers -> forwardIdempotencyKey(headers, idempotencyKey))
                .retrieve()
                .onStatus(HttpStatusCode::isError, this::throwUpstreamError)
                .body(new ParameterizedTypeReference<>() {
                }), UNREADABLE_RUNS_MESSAGE);
        return accepted != null ? accepted : Map.of();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Map<String, Object> findRun(UUID runId) {
        Map<String, Object> run = execute(() -> t07RestClient.get().uri(RUN_PATH, runId)
                .retrieve()
                .onStatus(HttpStatusCode::isError, this::throwUpstreamError)
                .body(new ParameterizedTypeReference<>() {
                }), UNREADABLE_RUNS_MESSAGE);
        if (run == null) {
            // Unlike the profile, a run that exists always has a body.
            throw new LlmCalibrationException(HttpStatus.BAD_GATEWAY, UNREADABLE_RUNS_MESSAGE);
        }
        return run;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Optional<Map<String, Object>> findActiveEvaluatorModel() {
        // T07 answers 200 without a body while no model is active.
        Map<String, Object> active = execute(() -> t07RestClient.get().uri(ACTIVE_MODEL_PATH)
                .retrieve()
                .onStatus(HttpStatusCode::isError, this::throwUpstreamError)
                .body(new ParameterizedTypeReference<>() {
                }), UNREADABLE_MODEL_MESSAGE);
        return active == null || active.isEmpty() ? Optional.empty() : Optional.of(active);
    }

    /**
     * Sends the Idempotency-Key T07 requires to start a run: the one of the
     * ADMIN request, or a new UUID when it brought none.
     *
     * @param headers headers of the call to T07
     * @param idempotencyKey key received from the ADMIN, null or blank when none
     */
    private static void forwardIdempotencyKey(HttpHeaders headers, String idempotencyKey) {
        headers.set(IDEMPOTENCY_KEY_HEADER,
                StringUtils.hasText(idempotencyKey) ? idempotencyKey : UUID.randomUUID().toString());
    }

    /**
     * Reads the runs out of the T07 answer, either a bare array or an object
     * that wraps it in {@code items}. The runs keep the fields and the order
     * T07 gave them.
     *
     * @param answer the JSON answer as the RestClient read it, null when empty
     * @return the runs, empty when T07 sent no body
     */
    private static List<Map<String, Object>> toRuns(Object answer) {
        if (answer == null) {
            return List.of();
        }
        Object items = answer instanceof Map<?, ?> page ? page.get(ITEMS_FIELD) : answer;
        if (!(items instanceof List<?> elements)) {
            throw new LlmCalibrationException(HttpStatus.BAD_GATEWAY, UNREADABLE_RUNS_MESSAGE);
        }
        List<Map<String, Object>> runs = new ArrayList<>(elements.size());
        for (Object element : elements) {
            runs.add(toRun(element));
        }
        return runs;
    }

    /**
     * Reads one element of the list as a run, keeping every field as sent.
     *
     * @param element an element of the T07 list
     * @return the run with its fields in the order T07 sent them
     */
    private static Map<String, Object> toRun(Object element) {
        if (!(element instanceof Map<?, ?> fields)) {
            throw new LlmCalibrationException(HttpStatus.BAD_GATEWAY, UNREADABLE_RUNS_MESSAGE);
        }
        Map<String, Object> run = new LinkedHashMap<>();
        fields.forEach((name, value) -> run.put(String.valueOf(name), value));
        return run;
    }

    /**
     * Runs a call distinguishing a T07 that did not answer from one that
     * answered something the client could not read.
     * @param call the T07 call
     * @param unreadableMessage message of the 502 of an unreadable answer
     * @param <T> return type of the call
     * @return the answer of the call
     */
    private <T> T execute(Supplier<T> call, String unreadableMessage) {
        try {
            return call.get();
        } catch (ResourceAccessException unreachable) {
            throw errorTranslator.fromIoFailure(unreachable, LlmCalibrationException::new);
        } catch (RestClientException unreadable) {
            log.error("T07 answer does not respect the contract: {}", unreadable.getMessage());
            throw new LlmCalibrationException(HttpStatus.BAD_GATEWAY, unreadableMessage, unreadable);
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
        throw errorTranslator.fromResponse(response, LlmCalibrationException::new);
    }
}
