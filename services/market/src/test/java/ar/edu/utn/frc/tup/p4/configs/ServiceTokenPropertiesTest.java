package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.authz.AuthzProperties;
import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.exceptions.ServiceTokenUnavailableException;
import ar.edu.utn.frc.tup.p4.support.TokenStubs;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.context.ConfigurationPropertiesAutoConfiguration;
import org.springframework.boot.autoconfigure.context.PropertyPlaceholderAutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.PropertiesPropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.mock.http.client.MockClientHttpResponse;

import java.io.IOException;
import java.io.Reader;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Binding tests for {@link ServiceTokenProperties} (US-5202 T02, design AD8 and AD12): in-code defaults,
 * validation and the mapping of the destinations and of {@code app.client-id} / {@code app.client-secret} in the
 * main {@code application.properties}. It also checks the wiring of {@link ServiceTokenConfig} (design AD9): the
 * named Cursos and Accounting interceptor beans (US-5193 T09, design AD1 and AD2) on top of the shared provider of
 * the authz starter, which starts without credentials and fails only when a token is needed.
 */
class ServiceTokenPropertiesTest {

    private static final String PREFIX = "market.service-token.";
    private static final String SECRET = "s3cr3t-value-for-the-test";
    private static final Path MAIN_PROPERTIES = Path.of("src/main/resources/application.properties");
    private static final byte[] NO_BODY = new byte[0];
    private static final int OK = 200;

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(
                    PropertyPlaceholderAutoConfiguration.class,
                    ConfigurationPropertiesAutoConfiguration.class))
            .withInitializer(context -> removeSystemSources(context.getEnvironment()))
            .withUserConfiguration(ServiceTokenProperties.class);

    /** Registers the properties bean of the authz starter, as its auto-configuration does. */
    @Configuration
    @EnableConfigurationProperties(AuthzProperties.class)
    static class AuthzPropertiesConfig {
    }

    /**
     * Drops the real OS environment and JVM system properties so that an exported {@code APP_CLIENT_ID} or
     * {@code MARKET_COURSE_AUDIENCE} cannot change the outcome of a test.
     */
    private static void removeSystemSources(ConfigurableEnvironment environment) {
        environment.getPropertySources().remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME);
        environment.getPropertySources().remove(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME);
    }

    /**
     * The test classpath shadows the main file with {@code src/test/resources/application.properties}, so the main
     * file is read from disk and added as a property source, like the production environment would.
     */
    private ApplicationContextRunner runnerWithMainFile() throws IOException {
        Properties main = new Properties();
        try (Reader reader = Files.newBufferedReader(MAIN_PROPERTIES)) {
            main.load(reader);
        }
        return runner.withInitializer(context -> context.getEnvironment().getPropertySources()
                .addLast(new PropertiesPropertySource("main-application-properties", main)));
    }

    @Test
    @DisplayName("Defaults: course-service, course.enrollment.read, accounting-service, accounting.account.read")
    void defaultsApply() {
        runner.run(context -> {
            assertThat(context).hasNotFailed();
            ServiceTokenProperties properties = context.getBean(ServiceTokenProperties.class);
            assertThat(properties.getCourseAudience()).isEqualTo("course-service");
            assertThat(properties.getCourseScope()).isEqualTo("course.enrollment.read");
            assertThat(properties.getAccountingAudience()).isEqualTo("accounting-service");
            assertThat(properties.getAccountingScope()).isEqualTo("accounting.account.read");
        });
    }

    @Test
    @DisplayName("Overrides bind: every destination can be set under market.service-token")
    void overridesBind() {
        runner.withPropertyValues(
                        PREFIX + "course-audience=other-audience",
                        PREFIX + "course-scope=other.scope",
                        PREFIX + "accounting-audience=other-accounting",
                        PREFIX + "accounting-scope=other.accounting.scope")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    ServiceTokenProperties properties = context.getBean(ServiceTokenProperties.class);
                    assertThat(properties.getCourseAudience()).isEqualTo("other-audience");
                    assertThat(properties.getCourseScope()).isEqualTo("other.scope");
                    assertThat(properties.getAccountingAudience()).isEqualTo("other-accounting");
                    assertThat(properties.getAccountingScope()).isEqualTo("other.accounting.scope");
                });
    }

    @ParameterizedTest(name = "{0} fails the binding")
    @CsvSource(delimiter = '|', value = {
        PREFIX + "course-audience=|courseAudience",
        PREFIX + "course-scope=|courseScope",
        PREFIX + "accounting-audience=|accountingAudience",
        PREFIX + "accounting-scope=|accountingScope"})
    @DisplayName("Invalid values stop the context and name the offending property")
    void invalidValuesFailTheBinding(String property, String field) {
        runner.withPropertyValues(property).run(context -> {
            assertThat(context).hasFailed();
            assertThat(context.getStartupFailure()).hasStackTraceContaining(field);
        });
    }

    @Test
    @DisplayName("toString prints the destinations")
    void toStringPrintsTheDestinations() {
        runner.run(context -> assertThat(context.getBean(ServiceTokenProperties.class).toString())
                .contains("courseAudience=course-service"));
    }

    @Test
    @DisplayName("Main application.properties: no env vars give the market-service client, a blank secret and the "
            + "Gateway token URL")
    void mainFileDefaults() throws IOException {
        runnerWithMainFile().run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context.getEnvironment().getProperty("authz.service-token.client-id"))
                    .isEqualTo("market-service");
            assertThat(context.getEnvironment().getProperty("authz.service-token.client-secret")).isNullOrEmpty();
            assertThat(context.getEnvironment().getProperty("authz.service-token.url"))
                    .isEqualTo("http://api-gateway:8080/api/users/public/auth/token");
            ServiceTokenProperties properties = context.getBean(ServiceTokenProperties.class);
            assertThat(properties.getCourseAudience()).isEqualTo("course-service");
            assertThat(properties.getCourseScope()).isEqualTo("course.enrollment.read");
            assertThat(properties.getAccountingAudience()).isEqualTo("accounting-service");
            assertThat(properties.getAccountingScope()).isEqualTo("accounting.account.read");
        });
    }

    @Test
    @DisplayName("Main application.properties: APP_CLIENT_*, GATEWAY_URL and MARKET_* env vars reach the properties")
    void mainFileMapsEnvironmentVariables() throws IOException {
        runnerWithMainFile().withPropertyValues(
                        "APP_CLIENT_ID=env-client",
                        "APP_CLIENT_SECRET=" + SECRET,
                        "GATEWAY_URL=http://gateway.test",
                        "MARKET_COURSE_AUDIENCE=env-audience",
                        "MARKET_COURSE_SCOPE=env.scope",
                        "MARKET_ACCOUNTING_AUDIENCE=env-accounting-audience",
                        "MARKET_ACCOUNTING_SCOPE=env.accounting.scope")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context.getEnvironment().getProperty("authz.service-token.client-id"))
                            .isEqualTo("env-client");
                    assertThat(context.getEnvironment().getProperty("authz.service-token.client-secret"))
                            .isEqualTo(SECRET);
                    assertThat(context.getEnvironment().getProperty("authz.service-token.url"))
                            .isEqualTo("http://gateway.test/api/users/public/auth/token");
                    ServiceTokenProperties properties = context.getBean(ServiceTokenProperties.class);
                    assertThat(properties.getCourseAudience()).isEqualTo("env-audience");
                    assertThat(properties.getCourseScope()).isEqualTo("env.scope");
                    assertThat(properties.getAccountingAudience()).isEqualTo("env-accounting-audience");
                    assertThat(properties.getAccountingScope()).isEqualTo("env.accounting.scope");
                });
    }

    /**
     * The real wiring of the token beans, as the application declares it: starter properties, clock, metrics, the
     * shared provider and the interceptor configuration.
     */
    private ApplicationContextRunner tokenBeansRunner() {
        return runner.withUserConfiguration(AuthzPropertiesConfig.class, ServiceTokenConfig.class)
                .withBean(Clock.class, Clock::systemUTC)
                .withBean(MeterRegistry.class, SimpleMeterRegistry::new);
    }

    private static MockClientHttpRequest aRequest() {
        return new MockClientHttpRequest(HttpMethod.GET, URI.create("http://gateway/api/course/ping"));
    }

    @ParameterizedTest(name = "url [{0}], client id [{1}], secret [{2}] start the context; first use fails")
    @CsvSource(delimiter = '|', value = {
        "''|market-service|a-secret",
        "http://gateway/token|''|a-secret",
        "http://gateway/token|market-service|''",
        "''|''|''"})
    @DisplayName("A blank token URL, client id or secret starts the full context; both interceptors then fail "
            + "with a fixed message")
    void blankCredentialsStartTheContextAndFailOnFirstUse(String url, String clientId, String secret) {
        tokenBeansRunner().withPropertyValues("authz.service-token.url=" + url,
                        "authz.service-token.client-id=" + clientId, "authz.service-token.client-secret=" + secret)
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    for (String beanName : List.of(ServiceTokenConfig.COURSE_TOKEN_INTERCEPTOR,
                            ServiceTokenConfig.ACCOUNTING_TOKEN_INTERCEPTOR)) {
                        assertThat(context).hasBean(beanName);
                        ClientHttpRequestInterceptor interceptor =
                                context.getBean(beanName, ClientHttpRequestInterceptor.class);
                        MockClientHttpRequest request = aRequest();

                        assertThatThrownBy(() -> interceptor.intercept(request, NO_BODY, (sent, body) -> {
                            throw new AssertionError("the request must not reach the peer without a token");
                        })).isInstanceOf(ServiceTokenUnavailableException.class)
                                .hasMessage("Service token unavailable");
                        assertThat(request.getHeaders().containsHeader(HttpHeaders.AUTHORIZATION)).isFalse();
                    }
                });
    }

    @Test
    @DisplayName("Without overrides the Cursos interceptor asks for the default audience and scope")
    void courseInterceptorUsesTheDefaultAudienceAndScope() {
        assertInterceptorAsksFor(ServiceTokenConfig.COURSE_TOKEN_INTERCEPTOR,
                ServiceTokenProperties.DEFAULT_COURSE_AUDIENCE, ServiceTokenProperties.DEFAULT_COURSE_SCOPE);
    }

    @Test
    @DisplayName("With overrides the Cursos interceptor asks for the configured audience and scope")
    void courseInterceptorUsesTheConfiguredAudienceAndScope() {
        assertInterceptorAsksFor(ServiceTokenConfig.COURSE_TOKEN_INTERCEPTOR, "other-audience", "other.scope",
                PREFIX + "course-audience=other-audience", PREFIX + "course-scope=other.scope");
    }

    @Test
    @DisplayName("Without overrides the Accounting interceptor asks for accounting-service and accounting.account.read")
    void accountingInterceptorUsesTheDefaultAudienceAndScope() {
        assertInterceptorAsksFor(ServiceTokenConfig.ACCOUNTING_TOKEN_INTERCEPTOR,
                ServiceTokenProperties.DEFAULT_ACCOUNTING_AUDIENCE, ServiceTokenProperties.DEFAULT_ACCOUNTING_SCOPE);
    }

    @Test
    @DisplayName("With overrides the Accounting interceptor asks for the configured audience and scope, "
            + "and the Cursos one keeps its own")
    void accountingInterceptorUsesTheConfiguredAudienceAndScope() {
        String[] overrides = {PREFIX + "accounting-audience=other-accounting",
            PREFIX + "accounting-scope=other.accounting.scope"};
        assertInterceptorAsksFor(ServiceTokenConfig.ACCOUNTING_TOKEN_INTERCEPTOR,
                "other-accounting", "other.accounting.scope", overrides);
        assertInterceptorAsksFor(ServiceTokenConfig.COURSE_TOKEN_INTERCEPTOR,
                ServiceTokenProperties.DEFAULT_COURSE_AUDIENCE, ServiceTokenProperties.DEFAULT_COURSE_SCOPE, overrides);
    }

    /**
     * Wires the real configuration on top of a stub provider and checks which destination the named interceptor
     * bean asks it for.
     */
    private void assertInterceptorAsksFor(String beanName, String audience, String scope, String... properties) {
        ServiceTokenProvider provider = mock(ServiceTokenProvider.class);
        when(TokenStubs.token(provider, audience, scope)).thenReturn("t1");
        runner.withAllowBeanDefinitionOverriding(true)
                .withUserConfiguration(ServiceTokenConfig.class, AuthzPropertiesConfig.class)
                .withBean("serviceTokenProvider", ServiceTokenProvider.class, () -> provider)
                .withBean(Clock.class, Clock::systemUTC)
                .withBean(MeterRegistry.class, SimpleMeterRegistry::new)
                .withPropertyValues(properties)
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    ClientHttpRequestInterceptor interceptor =
                            context.getBean(beanName, ClientHttpRequestInterceptor.class);
                    MockClientHttpRequest request = aRequest();

                    interceptor.intercept(request, NO_BODY,
                            (sent, body) -> new MockClientHttpResponse(NO_BODY, OK));

                    assertThat(request.getHeaders().getFirst(HttpHeaders.AUTHORIZATION)).isEqualTo("Bearer t1");
                    verify(provider).token(org.mockito.ArgumentMatchers.eq(audience),
                            org.mockito.ArgumentMatchers.eq(List.of(scope)), org.mockito.ArgumentMatchers.isNull(),
                            org.mockito.ArgumentMatchers.isNull());
                });
    }
}
