package ar.edu.utn.frc.tup.p4.challenges;

import ar.edu.utn.frc.tup.p4.platform.config.ClockConfig;
import ar.edu.utn.frc.tup.p4.platform.config.CorrectionSignatureFilter;
import ar.edu.utn.frc.tup.p4.platform.config.GatewayIdentityFilter;
import ar.edu.utn.frc.tup.p4.platform.config.SecurityConfig;
import ar.edu.utn.frc.tup.p4.platform.web.EngineAuthzProblemFactory;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.platform.web.GlobalExceptionHandler;
import ar.edu.utn.frc.tup.p4.platform.web.ProblemDetailsFactory;
import ar.edu.utn.frc.tup.p4.platform.web.RoadmapEligibilityExceptionHandler;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.client.CourseAccessClient;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.mockito.Mockito;

/** Persistence and HTTP infrastructure only; no scheduling or message consumers. */
@Configuration(proxyBeanMethods = false)
@EnableAutoConfiguration
@EntityScan(basePackageClasses = ChallengeEntity.class)
@EnableJpaRepositories(basePackageClasses = ChallengeRepository.class)
@Import({ClockConfig.class, SecurityConfig.class, GatewayIdentityFilter.class, CorrectionSignatureFilter.class,
        GlobalExceptionHandler.class, EngineAuthzProblemFactory.class, RoadmapEligibilityExceptionHandler.class,
        ProblemDetailsFactory.class})
public class ChallengeWebFixture {

    /** Courses sits outside this slice; the mock answers no teaching role. */
    @Bean
    CourseAccessClient courseAccessClient() {
        CourseAccessClient client = Mockito.mock(CourseAccessClient.class);
        Mockito.when(client.hasGitOrganization(Mockito.any(), Mockito.any())).thenReturn(true);
        return client;
    }
}
