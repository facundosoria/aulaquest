package ar.edu.utn.frc.tup.p4.administration.dtos.llm.provider;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Answer of llm-service (T07) to a model connectivity test
 * ({@code ChatResponse} of {@code /admin/provider-credentials/{id}/test-model}),
 * kept apart from the facade {@link TestModelResponseDto}: T07 answers the
 * text of the model and its token usage, not a test verdict.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class T07ChatResponseDto {

    /** Text the model answered to the test prompt. */
    private String text;

    /** Input tokens the test consumed. */
    @JsonProperty("input_tokens")
    private Integer inputTokens;

    /** Output tokens the test consumed. */
    @JsonProperty("output_tokens")
    private Integer outputTokens;
}
