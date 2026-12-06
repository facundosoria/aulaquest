package ar.edu.utn.frc.tup.p4.administration.services.llm.model.impl;

import ar.edu.utn.frc.tup.p4.administration.dtos.llm.model.DeployModelRequestDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.llm.model.LlmModelDto;
import ar.edu.utn.frc.tup.p4.administration.exceptions.llm.model.LlmModelException;
import ar.edu.utn.frc.tup.p4.administration.services.llm.model.LlmAdminClient;
import ar.edu.utn.frc.tup.p4.common.exceptions.BackofficeErrorCode;
import lombok.NoArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Default fallback implementation of {@link LlmAdminClient}, registered only while
 * no M2M client to T07 exists. Reads answer with safe empty values; mutations fail
 * with 503 instead of faking a success the LLM service never applied.
 */
@Slf4j
@NoArgsConstructor
public class DefaultLlmAdminClient implements LlmAdminClient {

    /** Actionable message returned when a mutation reaches the fallback client. */
    static final String NOT_CONFIGURED_MESSAGE =
            "The LLM service (T07) client is not configured; the operation was not applied";

    /**
     * {@inheritDoc}
     */
    @Override
    public List<LlmModelDto> listEvaluatorModels() {
        return List.of();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Optional<LlmModelDto> findActiveModel() {
        return Optional.empty();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public LlmModelDto activateModel(UUID modelId) {
        log.warn("activateModel rejected for id {}: no LLM service client configured", modelId);
        throw notConfigured();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void deleteModel(UUID modelId) {
        log.warn("deleteModel rejected for id {}: no LLM service client configured", modelId);
        throw notConfigured();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public LlmModelDto deployModel(DeployModelRequestDto request) {
        log.warn("deployModel rejected: no LLM service client configured");
        throw notConfigured();
    }

    /**
     * Builds the 503 raised by every mutation of the fallback client.
     *
     * @return the exception to throw.
     */
    private LlmModelException notConfigured() {
        return new LlmModelException(HttpStatus.SERVICE_UNAVAILABLE,
                BackofficeErrorCode.BACKOFFICE_LLM_NOT_CONFIGURED,
                Map.of("dependency", "T07_LLM"), NOT_CONFIGURED_MESSAGE);
    }
}
