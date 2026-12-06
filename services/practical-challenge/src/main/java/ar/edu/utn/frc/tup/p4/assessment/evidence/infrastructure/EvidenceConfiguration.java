package ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.evidence.application.CorroborationPort;

import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.Optional;

/** Wiring of the assessment evidence read model. */
@Configuration
@EnableConfigurationProperties({EvidenceProperties.class, TelemetryProperties.class,
        ClipboardSignalProperties.class, EditPaceProperties.class, EgressWatchProperties.class,
        SharedSignalProperties.class, ProcessSignalProperties.class, AiEvidenceProperties.class,
        AiUsageProfileProperties.class})
@SuppressWarnings({"PMD.AtLeastOneConstructor", "PMD.CommentSize"})
public class EvidenceConfiguration {

    /**
     * No-op corroboration until a TML-003 rule has its server facts (CON-500). It matches
     * nothing, so every client-declared fact keeps its stored label; a real rule replaces
     * this bean instead of faking a match.
     * @return a port that never corroborates
     */
    @Bean
    @ConditionalOnMissingBean(CorroborationPort.class)
    CorroborationPort noOpCorroborationPort() {
        return fact -> Optional.empty();
    }
}
