package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

/**
 * Wiring of the assessment session module.
 */
@Configuration
@EnableConfigurationProperties({AssessmentProperties.class, ConsentProperties.class, RevokeProperties.class,
        DesktopAppProperties.class, DesktopRequirementsProperties.class, LaunchScriptProperties.class,
        VmReleaseProperties.class, DeadlineUploadProperties.class})
public class AssessmentConfiguration {

    /**
     * Clock the module reads the time from, so tests can fix it.
     * @return the UTC system clock
     */
    @Bean
    @ConditionalOnMissingBean(Clock.class)
    Clock assessmentClock() {
        return Clock.systemUTC();
    }
}
