package ar.edu.utn.frc.tup.p4.dtos;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * A reusable custom evaluation profile a professor keeps in a private library. It has the weights and style
 * criteria of a custom rubric and a display name; its language is the one of the preset it is based on.
 * @param name display name, unique among the active library profiles of the professor
 * @param presetName published base name
 * @param presetVersion exact published version
 * @param weights four integer percentages totaling 100
 * @param styleChecks style criteria; absent means the defaults of the language
 */
@SuppressWarnings("PMD.CommentSize")
public record EvaluationProfileLibraryRequest(
        @JsonProperty("name") @Schema(maxLength = EvaluationProfileLibraryRequest.NAME_MAX_LENGTH) String name,
        @JsonProperty("preset_name") String presetName,
        @JsonProperty("preset_version") @Schema(type = "integer", minimum = "1") BigDecimal presetVersion,
        @JsonProperty("weights") @Schema(description = "Four integer percentages totaling 100")
        Map<String, BigDecimal> weights,
        @JsonProperty("style_checks")
        @Schema(description = "Style criteria to evaluate; omitted means the default criteria of the language")
        List<String> styleChecks) {

    /** Longest display name of a library profile. */
    public static final int NAME_MAX_LENGTH = 100;

    /**
     * Unknown options are never silently ignored by a permissive application mapper.
     * @param key unsupported option
     * @param value rejected value
     */
    @JsonAnySetter
    public void rejectUnknown(String key, Object value) {
        throw new IllegalArgumentException("Unknown profile field: " + key);
    }
}
