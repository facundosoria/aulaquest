package ar.edu.utn.frc.tup.p4.progress;

import static org.mockito.Mockito.mock;

import ar.edu.utn.frc.tup.p4.attempts.service.StreakService;
import ar.edu.utn.frc.tup.p4.platform.config.CorrectionSignatureFilter;
import ar.edu.utn.frc.tup.p4.platform.config.GatewayIdentityFilter;
import ar.edu.utn.frc.tup.p4.platform.config.SecurityConfig;
import ar.edu.utn.frc.tup.p4.platform.web.EngineAuthzProblemFactory;
import ar.edu.utn.frc.tup.p4.platform.web.GlobalExceptionHandler;
import ar.edu.utn.frc.tup.p4.platform.web.ProblemDetailsFactory;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.CourseStreakSettingsProvider;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.client.CourseAccessClient;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.StudentStreakClaimRepository;
import java.time.Clock;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

/** Persistence and HTTP infrastructure only; no scheduling or message consumers. */
@Configuration(proxyBeanMethods = false)
@EnableAutoConfiguration
@EntityScan(basePackageClasses = ChallengeEntity.class)
@EnableJpaRepositories(basePackageClasses = ChallengeRepository.class)
@Import({SecurityConfig.class, GatewayIdentityFilter.class, CorrectionSignatureFilter.class,
        GlobalExceptionHandler.class, EngineAuthzProblemFactory.class, ProblemDetailsFactory.class})
class ProgressWebFixture {

    @Bean
    CourseStreakSettingsProvider courseStreakSettingsProvider() {
        return mock(CourseStreakSettingsProvider.class);
    }

    @Bean({"courseAccessClient", "readCourseAccessClient"})
    CourseAccessClient courseAccessClient() {
        return mock(CourseAccessClient.class);
    }

    @Bean
    StreakService streakService() {
        return mock(StreakService.class);
    }

    @Bean
    Clock streakProgressClock() {
        return Clock.systemUTC();
    }
}
