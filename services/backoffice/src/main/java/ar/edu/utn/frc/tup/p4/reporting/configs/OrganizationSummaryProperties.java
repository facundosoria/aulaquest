package ar.edu.utn.frc.tup.p4.reporting.configs;

import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Settings of the organization summary export
 * (reporting.organization-summary).
 */
@Getter
@Setter
@NoArgsConstructor
@Validated
@ConfigurationProperties(prefix = "reporting.organization-summary")
public class OrganizationSummaryProperties {

    /** Whether the selected courses are verified in course-service. */
    @NotNull
    private CourseVerificationMode courseVerification = CourseVerificationMode.ENFORCE;
}
