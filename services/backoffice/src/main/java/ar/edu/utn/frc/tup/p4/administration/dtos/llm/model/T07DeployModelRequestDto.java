package ar.edu.utn.frc.tup.p4.administration.dtos.llm.model;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Deploy payload as llm-service (T07) accepts it under
 * {@code /admin/provider-credentials/{credentialId}/deployments}
 * ({@code CreateDeployment}), kept apart from the frozen facade DTO
 * ({@link DeployModelRequestDto}) so the T07 wire never leaks to the ADMIN
 * screen. T07 registers the model as an evaluator candidate in one of its
 * candidate slots; the inference settings of the facade do not travel.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class T07DeployModelRequestDto {

    /** Provider model id, e.g. "gpt-4o-mini"; T07 rejects a blank one. */
    @JsonProperty("model_id")
    private String modelId;

    /** Candidate slot the model takes, 1 to 3. */
    private Integer slot;
}
