package ar.edu.utn.frc.tup.p4;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.env.PropertiesPropertySourceLoader;
import org.springframework.boot.flyway.autoconfigure.FlywayProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ClassPathResource;

/** Binds the dev seed organization from its required environment variable. */
class DevFlywayPlaceholderConfigurationTest {
    private static final String ORGANIZATION_ID = "6e570000-0000-4000-8000-000000000001";

    @Test
    void flywayPlaceholderUsesTheExplicitDevOrganizationEnvironmentVariable() {
        new ApplicationContextRunner()
                .withInitializer(context -> {
                    try {
                        context.getEnvironment().getPropertySources().addLast(
                                new PropertiesPropertySourceLoader()
                                        .load("application-dev", new ClassPathResource("application-dev.properties"))
                                        .getFirst());
                    } catch (IOException failure) {
                        throw new IllegalStateException("Could not load the dev profile configuration", failure);
                    }
                })
                .withPropertyValues("DEV_ORGANIZATION_ID=" + ORGANIZATION_ID)
                .withUserConfiguration(FlywayPropertiesConfiguration.class)
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context.getBean(FlywayProperties.class).getPlaceholders())
                            .containsEntry("dev_organization_id", ORGANIZATION_ID);
                });
    }

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(FlywayProperties.class)
    static class FlywayPropertiesConfiguration {
    }
}
