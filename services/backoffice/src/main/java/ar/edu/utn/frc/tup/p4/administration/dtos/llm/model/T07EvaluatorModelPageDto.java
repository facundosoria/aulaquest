package ar.edu.utn.frc.tup.p4.administration.dtos.llm.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * Page of evaluator models as llm-service (T07) answers
 * {@code GET /admin/evaluator-models} ({@code DeploymentPage}).
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class T07EvaluatorModelPageDto {

    /** Candidate models, ordered by slot. */
    private List<T07EvaluatorModelDto> items;
}
