package ar.edu.utn.frc.tup.p4.attempts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.attempts.service.RewardSnapshotCapture;
import ar.edu.utn.frc.tup.p4.attempts.service.RewardSnapshotReader;
import ar.edu.utn.frc.tup.p4.attempts.service.XpPenaltyPolicyResolver;
import ar.edu.utn.frc.tup.p4.shared.domain.model.AttemptRewardParametersSnapshot;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.CourseParameters;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.CourseParametersProvider;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/** Confirms new attempt snapshots freeze the cohort-effective Courses values. */
@ExtendWith(MockitoExtension.class)
class RewardSnapshotCaptureTest {
    private static final UUID COURSE = UUID.fromString("33333333-3333-3333-3333-333333333333");
    private static final UUID ORGANIZATION = TestOrganizations.TEST_ORGANIZATION;

    @Mock
    CourseParametersProvider parameters;

    @Test
    void capturesCohortEffectiveValuesOnceWithoutReadingTheGlobalCatalog() throws Exception {
        CourseParameters current = new CourseParameters(
                Map.of("easy", 100, "medium", 250, "hard", 500),
                Map.of("low", 10, "medium", 20, "high", 30),
                15,
                20,
                3,
                Map.of("mandatory", 100, "optional", 50),
                Map.of("PAR-01", 2, "PAR-02", 3, "PAR-03", 4,
                        "PAR-04", 5, "PAR-05", 6, "PAR-13", 7),
                11L, null, null);
        when(parameters.forCourse(COURSE, ORGANIZATION)).thenReturn(current);

        ObjectMapper mapper = new ObjectMapper();
        RewardSnapshotCapture.CapturedParameters captured =
                new RewardSnapshotCapture(parameters, mapper,
                        new XpPenaltyPolicyResolver(new SimpleMeterRegistry())).capture(COURSE, ORGANIZATION);
        AttemptRewardParametersSnapshot snapshot =
                new RewardSnapshotReader(mapper).decode(captured.serialized());

        assertThat(snapshot.xpByDifficulty()).containsEntry("medium", 250);
        assertThat(snapshot.personalizedXpByComplexity()).containsEntry("high", 30);
        assertThat(snapshot.qualityVariationPercent()).isEqualTo(15);
        assertThat(snapshot.aiBonusPenaltyPercent()).isEqualTo(20);
        assertThat(snapshot.versions()).containsEntry("PAR-13", 7);
        assertThat(snapshot.coinsFor(true)).isEqualTo(100);
        assertThat(snapshot.coinsFor(false)).isEqualTo(50);
        assertThat(snapshot.maxRetries()).isEqualTo(3);
        assertThat(snapshot.configurationRevision()).isEqualTo(11L);
        assertThat(captured.maxRetries()).isEqualTo(3);
        assertThat(snapshot.xpPenalty().enabled()).isFalse();
        verify(parameters).forCourse(COURSE, ORGANIZATION);
        verify(parameters, never()).current();
    }

    @Test
    void rejectsMissingCourseParametersAndSerializationFailureAndInvalidCapturedParameters() throws Exception {
        XpPenaltyPolicyResolver resolver = new XpPenaltyPolicyResolver(new SimpleMeterRegistry());
        when(parameters.forCourse(COURSE, ORGANIZATION)).thenReturn(null);

        assertThatThrownBy(() -> new RewardSnapshotCapture(parameters, new ObjectMapper(), resolver)
                .capture(COURSE, ORGANIZATION))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Courses returned no parameters");

        CourseParameters current = new CourseParameters(
                Map.of("easy", 100, "medium", 250, "hard", 500),
                Map.of("low", 10, "medium", 20, "high", 30), 15, 20, 3,
                Map.of("mandatory", 100, "optional", 50),
                Map.of("PAR-01", 2, "PAR-02", 3, "PAR-03", 4, "PAR-04", 5, "PAR-05", 6, "PAR-13", 1),
                1L, null, null);
        when(parameters.forCourse(COURSE, ORGANIZATION)).thenReturn(current);
        ObjectMapper failingMapper = mock(ObjectMapper.class);
        when(failingMapper.writeValueAsString(any()))
                .thenThrow(new JsonProcessingException("boom") { });

        assertThatThrownBy(() -> new RewardSnapshotCapture(parameters, failingMapper, resolver)
                .capture(COURSE, ORGANIZATION))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Attempt reward parameters could not be serialized");

        assertThatThrownBy(() -> new RewardSnapshotCapture.CapturedParameters("  ", 3))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("serialized snapshot is required");

        assertThatThrownBy(() -> new RewardSnapshotCapture.CapturedParameters("{}", 0))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("maxRetries must be positive");
    }
}
