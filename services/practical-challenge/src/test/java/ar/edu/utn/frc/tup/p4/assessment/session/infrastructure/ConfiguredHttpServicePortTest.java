package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.HttpServiceStackPort;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The deployment answers the catalog with the HTTP service port of a technology: the port its stack section
 * declares, and none at all when that section declares no port or does not serve {@code RUN}. The answer is a
 * bean of its own so the catalog is never told that no technology runs an HTTP service just because the
 * providers of the session stack are not registered.
 */
class ConfiguredHttpServicePortTest {

    private static final String JAVA = "app.assessment.stack.";

    private static final String CSHARP = "app.assessment.stack.languages.csharp.";

    private static final String JAVASCRIPT = "app.assessment.stack.languages.javascript.";

    private static MockEnvironment environment(String... properties) {
        MockEnvironment environment = new MockEnvironment();
        for (String property : properties) {
            int separator = property.indexOf('=');
            environment = environment.withProperty(property.substring(0, separator),
                    property.substring(separator + 1));
        }
        return environment;
    }

    private static HttpServiceStackPort port(String... properties) {
        return new ConfiguredHttpServicePort(environment(properties));
    }

    @Test
    void aJavaToolchainThatServesRunAndDeclaresAnHttpPortIsAnHttpService() {
        assertThat(port(JAVA + "http-port=8080").httpServicePort(ProgrammingLanguage.JAVA)).hasValue(8080);
    }

    @Test
    void aCsharpToolchainThatServesRunAndDeclaresAnHttpPortIsAnHttpService() {
        assertThat(port(CSHARP + "http-port=8081").httpServicePort(ProgrammingLanguage.CSHARP)).hasValue(8081);
    }

    @Test
    void aToolchainThatDeclaresNoHttpPortIsNotAnHttpService() {
        HttpServiceStackPort javaOnly = port(JAVA + "http-port=8080");

        assertThat(javaOnly.httpServicePort(ProgrammingLanguage.CSHARP)).isEmpty();
        assertThat(javaOnly.httpServicePort(ProgrammingLanguage.JAVASCRIPT)).isEmpty();
        assertThat(port().httpServicePort(ProgrammingLanguage.JAVA)).isEmpty();
    }

    @Test
    void aToolchainThatDoesNotServeRunIsNotAnHttpService() {
        assertThat(port(JAVA + "http-port=8080", JAVA + "kinds=BUILD,TEST")
                .httpServicePort(ProgrammingLanguage.JAVA)).isEmpty();
        assertThat(port(CSHARP + "http-port=8080", CSHARP + "kinds=TEST")
                .httpServicePort(ProgrammingLanguage.CSHARP)).isEmpty();
    }

    @Test
    void anHttpPortOutsideTheTcpRangeIsNotAnHttpService() {
        assertThat(port(JAVA + "http-port=0").httpServicePort(ProgrammingLanguage.JAVA)).isEmpty();
        assertThat(port(JAVA + "http-port=70000").httpServicePort(ProgrammingLanguage.JAVA)).isEmpty();
    }

    @Test
    void aValueThatIsNotAPortNumberIsNotAnHttpService() {
        assertThat(port(CSHARP + "http-port=http").httpServicePort(ProgrammingLanguage.CSHARP)).isEmpty();
    }

    @Test
    void aLanguageWithoutAToolchainSectionIsNotAnHttpService() {
        assertThat(port(JAVA + "http-port=8080").httpServicePort(ProgrammingLanguage.SQL)).isEmpty();
        assertThat(port(JAVA + "http-port=8080").httpServicePort(null)).isEmpty();
    }

    @Test
    void thePortIsABeanOfTheDeploymentEvenWithoutTheStackProvidersOfTheSession() {
        new ApplicationContextRunner().withUserConfiguration(Ports.class)
                .withPropertyValues(JAVA + "http-port=8080", CSHARP + "http-port=8082")
                .run(context -> {
                    HttpServiceStackPort registered = context.getBean(HttpServiceStackPort.class);

                    assertThat(registered.httpServicePort(ProgrammingLanguage.JAVA)).hasValue(8080);
                    assertThat(registered.httpServicePort(ProgrammingLanguage.CSHARP)).hasValue(8082);
                    assertThat(registered.httpServicePort(ProgrammingLanguage.TYPESCRIPT)).isEmpty();
                });
    }

    /** The provider of the port, without any of the adapters that read a full stack section. */
    @Configuration
    @Import(ConfiguredHttpServicePort.class)
    static class Ports {
    }
}
