package ar.edu.utn.frc.tup.p4.challenges;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.challenges.service.ChallengeAuthoringParameters;
import ar.edu.utn.frc.tup.p4.shared.api.challenges.AuthoringParametersResponse;
import ar.edu.utn.frc.tup.p4.shared.error.CourseServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.CourseParameters;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.CourseParametersProvider;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/** The authoring view of the global Courses defaults. */
@ExtendWith(MockitoExtension.class)
class ChallengeAuthoringParametersTest {
    @Mock
    private CourseParametersProvider provider;

    private ChallengeAuthoringParameters authoringParameters;

    @BeforeEach
    void setUp() {
        authoringParameters = new ChallengeAuthoringParameters(provider);
    }

    @Test
    void mapsEveryGlobalDefaultWithoutRenamingItsMeaning() {
        when(provider.current()).thenReturn(CourseParametersFixtures.global(4));

        AuthoringParametersResponse response = authoringParameters.read();

        assertThat(response.maxRetries()).isEqualTo(4);
        assertThat(response.xpByDifficulty()).containsEntry("hard", 500).hasSize(3);
        assertThat(response.xpByComplexity()).containsEntry("high", 30).hasSize(3);
        assertThat(response.qualityVariationPercent()).isEqualTo(15);
        assertThat(response.aiAdjustmentPercent()).isEqualTo(20);
        assertThat(response.versions()).containsEntry("PAR-13", 1).hasSize(6);
    }

    @Test
    void returnsCopiesSoTheCachedGlobalDefaultsCannotBeChangedThroughTheResponse() {
        when(provider.current()).thenReturn(CourseParametersFixtures.global());

        AuthoringParametersResponse response = authoringParameters.read();

        assertThatThrownBy(() -> response.xpByDifficulty().put("easy", 999))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> response.versions().put("PAR-13", 999))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void doesNotInventValuesWhenCoursesIsUnavailable() {
        when(provider.current()).thenThrow(new CourseServiceUnavailableException());

        assertThatThrownBy(authoringParameters::read)
                .isInstanceOf(CourseServiceUnavailableException.class);
    }

    @Test
    void exposesCustomPar01DifficultyKeysFromCoursesDefaults() {
        CourseParameters global = CourseParametersFixtures.global();
        Map<String, Integer> xpWithCustom = new HashMap<>(global.xpByDifficulty());
        xpWithCustom.put("expert", 800);
        CourseParameters customParameters = new CourseParameters(
                xpWithCustom,
                global.personalizedXpByComplexity(),
                global.qualityVariationPercent(),
                global.aiBonusPenaltyPercent(),
                global.maxRetries(),
                global.coinsByRequirement(),
                global.versions(),
                null, null, null);
        when(provider.current()).thenReturn(customParameters);

        AuthoringParametersResponse response = authoringParameters.read();

        assertThat(response.xpByDifficulty())
                .containsEntry("expert", 800)
                .containsEntry("hard", 500)
                .hasSize(4);
    }
}
