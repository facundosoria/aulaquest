package ar.edu.utn.frc.tup.p4.community.shared.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ar.edu.utn.frc.tup.p4.Application;
import java.io.IOException;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.support.ResourcePropertySource;
import org.springframework.mock.env.MockEnvironment;

class ProdEnvironmentGuardTest {

    private static final List<String> REQUIRED = List.of(
            "DB_URL", "DB_USER", "DB_PASSWORD", "APP_CLIENT_SECRET", "GATEWAY_URL", "JWKS_URL",
            "KAFKA_SERVERS", "S3_ENDPOINT", "S3_PUBLIC_ENDPOINT", "S3_ACCESS_KEY", "S3_SECRET_KEY");

    @Test
    void prodWithEveryVariableBlankNamesThemAll() {
        final MockEnvironment env = new MockEnvironment();
        env.setActiveProfiles("prod");

        assertThatThrownBy(() -> ProdEnvironmentGuard.verify(env))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContainingAll(REQUIRED.toArray(String[]::new));
    }

    @Test
    void prodNamesOnlyTheBlankVariable() {
        final MockEnvironment env = completeEnvironment();
        env.setActiveProfiles("prod");
        env.setProperty("app.storage.s3.access-key", "   ");

        assertThatThrownBy(() -> ProdEnvironmentGuard.verify(env))
                .hasMessageContaining("S3_ACCESS_KEY")
                .hasMessageNotContaining("S3_SECRET_KEY");
    }

    @Test
    void prodWithEveryVariableSetStarts() {
        final MockEnvironment env = completeEnvironment();
        env.setActiveProfiles("prod");

        assertThatCode(() -> ProdEnvironmentGuard.verify(env)).doesNotThrowAnyException();
    }

    @Test
    void devIgnoresBlankVariables() {
        final MockEnvironment env = new MockEnvironment();
        env.setActiveProfiles("dev");

        assertThatCode(() -> ProdEnvironmentGuard.verify(env)).doesNotThrowAnyException();
    }

    @Test
    void prodPropertiesHaveNoDefaultForAnyRequiredVariable() throws IOException {
        assertThat(ProdEnvironmentGuard.missingVariables(profileEnvironment("prod")))
                .containsExactlyInAnyOrderElementsOf(REQUIRED);
    }

    @Test
    void devPropertiesCoverEveryVariableProdRequires() throws IOException {
        assertThat(ProdEnvironmentGuard.missingVariables(profileEnvironment("dev"))).isEmpty();
    }

    @Test
    void devAndProdWaitTheSameForAPoolConnection() throws IOException {
        final String dev = profileEnvironment("dev").getProperty("spring.datasource.hikari.connection-timeout");
        final String prod = profileEnvironment("prod").getProperty("spring.datasource.hikari.connection-timeout");

        assertThat(prod).isEqualTo("5000");
        assertThat(dev).isEqualTo(prod);
    }

    @Test
    void prodPropertiesDisableSwagger() throws IOException {
        final StandardEnvironment env = profileEnvironment("prod");

        assertThat(env.getProperty("springdoc.api-docs.enabled")).isEqualTo("false");
        assertThat(env.getProperty("springdoc.swagger-ui.enabled")).isEqualTo("false");
    }

    @Test
    void prodStartupWithoutItsVariablesFailsNamingThem() {
        final SpringApplication app = new SpringApplication(Application.class);
        final String[] args = REQUIRED.stream().map(name -> "--" + name + "=").toArray(String[]::new);
        final String[] withProfile = new String[args.length + 1];
        withProfile[0] = "--spring.profiles.active=prod";
        System.arraycopy(args, 0, withProfile, 1, args.length);

        assertThatThrownBy(() -> app.run(withProfile))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContainingAll(REQUIRED.toArray(String[]::new));
    }

    /** Environment with every infrastructure property set, as the platform compose would. */
    private static MockEnvironment completeEnvironment() {
        return new MockEnvironment()
                .withProperty("spring.datasource.url", "jdbc:postgresql://db:5432/community")
                .withProperty("spring.datasource.username", "community")
                .withProperty("spring.datasource.password", "secret")
                .withProperty("app.client-secret", "secret")
                .withProperty("app.gateway-url", "http://api-gateway:8080")
                .withProperty("app.jwks-url", "http://api-gateway:8080/.well-known/jwks.json")
                .withProperty("spring.kafka.bootstrap-servers", "event-bus:29092")
                .withProperty("app.storage.s3.endpoint", "http://garage:3900")
                .withProperty("app.storage.s3.public-endpoint", "http://garage:3900")
                .withProperty("app.storage.s3.access-key", "key")
                .withProperty("app.storage.s3.secret-key", "secret");
    }

    /** Base properties plus the given profile file, the profile file taking precedence. */
    private static StandardEnvironment profileEnvironment(final String profile) throws IOException {
        final StandardEnvironment env = new StandardEnvironment();
        env.getPropertySources().remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME);
        env.getPropertySources().remove(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME);
        env.getPropertySources().addLast(
                new ResourcePropertySource("classpath:application-" + profile + ".properties"));
        env.getPropertySources().addLast(new ResourcePropertySource("classpath:application.properties"));
        return env;
    }
}
