package ar.edu.utn.frc.tup.p4.administration.dtos.llm.provider;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.Map;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Model discovered by llm-service (T07), as listed in the {@code ModelPage}
 * of {@code /admin/provider-credentials/{id}/discover-models}
 * ({@code ModelDescriptorResponse}), kept apart from the facade
 * {@link DiscoveredModelDto}.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class T07ModelDescriptorDto {

    /** Model id according to the provider. */
    @JsonProperty("model_id")
    private String modelId;

    /** Human-readable model name. */
    @JsonProperty("display_name")
    private String displayName;

    /** Model revision, when the provider publishes one. */
    private String revision;

    /** Capability flags of the adapter, e.g. streaming or structured_json. */
    private Map<String, Object> capabilities;

    /** Provider metadata, e.g. context_window_tokens. */
    private Map<String, Object> metadata;
}
