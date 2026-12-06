package ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.Setter;

import java.util.List;

/** Request to run a saved or inline dynamic report. */
@Getter
@Setter
@AllArgsConstructor
@Builder
@SuppressWarnings("PMD.UnusedAssignment")
public class ReportRunRequestDto {

    /** Smallest page size accepted. */
    public static final int MIN_PAGE_SIZE = 1;

    /** Largest page size accepted. */
    public static final int MAX_PAGE_SIZE = 1000;

    /** Page size used when the client sends none. */
    public static final int DEFAULT_PAGE_SIZE = 50;

    /** Most sort keys of one run. */
    public static final int MAX_SORT_KEYS = 5;

    /** Most dimensions or metrics one filter of a run lists. */
    public static final int MAX_FILTERS = 5;

    /** Allowed sort key: a metric or a dimension, then ,asc or ,desc. */
    public static final String SORT_PATTERN = "^[A-Za-z_]+(,(?i)(asc|desc))?$";

    /** Saved template to run, or null when the config is inline. */
    @JsonProperty("template_id")
    private Long templateId;

    /** Inline configuration, or null when a template is given. */
    @Valid
    private ReportConfigDto config;

    /** Zero-based page of the result. */
    @Min(0)
    @Schema(description = "Zero-based page", defaultValue = "0", minimum = "0")
    private int page;

    /** Rows per page. */
    @Min(MIN_PAGE_SIZE)
    @Max(MAX_PAGE_SIZE)
    @Schema(description = "Rows per page", defaultValue = "50", minimum = "1", maximum = "1000")
    @Builder.Default
    private int size = DEFAULT_PAGE_SIZE;

    // The filters and the order apply to every row before the page is cut,
    // so the total counts the rows that match and not one page.
    /** Order of the rows, first key first; empty keeps the order of the engine. */
    @Size(max = MAX_SORT_KEYS, message = "sort must list at most 5 keys")
    @ArraySchema(arraySchema = @Schema(description = "Order of the rows: metrics or dimensions of the report, "
            + "each optionally followed by ,asc or ,desc, the first key first. A row without the value of a "
            + "metric goes last in both directions. Absent keeps the order given by order, or the engine's"),
            schema = @Schema(example = "FAILURE_RATE,desc"))
    // A null element passes @Pattern and @Valid, so each list also refuses it.
    private List<@NotNull(message = "sort must not list a null key") @Pattern(regexp = SORT_PATTERN,
            message = "each sort key must be a metric or a dimension, optionally followed by ,asc or ,desc")
            String> sort;

    /** Order of the values of a dimension, used when no sort is given. */
    @Valid
    @Schema(description = "Without a sort, the rows follow the order of these values of the dimension and "
            + "the rows whose value is not listed go after them. Names live in other services, so a screen "
            + "that sorts by name sends the ids in that order. Never filters a row")
    private ReportDimensionFilterDto order;

    /** Values a dimension must take to keep the row; absent keeps every row. */
    @Valid
    @Size(max = MAX_FILTERS, message = "include must list at most 5 dimensions")
    @ArraySchema(arraySchema = @Schema(description = "Only the rows whose dimension takes one of the "
            + "values listed, for each dimension of the report listed. Absent keeps every row"))
    private List<@NotNull(message = "include must not list a null filter") ReportDimensionFilterDto> include;

    /** Filters of which one is enough to keep the row; absent keeps every row. */
    @Valid
    @Size(max = MAX_FILTERS, message = "include_any must list at most 5 dimensions")
    @JsonProperty("include_any")
    @ArraySchema(arraySchema = @Schema(description = "Keeps the rows that meet at least one of these "
            + "filters, such as a free text search resolved to the values of each dimension. Empty "
            + "values in all of them keep no row. Absent keeps every row"))
    private List<@NotNull(message = "include_any must not list a null filter") ReportDimensionFilterDto>
            includeAny;

    /** Values that leave the row out, by dimension; absent leaves none out. */
    @Valid
    @Size(max = MAX_FILTERS, message = "exclude must list at most 5 dimensions")
    @ArraySchema(arraySchema = @Schema(description = "Leaves out the rows whose dimension takes one of "
            + "the values listed. Absent leaves none out"))
    private List<@NotNull(message = "exclude must not list a null filter") ReportDimensionFilterDto> exclude;

    /** Bounds a metric must meet to keep the row; absent keeps every row. */
    @Valid
    @Size(max = MAX_FILTERS, message = "ranges must list at most 5 metrics")
    @ArraySchema(arraySchema = @Schema(description = "Bounds of the metrics of the report a row must "
            + "meet; a row without the value never meets a bound. Absent keeps every row"))
    private List<@NotNull(message = "ranges must not list a null range") ReportRangeDto> ranges;

    /** Jackson creator that retains the pagination default. */
    @JsonCreator
    public ReportRunRequestDto() {
        this.size = DEFAULT_PAGE_SIZE;
    }

    /**
     * Checks that exactly one report source is present.
     *
     * @return true when either template id or config is present, but not both
     */
    @JsonIgnore
    @Schema(hidden = true)
    @AssertTrue(message = "Exactly one of template_id or config is required")
    public boolean isTemplateXorConfig() {
        return (templateId != null) != (config != null);
    }
}
