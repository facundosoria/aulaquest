package ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.Setter;

/** Saved report template. Only its owner can read or change it. */
@Getter
@Setter
@AllArgsConstructor
@Builder
public class ReportTemplateDto {

    /** Maximum character length of the template name. */
    public static final int NAME_MAX_LENGTH = 100;

    /** Maximum character length of the course identifier. */
    public static final int COURSE_ID_MAX_LENGTH = 64;

    /** Template identifier, assigned when saved. */
    @Schema(accessMode = Schema.AccessMode.READ_ONLY)
    private Long id;

    /** Name given by the owner. */
    @NotBlank
    @Size(max = NAME_MAX_LENGTH)
    private String name;

    /** Course the template belongs to, or null for the platform. */
    @Size(max = COURSE_ID_MAX_LENGTH)
    @JsonProperty("course_id")
    private String courseId;

    /** Saved report definition. */
    @NotNull
    @Valid
    private ReportConfigDto config;

    /** True when the owner marked this template as a favorite. */
    private boolean favorite;

    /** Jackson creator for persisted and HTTP representations. */
    @JsonCreator
    @SuppressWarnings("PMD.UnnecessaryConstructor")
    public ReportTemplateDto() {
        // Jackson requires this explicit no-args creator.
    }
}
