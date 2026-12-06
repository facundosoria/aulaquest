package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.authz.AuthzErrorResponder;
import ar.edu.utn.frc.tup.p4.authz.AuthzProperties;
import ar.edu.utn.frc.tup.p4.authz.PermissionAdvisor;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class AuthzServiceConfigurationTest {

    private final WebApplicationContextRunner contextRunner = new WebApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(
                    ar.edu.utn.frc.tup.p4.authz.AuthzAutoConfiguration.class))
            .withUserConfiguration(TestConfiguration.class)
            .withPropertyValues("authz.catalog-path=");

    @Test
    void starterUsesOffByDefaultAndCoursesErrorResponder() {
        contextRunner.run(context -> {
            assertEquals("OFF", context.getBean(AuthzProperties.class).getMode().name());
            assertNotNull(context.getBean(PermissionAdvisor.class));
            assertNotNull(context.getBean(AuthzErrorResponder.class));
            assertEquals(CourseAuthzErrorResponder.class,
                    context.getBean(AuthzErrorResponder.class).getClass());
        });
    }

    @Configuration(proxyBeanMethods = false)
    @Import(CourseAuthzErrorResponder.class)
    static class TestConfiguration {

    }
}
