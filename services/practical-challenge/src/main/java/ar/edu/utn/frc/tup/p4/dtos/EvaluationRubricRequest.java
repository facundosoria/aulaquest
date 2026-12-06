package ar.edu.utn.frc.tup.p4.dtos;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Unambiguous selection of an exact preset, challenge-owned custom weights or a profile of the professor library.
 * @param mode preset, custom or library
 * @param presetName published base name
 * @param presetVersion exact published version
 * @param weights four custom integer percentages, absent for a preset
 * @param styleChecks style criteria, custom only; absent means defaults
 * @param libraryProfileId exact library profile of the calling professor, library mode only
 */
@SuppressWarnings("PMD.CommentSize")
public record EvaluationRubricRequest(
        @JsonProperty("mode") @Schema(allowableValues = {"preset", "custom", "library"}) String mode,
        @JsonProperty("preset_name") String presetName,
        @JsonProperty("preset_version") @Schema(type = "integer", minimum = "1") BigDecimal presetVersion,
        @JsonProperty("weights") @Schema(description = "Custom only: four integer percentages totaling 100")
        Map<String, BigDecimal> weights,
        @JsonProperty("style_checks")
        @Schema(description = "Custom only: style criteria to evaluate; omitted means the default criteria of the language",
                allowableValues = {"NAMING", "LONG_METHOD", "DUPLICATE_LITERAL", "UNUSED_CODE",
                        "EMPTY_OR_BROAD_CATCH", "SYSTEM_OUT_OUTSIDE_MAIN", "LARGE_CLASS"})
        List<String> styleChecks,
        @JsonProperty("library_profile_id")
        @Schema(description = "Library mode only: id of one of the calling professor's reusable profiles")
        UUID libraryProfileId) {

    /**
     * Selection of a preset or custom weights with style criteria and no library profile.
     * @param selectionMode preset or custom
     * @param presetRef published base name
     * @param presetRev exact published version
     * @param percentages four custom integer percentages, absent for a preset
     * @param checks style criteria, custom only
     */
    public EvaluationRubricRequest(String selectionMode, String presetRef, BigDecimal presetRev,
            Map<String, BigDecimal> percentages, List<String> checks) {
        this(selectionMode, presetRef, presetRev, percentages, checks, null);
    }

    /**
     * Selection without style criteria, which means all of them.
     * @param selectionMode preset or custom
     * @param presetRef published base name
     * @param presetRev exact published version
     * @param percentages four custom integer percentages, absent for a preset
     */
    public EvaluationRubricRequest(String selectionMode, String presetRef, BigDecimal presetRev,
            Map<String, BigDecimal> percentages) {
        this(selectionMode, presetRef, presetRev, percentages, null);
    }

    /**
     * Unknown options are never silently ignored by a permissive application mapper.
     * @param key unsupported option
     * @param value rejected value
     */
    @JsonAnySetter
    public void rejectUnknown(String key, Object value) {
        throw new IllegalArgumentException("Unknown rubric field: " + key);
    }
}
