package ar.edu.utn.frc.tup.p4.administration.dtos.settings;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Body of a system setting update (HU19): the new value only.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Schema(description = "New value of a system setting.")
public class UpdateSystemSettingRequestDto {

    /**
     * New value; its shape depends on the key and is checked by SystemSettingRules.
     * Not @NotNull: SYS-07 takes null to remove the logo, so the rules answer
     * "Value is mandatory" for every other key.
     */
    @Schema(description = "Text for SYS-01..04; object with min_days, default_days and max_days for SYS-05; "
            + "list of domains for SYS-06; base64 data URL of an SVG, PNG or WebP logo, or null, for SYS-07",
            example = "yyyy-MM-dd", nullable = true)
    private Object value;
}
