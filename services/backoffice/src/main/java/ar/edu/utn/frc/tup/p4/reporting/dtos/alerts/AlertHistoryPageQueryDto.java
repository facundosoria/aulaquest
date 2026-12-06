package ar.edu.utn.frc.tup.p4.reporting.dtos.alerts;

import ar.edu.utn.frc.tup.p4.reporting.entities.AlertIndicator;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Pattern;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Query of GET /reports/alerts/page: own sort fields and indicator filter. */
@Getter
@Setter
@NoArgsConstructor
public class AlertHistoryPageQueryDto extends AlertPageQueryDto {

    /** Optional exact indicator filter (enum code); null applies none. */
    @Schema(description = "Only the alerts of this exact indicator (stored code), independent of q. "
            + "Absent or blank applies no filter; an unknown code answers 400", example = "FAILURE_RATE")
    private AlertIndicator indicator;

    /** Allowed sort values, any case; blank keeps the current order. */
    public static final String SORT_PATTERN =
            "^(?i)(\\s*|(indicator|status|current_value|triggered_at|notified_at)(,(asc|desc))?)$";

    /** {@inheritDoc} */
    @Override
    @Pattern(regexp = SORT_PATTERN, message = "sort must be one of indicator, status, current_value, "
            + "triggered_at or notified_at, optionally followed by ,asc or ,desc")
    @Schema(description = "Order of the rows: indicator, status, current_value, triggered_at or notified_at, "
            + "optionally followed by ,asc or ,desc. indicator and status order by the stored code. "
            + "Never notified rows go last ascending, first descending. Status, then newest first, by default",
            example = "triggered_at,desc")
    public String getSort() {
        return super.getSort();
    }
}
