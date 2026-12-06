package ar.edu.utn.frc.tup.p4.administration.services.llm.model;

import ar.edu.utn.frc.tup.p4.administration.dtos.llm.model.DeployModelRequestDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.llm.model.LlmModelDto;
import ar.edu.utn.frc.tup.p4.common.dtos.PageDto;
import ar.edu.utn.frc.tup.p4.common.dtos.PageQueryDto;

import java.util.Optional;
import java.util.UUID;

/**
 * Application service of the LLM model facade: exposes the ADMIN screen over
 * the LLM service (T07) without owning tables or domain logic.
 */
public interface LlmModelService {

    /**
     * Lists the deployed evaluator models, one page of the list T07 returns.
     * The order T07 documents (by slot) is preserved.
     *
     * @param query page and size requested, the default size is 10.
     * @return the page envelope, never null.
     */
    PageDto<LlmModelDto> getModels(PageQueryDto query);

    /**
     * Returns the evaluator model currently active, if any.
     *
     * @return the active model.
     */
    Optional<LlmModelDto> getActiveModel();

    /**
     * Activates an evaluator model.
     *
     * @param modelId the model id.
     * @return the activated model.
     */
    LlmModelDto activateModel(UUID modelId);

    /**
     * Deletes an evaluator model.
     *
     * @param modelId the model id.
     */
    void deleteModel(UUID modelId);

    /**
     * Deploys a new evaluator model using a provider credential.
     *
     * @param request the deployment request.
     * @return the deployed model.
     */
    LlmModelDto deployModel(DeployModelRequestDto request);
}
