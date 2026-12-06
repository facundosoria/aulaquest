package ar.edu.utn.frc.tup.p4.bootstrap;

import ar.edu.utn.frc.tup.p4.Application;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.CourseReadAccessConfiguration;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.PracticalChallengeGatewayProperties;
import ar.edu.utn.frc.tup.p4.shared.integration.theoretical.TheoreticalChallengeGatewayProperties;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.FilterType;
import org.springframework.context.annotation.Import;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

/** Registers shared infrastructure, persistence, and property bindings once. */
@Configuration(proxyBeanMethods = false)
@Import(CourseReadAccessConfiguration.class)
@ComponentScan(basePackageClasses = Application.class, useDefaultFilters = false,
        includeFilters = @ComponentScan.Filter(type = FilterType.CUSTOM, classes = CommonInfrastructureFilter.class))
@EntityScan(basePackageClasses = ChallengeEntity.class)
@EnableJpaRepositories(basePackageClasses = ChallengeRepository.class)
@EnableConfigurationProperties({PracticalChallengeGatewayProperties.class,
        TheoreticalChallengeGatewayProperties.class})
public class CommonInfrastructureConfiguration {
}
