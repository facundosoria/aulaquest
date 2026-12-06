package ar.edu.utn.frc.tup.p4.sql.engine;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.core.env.SystemEnvironmentPropertySource;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.support.ResourcePropertySource;
import org.springframework.mock.env.MockEnvironment;

import java.io.IOException;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Loads the shipped configuration to check the SQL switch, rather than duplicating its default in mocks. */
class SqlDeploymentConfigurationTest {

    private static final String ENABLED_VARIABLE = "APP_SQL_ENABLED";

    @Test
    void shippedDefaultsTurnTheSqlChallengesOnForTheFunctionalStack() throws IOException {
        assertThat(sqlProperties(Map.of()).enabled()).isTrue();
    }

    @Test
    void shippedDefaultsKeepTheSqlAnswerInGitSoTheDesktopOpensTheExercise() throws IOException {
        assertThat(gitAnswersEnabled(Map.of())).isTrue();
    }

    @Test
    void explicitEnvironmentOptOutAnswersEverySqlAttemptInTheBrowser() throws IOException {
        assertThat(gitAnswersEnabled(Map.of("APP_SQL_GIT_ANSWERS_ENABLED", "false"))).isFalse();
    }

    @Test
    void explicitEnvironmentOptOutTurnsTheSqlChallengesOff() throws IOException {
        assertThat(sqlProperties(Map.of(ENABLED_VARIABLE, "false")).enabled()).isFalse();
    }

    @Test
    void explicitEnvironmentOptInStillTurnsTheSqlChallengesOn() throws IOException {
        assertThat(sqlProperties(Map.of(ENABLED_VARIABLE, "true")).enabled()).isTrue();
    }

    private static SqlProperties sqlProperties(Map<String, Object> variables) throws IOException {
        return Binder.get(environment(variables)).bind("app.sql", SqlProperties.class).get();
    }

    /** Reads the shipped switch of the Git answers, rather than duplicating its default in the test. */
    private static boolean gitAnswersEnabled(Map<String, Object> variables) throws IOException {
        return Boolean.TRUE.equals(
                environment(variables).getProperty("app.sql.git-answers.enabled", Boolean.class));
    }

    private static MockEnvironment environment(Map<String, Object> variables) throws IOException {
        MockEnvironment environment = new MockEnvironment();
        environment.getPropertySources().addLast(new ResourcePropertySource("shippedApplicationProperties",
                new FileSystemResource("src/main/resources/application.properties")));
        environment.getPropertySources().addFirst(
                new SystemEnvironmentPropertySource("deploymentEnvironment", variables));
        return environment;
    }
}
