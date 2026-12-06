package ar.edu.utn.frc.tup.p4.assessment.session.web;

import ar.edu.utn.frc.tup.p4.assessment.session.application.IssuedPairingCode;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.DesktopAppProperties;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.VmReleaseProperties;
import ar.edu.utn.frc.tup.p4.assessment.session.web.dto.PairingCodeResponse;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LaunchRuntimeRegistryTest {

    private static final String IMAGE =
            "registro.example.invalid/aulaquest/tpi-desktop@sha256:7c73e7304a117d6d3a2419d559f293929866a8c8d5d9d76887e02410aabad8a5";

    private static final IssuedPairingCode ISSUED = new IssuedPairingCode("7KQ2-M9XP",
            Instant.parse("2026-10-03T12:05:00Z"), "tpi-assessment://pair?code=7KQ2-M9XP");

    private static final String BASE = "https://aulaquest.example.test";

    private static final String SHA = "a".repeat(64);

    private static LaunchRuntimeRegistry registry(String vmScheme) {
        return registry(vmScheme, new VmReleaseProperties("https://github.com/org/releases/download/v1", "app.tar.gz",
                SHA, "1.0.0"));
    }

    private static LaunchRuntimeRegistry registry(String vmScheme, VmReleaseProperties release) {
        DesktopAppProperties desktop = new DesktopAppProperties(IMAGE, BASE);
        return new LaunchRuntimeRegistry(List.of(
                new ContainerLaunchRuntimeProfile(desktop,
                        new LaunchCommandFactory(desktop, "/api/practical-challenge/public")),
                new MicroVmLaunchRuntimeProfile(vmScheme,
                        new VmInstallCommandFactory(desktop, release, "/api/practical-challenge/public"))));
    }

    @Test
    void missingOrUnknownRuntimeFallsBackToTheContainerProfile() {
        LaunchRuntimeRegistry registry = registry("tpi-assessment");

        assertThat(registry.resolve(null).id()).isEqualTo("container");
        assertThat(registry.resolve("").id()).isEqualTo("container");
        assertThat(registry.resolve("windows").id()).isEqualTo("container");
    }

    @Test
    void theRuntimeIdentifierIsMatchedIgnoringCaseAndSpaces() {
        assertThat(registry("tpi-assessment").resolve(" VM ").id()).isEqualTo("vm");
    }

    @Test
    void containerKeepsTheImageAndTheMicroVmDropsIt() {
        LaunchRuntimeRegistry registry = registry("tpi-assessment");

        PairingCodeResponse container = registry.resolve("container").describe(ISSUED, InstallLanguage.EN);
        PairingCodeResponse vm = registry.resolve("vm").describe(ISSUED, InstallLanguage.EN);

        assertThat(container.desktopImageRef()).isEqualTo(IMAGE);
        assertThat(vm.desktopImageRef()).isNull();
        assertThat(vm.windowsLaunchCommand()).isNull();
        assertThat(vm.unixLaunchCommand()).contains("install-vm.sh").doesNotContain("run.sh");
    }

    @Test
    void theMicroVmLinkUsesItsOwnSchemeSoBothAppsCanBeInstalled() {
        PairingCodeResponse vm = registry("tpi-assessment-vm").resolve("vm").describe(ISSUED, InstallLanguage.EN);

        assertThat(vm.launchUri()).isEqualTo("tpi-assessment-vm://pair?code=7KQ2-M9XP");
        assertThat(registry("tpi-assessment").resolve("container").describe(ISSUED, InstallLanguage.EN).launchUri())
                .isEqualTo("tpi-assessment://pair?code=7KQ2-M9XP");
    }

    @Test
    void theMicroVmAnswerCarriesTheInstallerCommandOnlyOnceTheAppIsPublished() {
        PairingCodeResponse published = registry("tpi-assessment").resolve("vm").describe(ISSUED, InstallLanguage.EN);
        PairingCodeResponse unpublished = registry("tpi-assessment",
                new VmReleaseProperties("", "app.tar.gz", "", "")).resolve("vm").describe(ISSUED, InstallLanguage.EN);

        assertThat(published.unixLaunchCommand())
                .isEqualTo("curl -fsSL '" + BASE + "/api/practical-challenge/public/assessment/launch/install-vm.sh?lang=EN' | sh");
        assertThat(unpublished.unixLaunchCommand()).isNull();
    }

    @Test
    void aBlankSchemeKeepsTheDefaultAndAnInvalidOneIsRefused() {
        assertThat(registry(" ").resolve("vm").describe(ISSUED, InstallLanguage.EN).launchUri()).startsWith("tpi-assessment-vm://");
        assertThatThrownBy(() -> registry("Bad Scheme!")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void theContainerProfileIsRequiredAsTheDefault() {
        assertThatThrownBy(() -> new LaunchRuntimeRegistry(List.of(new MicroVmLaunchRuntimeProfile("x", null))))
                .isInstanceOf(IllegalStateException.class);
    }
}
