package ar.edu.utn.frc.tup.p4.assessment.similarity.infrastructure;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/** Wiring of the similarity job. */
@Configuration
@EnableConfigurationProperties({SimilarityProperties.class, SimilarityLevelProperties.class})
@SuppressWarnings({"PMD.AtLeastOneConstructor", "PMD.CommentSize"})
public class SimilarityConfiguration {
}
