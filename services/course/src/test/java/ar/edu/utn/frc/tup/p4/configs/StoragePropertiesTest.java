package ar.edu.utn.frc.tup.p4.configs;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

/** Covers the binding of {@code app.storage.*}: valid, blank and keyless. */
class StoragePropertiesTest {

    /** Minimal context that only binds the properties. */
    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(Binding.class)
            .withPropertyValues(
                    "app.storage.endpoint=http://garage:3900",
                    "app.storage.public-endpoint=https://s3.example.com",
                    "app.storage.region=garage",
                    "app.storage.bucket=course-files");

    @Test
    void bindsTheValuesAndReportsConfiguredWhenBothKeysArePresent() {
        runner.withPropertyValues("app.storage.access-key=ak", "app.storage.secret-key=sk")
                .run(context -> {
                    StorageProperties props = context.getBean(StorageProperties.class);
                    assertThat(props.endpoint()).isEqualTo("http://garage:3900");
                    assertThat(props.publicEndpoint()).isEqualTo("https://s3.example.com");
                    assertThat(props.bucket()).isEqualTo("course-files");
                    assertThat(props.configured()).isTrue();
                });
    }

    @Test
    void startsWithoutKeysButReportsNotConfigured() {
        runner.run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context.getBean(StorageProperties.class).configured()).isFalse();
        });
    }

    @Test
    void doesNotCountOnlyOneKeyAsConfigured() {
        runner.withPropertyValues("app.storage.access-key=ak").run(context ->
                assertThat(context.getBean(StorageProperties.class).configured()).isFalse());
    }

    @Test
    void failsTheStartupNamingTheBlankProperty() {
        runner.withPropertyValues("app.storage.bucket= ").run(context -> {
            assertThat(context).hasFailed();
            assertThat(context.getStartupFailure()).rootCause()
                    .hasMessageContaining("app.storage.bucket");
        });
    }

    /** Registers the properties bean without booting the rest of the app. */
    @EnableConfigurationProperties(StorageProperties.class)
    static class Binding {
    }
}
