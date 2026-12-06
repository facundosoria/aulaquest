package ar.edu.utn.frc.tup.p4.dtos;

import ar.edu.utn.frc.tup.p4.entities.GradingPlanTemplateEntity;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.time.Instant;
import java.util.UUID;

/** Wire views of the professor-owned, reusable grading plan templates. */
@SuppressWarnings({"PMD.MissingStaticMethodInNonInstantiatableClass", "PMD.CommentSize"})
public final class GradingPlanTemplateViews {
    /** Namespace only. */
    private GradingPlanTemplateViews() { }

    /**
     * Create and replace body; the stored document is the normalized one.
     * @param name display name, trimmed, 1 to 100 characters, unique per professor ignoring case
     * @param document complete plan document, validated like a plan save
     */
    @Schema(name = "GradingPlanTemplateWriteRequest")
    public record WriteRequest(
            @Schema(description = "Display name, trimmed, 1 to 100 characters, unique among the caller's templates "
                    + "ignoring case", maxLength = GradingPlanTemplateEntity.NAME_LENGTH)
            @JsonProperty("name") @NotBlank String name,
            @JsonProperty("document") @NotNull @Valid GradingPlanDocument document) { }

    /**
     * One saved template.
     * @param templateId stable identity
     * @param name display name
     * @param language language of the document
     * @param document the normalized plan document, exactly as stored
     * @param createdAt creation instant
     * @param updatedAt last rename or rewrite instant
     */
    @Schema(name = "GradingPlanTemplate")
    public record Template(
            @JsonProperty("template_id") UUID templateId,
            @JsonProperty("name") String name,
            @JsonProperty("language") ProgrammingLanguage language,
            @JsonProperty("document") GradingPlanDocument document,
            @JsonProperty("created_at") Instant createdAt,
            @JsonProperty("updated_at") Instant updatedAt) { }
}
