package ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

import java.time.Duration;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** The settings, bound as the application binds them: with no configuration every process signal is off. */
class ProcessSignalPropertiesTest {

    private static final String PREFIX = "app.assessment.evidence.process";

    @Test
    void withNoConfigurationEveryProcessSignalIsOff() {
        ProcessSignalProperties bound = new Binder(new MapConfigurationPropertySource(Map.of()))
                .bindOrCreate(PREFIX, ProcessSignalProperties.class);

        assertThat(bound.linear().enabled()).isFalse();
        assertThat(bound.firstRun().enabled()).isFalse();
        assertThat(bound.returnBurst().enabled()).isFalse();
        assertThat(bound.linear().minAddedChars()).isEqualTo(2000);
        assertThat(bound.returnBurst().minAbsence()).isEqualTo(Duration.ofMinutes(10));
    }

    @Test
    void eachSignalIsTurnedOnByItsOwnProperty() {
        ProcessSignalProperties bound = new Binder(new MapConfigurationPropertySource(Map.of(
                PREFIX + ".first-run.enabled", "true", PREFIX + ".return-burst.min-chars", "300")))
                .bindOrCreate(PREFIX, ProcessSignalProperties.class);

        assertThat(bound.firstRun().enabled()).isTrue();
        assertThat(bound.linear().enabled()).isFalse();
        assertThat(bound.returnBurst().enabled()).isFalse();
        assertThat(bound.returnBurst().minChars()).isEqualTo(300);
    }
}
