package ar.edu.utn.frc.tup.p4.configs;

import org.junit.jupiter.api.Test;
import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.core.env.SystemEnvironmentPropertySource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.support.ResourcePropertySource;
import org.springframework.core.io.UrlResource;
import org.springframework.core.io.support.PropertiesLoaderUtils;
import org.springframework.mock.env.MockEnvironment;

import java.io.IOException;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ProdProfileGuardEnvironmentPostProcessorTest {

    private static final String[][] PLATFORM_ENDPOINTS = {
        {"spring.kafka.bootstrap-servers", "KAFKA_BOOTSTRAP"},
        {"eureka.client.service-url.defaultZone", "EUREKA_URL"},
        {"app.gateway-url", "GATEWAY_URL"},
        {"app.jwks-url", "JWKS_URL"},
    };

    private final ProdProfileGuardEnvironmentPostProcessor processor = new ProdProfileGuardEnvironmentPostProcessor();

    private final SpringApplication application = new SpringApplication();

    @Test
    void prodWithTheFakeTutorClientFailsStartup() {
        MockEnvironment environment = withPlatformEndpoints(new MockEnvironment())
                .withProperty("app.tutor.client", "fake");
        environment.setActiveProfiles("prod");

        assertThatThrownBy(() -> processor.postProcessEnvironment(environment, application))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("app.tutor.client")
                .hasMessageContaining("value: fake")
                .hasMessageContaining("TUTOR_CLIENT=http");
    }

    @Test
    void prodWithAnUnsetTutorClientFailsStartupBecauseUnsetMeansFake() {
        MockEnvironment environment = withPlatformEndpoints(new MockEnvironment());
        environment.setActiveProfiles("prod");

        assertThatThrownBy(() -> processor.postProcessEnvironment(environment, application))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("TUTOR_CLIENT=http");
    }

    @Test
    void aBlankTutorClientIsRejected() {
        MockEnvironment environment = withPlatformEndpoints(new MockEnvironment())
                .withProperty("app.tutor.client", "");
        environment.setActiveProfiles("prod");

        assertThatThrownBy(() -> processor.postProcessEnvironment(environment, application))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("TUTOR_CLIENT=http");
    }

    @Test
    void theFakeCheckIgnoresCaseAndSurroundingSpaces() {
        MockEnvironment environment = withPlatformEndpoints(new MockEnvironment())
                .withProperty("app.tutor.client", " FAKE ");
        environment.setActiveProfiles("prod");

        assertThatThrownBy(() -> processor.postProcessEnvironment(environment, application))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void fakeIsRejectedWhenProdIsActiveTogetherWithDev() {
        MockEnvironment environment = withPlatformEndpoints(new MockEnvironment())
                .withProperty("app.tutor.client", "fake");
        environment.setActiveProfiles("prod", "dev");

        assertThatThrownBy(() -> processor.postProcessEnvironment(environment, application))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void prodWithTheHttpTutorClientAndAllEndpointsStarts() {
        MockEnvironment environment = withPlatformEndpoints(new MockEnvironment())
                .withProperty("app.tutor.client", "http");
        environment.setActiveProfiles("prod");

        assertThatCode(() -> processor.postProcessEnvironment(environment, application)).doesNotThrowAnyException();
    }

    @Test
    void devWithTheFakeTutorClientStarts() {
        MockEnvironment environment = new MockEnvironment().withProperty("app.tutor.client", "fake");
        environment.setActiveProfiles("dev");

        assertThatCode(() -> processor.postProcessEnvironment(environment, application)).doesNotThrowAnyException();
    }

    @Test
    void withNoActiveProfileStartupFailsTellingHowToSetOne() {
        MockEnvironment environment = new MockEnvironment();

        assertThatThrownBy(() -> processor.postProcessEnvironment(environment, application))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("No Spring profile is active")
                .hasMessageContaining("SPRING_PROFILES_ACTIVE=prod")
                .hasMessageContaining("SPRING_PROFILES_ACTIVE=dev");
    }

    @Test
    void withNoActiveProfileAndTheAllowFlagTheFakeTutorClientIsAllowed() {
        MockEnvironment environment = new MockEnvironment()
                .withProperty("app.profile-guard.allow-no-profile", "true")
                .withProperty("app.tutor.client", "fake");

        assertThatCode(() -> processor.postProcessEnvironment(environment, application)).doesNotThrowAnyException();
    }

    @Test
    void theTestResourcesAllowRunningWithoutAProfile() throws IOException {
        MockEnvironment environment = new MockEnvironment();
        environment.getPropertySources().addLast(
                new ResourcePropertySource(new ClassPathResource("application.properties")));

        assertThatCode(() -> processor.postProcessEnvironment(environment, application)).doesNotThrowAnyException();
    }

    @Test
    void prodWithTheAssessmentMocksOnIsRejected() {
        MockEnvironment environment = prodReady().withProperty("app.assessment.mock.enabled", "true");

        assertThatThrownBy(() -> processor.postProcessEnvironment(environment, application))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("app.assessment.mock.enabled")
                .hasMessageContaining("ASSESSMENT_MOCK_ENABLED=false");
    }

    @Test
    void prodWithTheAssessmentMocksOffOrUnsetStarts() {
        MockEnvironment off = prodReady().withProperty("app.assessment.mock.enabled", "false");
        MockEnvironment unset = prodReady();

        assertThatCode(() -> processor.postProcessEnvironment(off, application)).doesNotThrowAnyException();
        assertThatCode(() -> processor.postProcessEnvironment(unset, application)).doesNotThrowAnyException();
    }

    @Test
    void devWithTheAssessmentMocksOnStarts() {
        MockEnvironment environment = new MockEnvironment().withProperty("app.assessment.mock.enabled", "true");
        environment.setActiveProfiles("dev");

        assertThatCode(() -> processor.postProcessEnvironment(environment, application)).doesNotThrowAnyException();
    }

    @Test
    void platformEndpointsAreNotRequiredOutsideProd() {
        MockEnvironment environment = new MockEnvironment().withProperty("app.gateway-url", "");
        environment.setActiveProfiles("dev");

        assertThatCode(() -> processor.postProcessEnvironment(environment, application)).doesNotThrowAnyException();
    }

    @Test
    void theSystemEnvironmentSpellingOfTheTutorClientIsRejected() {
        MockEnvironment environment = withPlatformEndpoints(new MockEnvironment());
        environment.setActiveProfiles("prod");
        environment.getPropertySources().addFirst(
                new SystemEnvironmentPropertySource("systemEnvironment", Map.of("APP_TUTOR_CLIENT", "fake")));

        assertThatThrownBy(() -> processor.postProcessEnvironment(environment, application))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("value: fake");
    }

    @Test
    void theTutorClientVariableFromTheSystemEnvironmentReachesTheGuardThroughTheProdFile() throws IOException {
        MockEnvironment environment = withPlatformEndpoints(prodFileEnvironment());
        environment.getPropertySources().addFirst(
                new SystemEnvironmentPropertySource("systemEnvironment", Map.of("TUTOR_CLIENT", "fake")));

        assertThatThrownBy(() -> processor.postProcessEnvironment(environment, application))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("value: fake");
    }

    @Test
    void theProdFileDefaultsTheTutorClientToHttpSoTheGuardPasses() throws IOException {
        MockEnvironment environment = withPlatformEndpoints(prodFileEnvironment());

        assertThat(environment.getProperty("app.tutor.client")).isEqualTo("http");
        assertThatCode(() -> processor.postProcessEnvironment(environment, application)).doesNotThrowAnyException();
    }

    @Test
    void theProdFileFailsToResolveEachPlatformUrlWhenItsVariableIsMissing() throws IOException {
        for (String[] keyAndVariable : PLATFORM_ENDPOINTS) {
            MockEnvironment environment = prodFileEnvironment();

            assertThatThrownBy(() -> environment.getProperty(keyAndVariable[0]))
                    .as(keyAndVariable[0])
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining(keyAndVariable[1]);
        }
    }

    @Test
    void theProdFileResolvesThePlatformUrlsWhenTheVariablesAreSet() throws IOException {
        MockEnvironment environment = prodFileEnvironment()
                .withProperty("KAFKA_BOOTSTRAP", "bus:9092")
                .withProperty("EUREKA_URL", "http://eureka:8761/eureka/")
                .withProperty("GATEWAY_URL", "http://gw:8080")
                .withProperty("JWKS_URL", "http://gw:8080/.well-known/jwks.json");

        assertThat(environment.getProperty("spring.kafka.bootstrap-servers")).isEqualTo("bus:9092");
        assertThat(environment.getProperty("eureka.client.service-url.defaultZone"))
                .isEqualTo("http://eureka:8761/eureka/");
        assertThat(environment.getProperty("app.gateway-url")).isEqualTo("http://gw:8080");
        assertThat(environment.getProperty("app.jwks-url")).isEqualTo("http://gw:8080/.well-known/jwks.json");
        assertThatCode(() -> processor.postProcessEnvironment(environment, application)).doesNotThrowAnyException();
    }

    @Test
    void aBlankPlatformEndpointIsRejectedNamingItsVariable() {
        for (String[] keyAndVariable : PLATFORM_ENDPOINTS) {
            MockEnvironment environment = withPlatformEndpoints(new MockEnvironment())
                    .withProperty("app.tutor.client", "http")
                    .withProperty(keyAndVariable[0], "  ");
            environment.setActiveProfiles("prod");

            assertThatThrownBy(() -> processor.postProcessEnvironment(environment, application))
                    .as(keyAndVariable[1])
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining(keyAndVariable[1])
                    .hasMessageContaining("blank");
        }
    }

    @Test
    void aBlankVariableThroughTheProdFileIsRejectedNamingItsVariable() throws IOException {
        for (String[] keyAndVariable : PLATFORM_ENDPOINTS) {
            Map<String, Object> variables = new HashMap<>(Map.of("KAFKA_BOOTSTRAP", "bus:9092",
                    "EUREKA_URL", "http://eureka:8761/eureka/", "GATEWAY_URL", "http://gw:8080",
                    "JWKS_URL", "http://gw:8080/jwks.json"));
            variables.put(keyAndVariable[1], "");
            MockEnvironment environment = prodFileEnvironment();
            environment.getPropertySources().addFirst(new SystemEnvironmentPropertySource("systemEnvironment", variables));

            assertThatThrownBy(() -> processor.postProcessEnvironment(environment, application))
                    .as(keyAndVariable[1])
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining(keyAndVariable[1]);
        }
    }

    @Test
    void aMissingPlatformEndpointInTheProdFileIsRejectedNamingItsVariable() throws IOException {
        MockEnvironment environment = prodFileEnvironment();

        assertThatThrownBy(() -> processor.postProcessEnvironment(environment, application))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("KAFKA_BOOTSTRAP");
    }

    @Test
    void theGuardRunsAfterTheConfigurationFilesAreLoaded() {
        assertThat(processor.getOrder()).isEqualTo(Ordered.LOWEST_PRECEDENCE);
    }

    @Test
    void theGuardIsRegisteredInSpringFactories() throws IOException {
        // Several jars ship a spring.factories: look for the one of this module, not for the merged view.
        List<String> registrations = new ArrayList<>();
        for (URL url : Collections.list(getClass().getClassLoader().getResources("META-INF/spring.factories"))) {
            registrations.add(PropertiesLoaderUtils.loadProperties(new UrlResource(url))
                    .getProperty(EnvironmentPostProcessor.class.getName(), ""));
        }

        assertThat(registrations).anyMatch(value -> value.contains(ProdProfileGuardEnvironmentPostProcessor.class.getName()));
    }

    @Test
    void startingTheApplicationInProdWithTheFakeTutorFailsBeforeTheContextIsCreated() {
        SpringApplicationBuilder builder = new SpringApplicationBuilder(EmptyConfiguration.class)
                .web(WebApplicationType.NONE);

        assertThatThrownBy(() -> builder.run("--spring.profiles.active=prod", "--app.tutor.client=fake",
                "--KAFKA_BOOTSTRAP=bus:9092", "--EUREKA_URL=http://eureka:8761/eureka/",
                "--GATEWAY_URL=http://gw:8080", "--JWKS_URL=http://gw:8080/jwks.json"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("app.tutor.client");
    }

    @Configuration(proxyBeanMethods = false)
    static class EmptyConfiguration {
    }

    private static MockEnvironment prodReady() {
        MockEnvironment environment = withPlatformEndpoints(new MockEnvironment())
                .withProperty("app.tutor.client", "http");
        environment.setActiveProfiles("prod");
        return environment;
    }

    private static MockEnvironment withPlatformEndpoints(MockEnvironment environment) {
        return environment
                .withProperty("spring.kafka.bootstrap-servers", "bus:9092")
                .withProperty("eureka.client.service-url.defaultZone", "http://eureka:8761/eureka/")
                .withProperty("app.gateway-url", "http://gw:8080")
                .withProperty("app.jwks-url", "http://gw:8080/.well-known/jwks.json");
    }

    /**
     * Environment holding only application-prod.properties and the prod profile: no system
     * properties or environment variables, so the result never depends on the machine.
     */
    private static MockEnvironment prodFileEnvironment() throws IOException {
        MockEnvironment environment = new MockEnvironment();
        environment.setActiveProfiles("prod");
        environment.getPropertySources().addLast(
                new ResourcePropertySource(new ClassPathResource("application-prod.properties")));
        return environment;
    }
}
