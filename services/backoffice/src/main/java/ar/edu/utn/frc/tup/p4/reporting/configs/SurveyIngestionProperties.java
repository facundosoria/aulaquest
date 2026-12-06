package ar.edu.utn.frc.tup.p4.reporting.configs;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Flags of reporting ingestion (prefix {@code reporting.ingestion}).
 */
@Getter
@Setter
@NoArgsConstructor
@Component
@ConfigurationProperties(prefix = "reporting.ingestion")
public class SurveyIngestionProperties {

    /** Whether the proposed SURVEY_SUBMITTED payload is processed. */
    private boolean t02SurveyEnabled;

    /** Whether COURSE_COHORT_ARCHIVED counts are stored (tpi-course#289). */
    private boolean t02CohortArchivedEnabled;
}
