package com.utn.socialnotifications.bienestar.port.simulated;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

/** How {@code app.bienestar.simulation.*} binds, and the demo values it starts from. */
class BienestarSimulationPropertiesTest {

    private static final String PREFIX = "app.bienestar.simulation";

    @Test
    void startsFromTheDemoValues() {
        final BienestarSimulationProperties properties = new BienestarSimulationProperties();

        assertThat(properties.isEnabled()).isFalse();
        assertThat(properties.getFallbackCourseId()).isNull();
        assertThat(properties.getChallenges()).isEmpty();
        assertThat(properties.getDefaultMandatoryCompleted()).isEqualTo(6);
        assertThat(properties.getDefaultMandatoryAvailable()).isEqualTo(10);
        assertThat(properties.getDefaultOptionalAvailable()).isEqualTo(3);
        assertThat(properties.getDefaultXpRecent()).isEqualTo(300);
        assertThat(properties.getDefaultPercentile()).isEqualTo(50);
        assertThat(properties.getDefaultXpMedianCourse()).isEqualTo(250);
        assertThat(properties.getDefaultLivesCurrent()).isEqualTo(3);
        assertThat(properties.getDefaultLivesMax()).isEqualTo(3);
        assertThat(properties.isDefaultNeverLostLife()).isTrue();
    }

    @Test
    void bindsEverySettingFromTheConfiguration() {
        final UUID course = UUID.randomUUID();
        final UUID challengeCourse = UUID.randomUUID();
        final Map<String, String> source = Map.ofEntries(
                Map.entry(PREFIX + ".enabled", "true"),
                Map.entry(PREFIX + ".fallback-course-id", course.toString()),
                Map.entry(PREFIX + ".challenges.ch-1.course-id", challengeCourse.toString()),
                Map.entry(PREFIX + ".challenges.ch-1.mandatory", "false"),
                Map.entry(PREFIX + ".challenges.ch-2.course-id", challengeCourse.toString()),
                Map.entry(PREFIX + ".default-mandatory-completed", "1"),
                Map.entry(PREFIX + ".default-mandatory-available", "2"),
                Map.entry(PREFIX + ".default-optional-available", "4"),
                Map.entry(PREFIX + ".default-xp-recent", "5"),
                Map.entry(PREFIX + ".default-percentile", "7"),
                Map.entry(PREFIX + ".default-xp-median-course", "8"),
                Map.entry(PREFIX + ".default-lives-current", "1"),
                Map.entry(PREFIX + ".default-lives-max", "9"),
                Map.entry(PREFIX + ".default-never-lost-life", "false"));

        final BienestarSimulationProperties properties = new Binder(new MapConfigurationPropertySource(source))
                .bind(PREFIX, BienestarSimulationProperties.class).get();

        assertThat(properties.isEnabled()).isTrue();
        assertThat(properties.getFallbackCourseId()).isEqualTo(course);
        assertThat(properties.getChallenges()).containsOnlyKeys("ch-1", "ch-2");
        assertThat(properties.getChallenges().get("ch-1").getCourseId()).isEqualTo(challengeCourse);
        assertThat(properties.getChallenges().get("ch-1").isMandatory()).isFalse();
        assertThat(properties.getChallenges().get("ch-2").isMandatory()).isTrue();
        assertThat(properties.getDefaultMandatoryCompleted()).isEqualTo(1);
        assertThat(properties.getDefaultMandatoryAvailable()).isEqualTo(2);
        assertThat(properties.getDefaultOptionalAvailable()).isEqualTo(4);
        assertThat(properties.getDefaultXpRecent()).isEqualTo(5);
        assertThat(properties.getDefaultPercentile()).isEqualTo(7);
        assertThat(properties.getDefaultXpMedianCourse()).isEqualTo(8);
        assertThat(properties.getDefaultLivesCurrent()).isEqualTo(1);
        assertThat(properties.getDefaultLivesMax()).isEqualTo(9);
        assertThat(properties.isDefaultNeverLostLife()).isFalse();
    }

    @Test
    void aPercentileCanBeLeftUnknown() {
        final BienestarSimulationProperties properties = new BienestarSimulationProperties();

        properties.setDefaultPercentile(null);

        assertThat(properties.getDefaultPercentile()).isNull();
    }
}
