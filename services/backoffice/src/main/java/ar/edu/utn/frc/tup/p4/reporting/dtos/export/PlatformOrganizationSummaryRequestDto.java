package ar.edu.utn.frc.tup.p4.reporting.dtos.export;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDate;

/**
 * Period of the summary a platform administrator asks for. It names no
 * course: the Backoffice reads the courses of the organization itself.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class PlatformOrganizationSummaryRequestDto {

    /** First day of the period, inclusive. */
    @NotNull(message = "from is mandatory")
    private LocalDate from;

    /** Last day of the period, inclusive. */
    @NotNull(message = "to is mandatory")
    private LocalDate to;

    /** Language of the texts around the table: es, en or pt (default es). */
    @Pattern(regexp = "es|en|pt", message = "language must be es, en or pt")
    private String language;
}
