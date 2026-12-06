package ar.edu.utn.frc.tup.p4.administration.dtos.parameters;

import ar.edu.utn.frc.tup.p4.common.dtos.PageQueryDto;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Query of the paginated parameters catalog: page and size, plus the tab, the
 * status, the free-text search and the order the admin screen asks for, so
 * the filters and the totals cover the whole catalog and not one page.
 */
@Getter
@Setter
@NoArgsConstructor
public class ParameterCatalogQueryDto extends PageQueryDto {

    /** Largest free-text search. */
    public static final int MAX_SEARCH_LENGTH = 200;

    /** Allowed type values, any case; blank applies no filter. */
    public static final String TYPE_PATTERN = "^(?i)(\\s*|course|system)$";

    /** Allowed status values, any case; blank applies no filter. */
    public static final String STATUS_PATTERN = "^(?i)(\\s*|active|inactive)$";

    /** Allowed sort values, any case; blank keeps the order by key. */
    public static final String SORT_PATTERN = "^(?i)(\\s*|(key|name)(,(asc|desc))?)$";

    /** Optional classification filter: COURSE or SYSTEM. */
    @Pattern(regexp = TYPE_PATTERN, message = "type must be COURSE or SYSTEM")
    @Schema(description = "Only the parameters of this classification: COURSE or SYSTEM, any case. "
            + "Absent or blank applies no filter", example = "COURSE")
    private String type;

    /** Optional status filter: ACTIVE or INACTIVE (only the deprecated). */
    @Pattern(regexp = STATUS_PATTERN, message = "status must be ACTIVE or INACTIVE")
    @Schema(description = "ACTIVE leaves out the deprecated parameters; INACTIVE lists only them. "
            + "Absent or blank lists every status", example = "ACTIVE")
    private String status;

    /** Optional search in key, name and description, ignoring case. */
    @Size(max = MAX_SEARCH_LENGTH, message = "q must be at most 200 characters")
    @Schema(description = "Text searched in the key, the name and the description, ignoring case. "
            + "Absent or blank applies no search", example = "vidas")
    private String q;

    /** Requested order: key or name, optionally followed by ,asc or ,desc. */
    @Pattern(regexp = SORT_PATTERN, message = "sort must be key or name, optionally followed by ,asc or ,desc")
    @Schema(description = "Order of the rows: key or name, optionally followed by ,asc or ,desc. name orders "
            + "by the name shown, the key when there is none. By key ascending by default", example = "name,asc")
    private String sort;
}
