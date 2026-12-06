package ar.edu.utn.frc.tup.p4.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.util.List;

/**
 * Complete teacher-authored content; omission never silently clears private guidance.
 * @param criteria public grading expectations and percentage weights
 * @param instructionSections private instructions, explicitly empty when no guidance is desired
 */
@SuppressWarnings("PMD.CommentSize")
public record LlmGradingRubricRequest(
        @JsonProperty("criteria") @NotEmpty @Valid List<@NotNull Criterion> criteria,
        @JsonProperty("instruction_sections") @NotNull @Valid List<@NotNull InstructionSection> instructionSections) {

    /**
     * Public criterion contract, independent of the internal engine's fixed dimensions.
     * @param criterionId stable snake_case identifier
     * @param label visible name
     * @param description visible expectations
     * @param weight positive decimal percentage; rubric weights must total exactly 100
     */
    @Schema(name = "LlmGradingCriterion")
    public record Criterion(
            @JsonProperty("criterion_id") @NotBlank String criterionId,
            @JsonProperty("label") @NotBlank String label,
            @JsonProperty("description") @NotBlank String description,
            @JsonProperty("weight") @NotNull BigDecimal weight) {
    }

    /**
     * Private teacher instructions; never included in a criteria response.
     * @param sectionId stable snake_case identifier
     * @param title section heading
     * @param content instructions preserved verbatim
     */
    @Schema(name = "LlmGradingInstructionSection")
    public record InstructionSection(
            @JsonProperty("section_id") @NotBlank String sectionId,
            @JsonProperty("title") @NotBlank String title,
            @JsonProperty("content") @NotBlank String content) {
    }
}
