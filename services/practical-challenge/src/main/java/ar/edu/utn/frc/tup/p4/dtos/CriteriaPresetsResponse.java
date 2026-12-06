package ar.edu.utn.frc.tup.p4.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

/**
 * Ready-made rubrics of three levels for a language. Each one is a complete, valid rubric that
 * the client can load as the starting point of an edit.
 *
 * @param language the language the presets were adapted to
 * @param presets the presets, from the lightest to the strictest
 */
@Schema(description = "Level presets of the criteria block, adapted to a language")
@SuppressWarnings("PMD.CommentSize")
public record CriteriaPresetsResponse(
        @JsonProperty("language") String language,
        @JsonProperty("presets") List<Preset> presets) {

    /**
     * One preset.
     *
     * @param id stable id
     * @param name name shown to a person, in Spanish
     * @param description what the level asks for
     * @param validation the rubric normalized, with the weights it really uses
     */
    public record Preset(
            @JsonProperty("id") String id,
            @JsonProperty("name") String name,
            @JsonProperty("description") String description,
            @JsonProperty("rubric") RubricValidationResponse validation) {
    }
}
