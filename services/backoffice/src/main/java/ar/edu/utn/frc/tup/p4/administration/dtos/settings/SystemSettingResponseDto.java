package ar.edu.utn.frc.tup.p4.administration.dtos.settings;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Current state of a system setting (HU19). Single-word fields only, so the
 * snake_case wire needs no {@code @JsonProperty}.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Schema(description = "Current value and version of a system setting.")
public class SystemSettingResponseDto {

    /** Setting key, e.g. SYS-03. */
    @Schema(description = "Setting key", example = "SYS-03")
    private String key;

    /** Current value as it travels; its shape depends on the key. */
    @Schema(description = "Text for SYS-01..04; object with min_days, default_days and max_days for SYS-05; "
            + "list of domains for SYS-06; base64 data URL of the logo, or null when there is none, for SYS-07",
            nullable = true,
            example = "dd/MM/yyyy HH:mm")
    private Object value;

    /** Current version, incremented on every change. */
    @Schema(description = "Current version", example = "1")
    private Integer version;
}
