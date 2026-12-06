package ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Request to mark or unmark a saved template as favorite (US-15). */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "New value of the favorite flag of a template")
public class ReportTemplateFavoriteRequestDto {

    /** True to mark the template as favorite, false to unmark it. */
    @NotNull
    private Boolean favorite;
}
