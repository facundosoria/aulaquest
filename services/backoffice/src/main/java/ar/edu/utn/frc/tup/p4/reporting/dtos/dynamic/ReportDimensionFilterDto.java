package ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic;

import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.List;

/**
 * Values of one dimension that keep, or leave out, the rows of a run. The
 * values are the ones the engine groups by: ids for courses and challenges.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ReportDimensionFilterDto {

    /** Most values one dimension filter lists. */
    public static final int MAX_VALUES = 5000;

    /** Dimension of the report the values belong to. */
    @NotNull(message = "each dimension filter needs its dimension")
    @Schema(description = "Dimension of the report the values belong to", example = "CHALLENGE")
    private ReportDimension dimension;

    /** Values of the dimension, as the engine groups by them. */
    @NotNull(message = "each dimension filter needs its values")
    @Size(max = MAX_VALUES, message = "a dimension filter lists at most 5000 values")
    @ArraySchema(arraySchema = @Schema(description = "Values of the dimension, as the rows carry them"),
            schema = @Schema(example = "UNKNOWN"))
    private List<@NotBlank(message = "a dimension filter value must not be blank") String> values;
}
