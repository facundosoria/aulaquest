package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DesktopRequirementsPropertiesTest {

    private static DesktopRequirementsProperties defaults() {
        return new DesktopRequirementsProperties(8, 4, 2, 16, 15, 4, "24.0", 19044);
    }

    @Test
    void carriesTheConfiguredMinimumsAndRecommendedValues() {
        DesktopRequirementsProperties requirements = defaults();

        assertThat(requirements.minRamGb()).isEqualTo(8);
        assertThat(requirements.minDiskGb()).isEqualTo(4);
        assertThat(requirements.minCpuCores()).isEqualTo(2);
        assertThat(requirements.recommendedRamGb()).isEqualTo(16);
        assertThat(requirements.recommendedDiskGb()).isEqualTo(15);
        assertThat(requirements.recommendedCpuCores()).isEqualTo(4);
        assertThat(requirements.minWindowsBuild()).isEqualTo(19044);
    }

    @Test
    void splitsTheDockerVersionIntoItsParts() {
        assertThat(defaults().dockerMajor()).isEqualTo(24);
        assertThat(defaults().dockerMinor()).isZero();
        assertThat(new DesktopRequirementsProperties(8, 4, 2, 16, 15, 4, "27.3", 19044).dockerMinor())
                .isEqualTo(3);
    }

    @Test
    void trimsTheDockerVersion() {
        assertThat(new DesktopRequirementsProperties(8, 4, 2, 16, 15, 4, " 25.1 ", 19044).dockerMajor())
                .isEqualTo(25);
    }

    @Test
    void refusesANonPositiveMinimum() {
        assertThatThrownBy(() -> new DesktopRequirementsProperties(0, 4, 2, 16, 15, 4, "24.0", 19044))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("minimums must be at least 1");
        assertThatThrownBy(() -> new DesktopRequirementsProperties(8, 0, 2, 16, 15, 4, "24.0", 19044))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new DesktopRequirementsProperties(8, 4, 0, 16, 15, 4, "24.0", 19044))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void refusesARecommendedValueBelowItsMinimum() {
        assertThatThrownBy(() -> new DesktopRequirementsProperties(8, 4, 2, 7, 15, 4, "24.0", 19044))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("recommended values must be at least the minimums");
        assertThatThrownBy(() -> new DesktopRequirementsProperties(8, 4, 2, 16, 3, 4, "24.0", 19044))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new DesktopRequirementsProperties(8, 4, 2, 16, 15, 1, "24.0", 19044))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void refusesADockerVersionThatIsNotMajorDotMinor() {
        for (String version : new String[] {"", "24", "24.0.1", "24.", ".0", "abc", "24,0", "24.0; id"}) {
            assertThatThrownBy(() -> new DesktopRequirementsProperties(8, 4, 2, 16, 15, 4, version, 19044))
                    .as(version)
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("min-docker-version");
        }
    }

    @Test
    void refusesAWindowsBuildOutsideFiveDigits() {
        assertThatThrownBy(() -> new DesktopRequirementsProperties(8, 4, 2, 16, 15, 4, "24.0", 9999))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("min-windows-build");
        assertThatThrownBy(() -> new DesktopRequirementsProperties(8, 4, 2, 16, 15, 4, "24.0", 100000))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
