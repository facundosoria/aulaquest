package ar.edu.utn.frc.tup.p4.administration.dtos.llm.provider;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Model discovered dynamically through an active provider credential.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class DiscoveredModelDto {

    /**
     * Model identifier according to the provider, e.g. claude-3-7-sonnet.
     */
    @JsonProperty("model_id")
    @JsonAlias({"modelId", "model_id"})
    private String modelId;

    /**
     * Human-readable model name.
     */
    private String name;

    /**
     * Optional description or capabilities summary.
     */
    private String description;

    /**
     * Maximum context window tokens supported.
     */
    @JsonProperty("context_window")
    @JsonAlias({"contextWindow", "context_window"})
    private Integer contextWindow;
}
