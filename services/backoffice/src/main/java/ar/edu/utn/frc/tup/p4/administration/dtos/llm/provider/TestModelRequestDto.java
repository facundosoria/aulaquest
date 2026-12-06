package ar.edu.utn.frc.tup.p4.administration.dtos.llm.provider;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotBlank;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Request payload to test model connectivity through a credential.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class TestModelRequestDto {

    /**
     * Identifier of the model to test.
     */
    @NotBlank(message = "model_id is required")
    @JsonProperty("model_id")
    @JsonAlias({"modelId", "model_id"})
    private String modelId;

    /**
     * Optional slot number for testing configuration.
     */
    private Integer slot;
}
