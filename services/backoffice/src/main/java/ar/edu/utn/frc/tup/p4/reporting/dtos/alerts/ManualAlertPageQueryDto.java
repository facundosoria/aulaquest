package ar.edu.utn.frc.tup.p4.reporting.dtos.alerts;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Pattern;
import lombok.NoArgsConstructor;

/** Query of GET /reports/alerts/manual/page, with its own sortable fields. */
@NoArgsConstructor
public class ManualAlertPageQueryDto extends AlertPageQueryDto {

    /** Allowed sort values, any case; blank keeps the current order. */
    public static final String SORT_PATTERN = "^(?i)(\\s*|(title|notices_count|created_at)(,(asc|desc))?)$";

    /** {@inheritDoc} */
    @Override
    @Pattern(regexp = SORT_PATTERN, message = "sort must be one of title, notices_count or created_at, "
            + "optionally followed by ,asc or ,desc")
    @Schema(description = "Order of the rows: title, notices_count or created_at, optionally followed by "
            + ",asc or ,desc. Newest first by default", example = "created_at,desc")
    public String getSort() {
        return super.getSort();
    }
}
