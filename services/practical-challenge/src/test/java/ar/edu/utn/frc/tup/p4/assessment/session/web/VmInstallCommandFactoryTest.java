package ar.edu.utn.frc.tup.p4.assessment.session.web;

import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.DesktopAppProperties;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.VmReleaseProperties;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class VmInstallCommandFactoryTest {

    private static final String SHA = "7c73e7304a117d6d3a2419d559f293929866a8c8d5d9d76887e02410aabad8a5";

    private static final String INTEL_SHA = "fedcba9876543210fedcba9876543210fedcba9876543210fedcba9876543210";

    private static final String FOLDER = "https://github.com/org/releases/download/v1.0.0";

    private static VmInstallCommandFactory factory(VmReleaseProperties release) {
        return new VmInstallCommandFactory(new DesktopAppProperties("", "https://api.test"), release,
                "/api/practical-challenge/public");
    }

    @Test
    void eachKindOfMacGetsTheCommandOfItsOwnInstaller() {
        VmInstallCommandFactory commands = factory(new VmReleaseProperties(FOLDER, "app.tar.gz", SHA, "1.0.0",
                "intel.tar.gz", INTEL_SHA));

        assertThat(commands.installCommand(MacChip.APPLE)).contains("curl -fsSL "
                + "'https://api.test/api/practical-challenge/public/assessment/launch/install-vm-apple.sh?lang=EN' | sh");
        assertThat(commands.installCommand(MacChip.INTEL)).contains("curl -fsSL "
                + "'https://api.test/api/practical-challenge/public/assessment/launch/install-vm-intel.sh?lang=EN' | sh");
    }

    @Test
    void anIntelMacGetsNoCommandWhileItsAppIsNotPublished() {
        VmInstallCommandFactory commands = factory(new VmReleaseProperties(FOLDER, "app.tar.gz", SHA, "1.0.0"));

        assertThat(commands.installCommand(MacChip.APPLE)).isPresent();
        assertThat(commands.installCommand(MacChip.INTEL)).isEmpty();
    }

    @Test
    void intelOnlyPublicationOffersIntelAndGenericInstallers() {
        VmReleaseProperties release = new VmReleaseProperties(FOLDER, "app.tar.gz", "", "1.0.0",
                "intel.tar.gz", INTEL_SHA);
        VmInstallCommandFactory commands = factory(release);
        assertThat(commands.installCommand(MacChip.APPLE)).isEmpty();
        assertThat(commands.installCommand(MacChip.INTEL)).isPresent();
        assertThat(commands.installCommand()).isPresent();
        assertThat(VmInstallScriptRenderer.render(release, MacChip.INTEL))
                .contains("intel.tar.gz", INTEL_SHA).contains("case 'intel':$chip in");
        assertThat(VmInstallScriptRenderer.render(release, MacChip.APPLE)).contains("APP-E13", "not published yet");
        assertThat(VmInstallScriptRenderer.render(release)).contains("intel.tar.gz", "[ -n \"$url\" ] || fail");
    }

    @Test
    void noCommandIsOfferedWhileNothingIsPublished() {
        VmInstallCommandFactory commands = factory(new VmReleaseProperties("", "app.tar.gz", "", ""));

        assertThat(commands.installCommand(MacChip.APPLE)).isEmpty();
        assertThat(commands.installCommand(MacChip.INTEL)).isEmpty();
    }
}
