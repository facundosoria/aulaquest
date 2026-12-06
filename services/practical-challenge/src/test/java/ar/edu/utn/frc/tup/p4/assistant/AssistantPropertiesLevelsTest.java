package ar.edu.utn.frc.tup.p4.assistant;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.AiPolicy;
import ar.edu.utn.frc.tup.p4.assistant.infrastructure.AssistantProperties;
import ar.edu.utn.frc.tup.p4.assistant.infrastructure.AssistantProperties.TurnCaps;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.PropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The shipped application.yml gives ASSISTED and AGENT their own caps; a shared variable still wins over them. A turn
 * has no step cap: the old step variables are ignored.
 */
class AssistantPropertiesLevelsTest {

    private static AssistantProperties shipped(Map<String, Object> environmentVariables) throws IOException {
        StandardEnvironment environment = new StandardEnvironment();
        environment.getPropertySources().remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME);
        environment.getPropertySources().remove(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME);
        List<PropertySource<?>> yaml = new YamlPropertySourceLoader()
                .load("application", new ClassPathResource("application.yml"));
        yaml.forEach(environment.getPropertySources()::addLast);
        environment.getPropertySources().addFirst(new MapPropertySource("env", environmentVariables));
        return Binder.get(environment).bind("app.assistant", AssistantProperties.class).get();
    }

    @Test
    void eachLevelHasItsOwnDefaultsAndSocraticKeepsTheSharedOnes() throws IOException {
        AssistantProperties properties = shipped(Map.of());

        assertThat(properties.turnCaps(AiPolicy.ASSISTED)).isEqualTo(new TurnCaps(80000, Duration.ofMinutes(5)));
        assertThat(properties.turnCaps(AiPolicy.AGENT)).isEqualTo(new TurnCaps(200000, Duration.ofMinutes(10)));
        assertThat(properties.turnCaps(AiPolicy.SOCRATIC_TUTOR))
                .isEqualTo(new TurnCaps(60000, Duration.ofMinutes(5)));
        assertThat(properties.maxRequestBytes(AiPolicy.ASSISTED)).isEqualTo(524288);
        assertThat(properties.maxRequestBytes(AiPolicy.AGENT)).isEqualTo(1048576);
        assertThat(properties.maxRequestBytes(AiPolicy.SOCRATIC_TUTOR)).isEqualTo(524288);
        assertThat(properties.largestRequestBytes()).isEqualTo(1048576);
    }

    @Test
    void anExplicitSharedVariableWinsOverTheLevelDefaults() throws IOException {
        AssistantProperties properties = shipped(Map.of("ASSISTANT_MAX_TOKENS_PER_TURN", "90000",
                "ASSISTANT_MAX_REQUEST_BYTES", "300000"));

        assertThat(properties.turnCaps(AiPolicy.ASSISTED).maxTokens()).isEqualTo(90000);
        assertThat(properties.turnCaps(AiPolicy.AGENT).maxTokens()).isEqualTo(90000);
        assertThat(properties.turnCaps(AiPolicy.AGENT).maxDuration()).isEqualTo(Duration.ofMinutes(10));
        assertThat(properties.maxRequestBytes(AiPolicy.AGENT)).isEqualTo(300000);
    }

    @Test
    void aLevelVariableWinsOverTheSharedOneAndTouchesOnlyItsLevel() throws IOException {
        AssistantProperties properties = shipped(Map.of("ASSISTANT_MAX_TOKENS_PER_TURN", "90000",
                "ASSISTANT_AGENT_MAX_TOKENS_PER_TURN", "300000", "ASSISTANT_ASSISTED_MAX_TURN_DURATION", "2m"));

        assertThat(properties.turnCaps(AiPolicy.AGENT).maxTokens()).isEqualTo(300000);
        assertThat(properties.turnCaps(AiPolicy.ASSISTED).maxTokens()).isEqualTo(90000);
        assertThat(properties.turnCaps(AiPolicy.ASSISTED).maxDuration()).isEqualTo(Duration.ofMinutes(2));
        assertThat(properties.turnCaps(AiPolicy.AGENT).maxDuration()).isEqualTo(Duration.ofMinutes(10));
    }

    @Test
    void theOldStepVariablesAreIgnoredAndChangeNoCap() throws IOException {
        AssistantProperties properties = shipped(Map.of("ASSISTANT_MAX_STEPS_PER_TURN", "1",
                "ASSISTANT_ASSISTED_MAX_STEPS_PER_TURN", "1", "ASSISTANT_AGENT_MAX_STEPS_PER_TURN", "1"));

        assertThat(properties.turnCaps(AiPolicy.ASSISTED)).isEqualTo(new TurnCaps(80000, Duration.ofMinutes(5)));
        assertThat(properties.turnCaps(AiPolicy.AGENT)).isEqualTo(new TurnCaps(200000, Duration.ofMinutes(10)));
    }

    @Test
    void levelsThatSetNothingUseTheSharedValuesAndANonPositiveLevelValueIsRefused() {
        AssistantProperties shared = AssistantKit.properties(false, false, 4096, 7);

        assertThat(shared.turnCaps(AiPolicy.ASSISTED)).isEqualTo(new TurnCaps(7, Duration.ofMinutes(5)));
        assertThat(shared.turnCaps(AiPolicy.AGENT)).isEqualTo(new TurnCaps(7, Duration.ofMinutes(5)));
        assertThat(shared.maxRequestBytes(AiPolicy.AGENT)).isEqualTo(4096);
        assertThat(shared.largestRequestBytes()).isEqualTo(4096);
        assertThatThrownBy(() -> new AssistantProperties.Level(0L, null, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new AssistantProperties.Level(null, Duration.ZERO, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new AssistantProperties.Level(null, null, -1))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
