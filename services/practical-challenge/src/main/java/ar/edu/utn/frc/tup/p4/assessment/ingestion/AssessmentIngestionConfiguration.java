package ar.edu.utn.frc.tup.p4.assessment.ingestion;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/** Registers the typed configuration of the batch ingestion module. */
@Configuration
@EnableConfigurationProperties({AssessmentIngestionProperties.class, RejectionEvidenceProperties.class})
@SuppressWarnings("PMD.AtLeastOneConstructor")
public class AssessmentIngestionConfiguration {
}
