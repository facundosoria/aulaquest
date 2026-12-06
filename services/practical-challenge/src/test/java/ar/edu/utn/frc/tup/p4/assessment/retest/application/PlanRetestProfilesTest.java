package ar.edu.utn.frc.tup.p4.assessment.retest.application;

import ar.edu.utn.frc.tup.p4.assessment.retest.infrastructure.RetestRepository;
import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionType;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainDescriptor;
import ar.edu.utn.frc.tup.p4.engine.toolchain.Toolchain;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * The profile a retest runs an attempt graded by a plan with: the language of the plan and the sandbox of its
 * toolchain, with the single weight the runner needs.
 */
class PlanRetestProfilesTest {

    private final RetestRepository retests = mock(RetestRepository.class);
    private final ToolchainRegistry toolchains = mock(ToolchainRegistry.class);
    private final PlanRetestProfiles profiles = new PlanRetestProfiles(retests, toolchains);
    private final AttemptEntity attempt = AttemptEntity.builder().id("attempt-1").build();

    @Test
    void theProfileCarriesTheLanguageOfThePlanAndTheSandboxOfItsToolchain() {
        Toolchain module = mock(Toolchain.class);
        when(module.descriptor()).thenReturn(new ToolchainDescriptor(Set.of("java"), "Main.java", "java-21",
                "java-image"));
        when(retests.findPlanDocument("attempt-1")).thenReturn(Optional.of(PlanRetestFixtures.json()));
        when(toolchains.find(ProgrammingLanguage.JAVA)).thenReturn(Optional.of(module));

        assertThat(profiles.forPlanAttempt(attempt)).hasValueSatisfying(profile -> {
            assertThat(profile.getLanguage()).isEqualTo(ProgrammingLanguage.JAVA);
            assertThat(profile.getSandboxImageId()).isEqualTo("java-image");
            assertThat(profile.getId()).isEqualTo(PlanRetestProfiles.PROFILE_ID);
            assertThat(profile.weightOf(DimensionType.CORRECTNESS)).isEqualByComparingTo("100");
        });
    }

    @Test
    void anAttemptWithoutAPlanOrALanguageWithoutAToolchainHasNoProfile() {
        when(retests.findPlanDocument("attempt-1")).thenReturn(Optional.empty());
        assertThat(profiles.forPlanAttempt(attempt)).isEmpty();

        when(retests.findPlanDocument("attempt-1")).thenReturn(Optional.of(PlanRetestFixtures.json()));
        when(toolchains.find(ProgrammingLanguage.JAVA)).thenReturn(Optional.empty());
        assertThat(profiles.forPlanAttempt(attempt)).isEmpty();
    }
}
