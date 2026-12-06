package ar.edu.utn.frc.tup.p4;

import ar.edu.utn.frc.tup.p4.authz.AuthzExceptionHandler;
import ar.edu.utn.frc.tup.p4.config.OrganizationProperties;
import ar.edu.utn.frc.tup.p4.config.ServiceClientProperties;
import ar.edu.utn.frc.tup.p4.llm.LlmKafkaProperties;
import ar.edu.utn.frc.tup.p4.tutor.infrastructure.TutorClientProperties;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.AutoConfigurationExcludeFilter;
import org.springframework.boot.context.TypeExcludeFilter;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Main class.
 */
@SpringBootApplication
@ComponentScan(excludeFilters = {
        @ComponentScan.Filter(type = FilterType.CUSTOM, classes = TypeExcludeFilter.class),
        @ComponentScan.Filter(type = FilterType.CUSTOM, classes = AutoConfigurationExcludeFilter.class),
        @ComponentScan.Filter(type = FilterType.ASSIGNABLE_TYPE, classes = AuthzExceptionHandler.class)
})
@EnableScheduling
@EnableConfigurationProperties({ServiceClientProperties.class, TutorClientProperties.class,
        LlmKafkaProperties.class, OrganizationProperties.class})
public class Application {

    /**
     * Main program.
     * @param args application args
     */
    public static void main(String[] args) {
        SpringApplication.run(Application.class, args);
    }
}
