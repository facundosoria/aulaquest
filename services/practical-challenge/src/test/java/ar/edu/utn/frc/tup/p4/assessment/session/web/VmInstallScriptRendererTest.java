package ar.edu.utn.frc.tup.p4.assessment.session.web;

import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.VmReleaseProperties;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class VmInstallScriptRendererTest {

    private static final String SHA = "7c73e7304a117d6d3a2419d559f293929866a8c8d5d9d76887e02410aabad8a5";

    private static final String INTEL_SHA = "fedcba9876543210fedcba9876543210fedcba9876543210fedcba9876543210";

    private static VmReleaseProperties published() {
        return new VmReleaseProperties("https://github.com/org/releases/download/v1.0.0", "app.tar.gz", SHA, "1.0.0");
    }

    @Test
    void theInstallerChecksTheAnnouncedChecksumBeforeUnpackingAnything() {
        String script = VmInstallScriptRenderer.render(published());

        assertThat(script).startsWith("#!/bin/sh\n")
                .contains("'https://github.com/org/releases/download/v1.0.0/app.tar.gz'")
                .contains("sha='" + SHA + "'")
                .contains("[ \"$sum\" = \"$sha\" ]")
                .contains("Downloading the IDE 1.0.0");
        assertThat(script.indexOf("shasum")).isLessThan(script.indexOf("tar -xzf"));
    }

    @Test
    void anIntelMacGetsItsOwnArchiveAndChecksum() {
        String script = VmInstallScriptRenderer.render(new VmReleaseProperties(
                "https://github.com/org/releases/download/v1.0.0", "app.tar.gz", SHA, "1.0.0", "intel.tar.gz",
                INTEL_SHA));

        assertThat(script)
                .contains("url='https://github.com/org/releases/download/v1.0.0/app.tar.gz' sha='" + SHA + "'")
                .contains("url='https://github.com/org/releases/download/v1.0.0/intel.tar.gz' sha='"
                        + INTEL_SHA + "'");
        // An Apple chip is recognised before uname -m, which answers x86_64 inside a Rosetta shell.
        assertThat(script.indexOf("hw.optional.arm64")).isLessThan(script.indexOf("[ \"$(uname -m"));
    }

    @Test
    void anIntelMacIsToldWhenTheAppIsNotPublishedForIt() {
        String script = VmInstallScriptRenderer.render(published());

        assertThat(script).contains("url='' sha=''")
                .contains("[ -n \"$url\" ] || fail APP-E13 'The IDE is not published yet' 'The course has not "
                        + "published the app for Macs with an Intel processor yet.");
    }

    @Test
    void theIntelChecksumIsValidatedLikeTheOther() {
        assertThatThrownBy(() -> new VmReleaseProperties("https://x.test/a", "a.tar.gz", SHA, "1", "i.tar.gz", "x"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new VmReleaseProperties("https://x.test/a", "a.tar.gz", SHA, "1", "i b", INTEL_SHA))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void theDownloadShowsOneProgressBarInsteadOfCurlsTable() {
        assertThat(VmInstallScriptRenderer.render(published())).contains("curl -fL --progress-bar --proto '=https'");
    }

    @Test
    void everyMarkerIsReplacedAndTheScriptHasNoWindowsLineEndings() {
        String script = VmInstallScriptRenderer.render(published());

        assertThat(script).doesNotContain("@@").doesNotContain("\r");
    }

    @Test
    void theInstallerStaysInsideAFunctionSoATruncatedDownloadRunsNothing() {
        String script = VmInstallScriptRenderer.render(published());

        assertThat(script).contains("main() {").endsWith("main\n");
    }

    @Test
    void anUnpublishedAppGetsAScriptThatExplainsItInsteadOfAnInstaller() {
        String script = VmInstallScriptRenderer.render(new VmReleaseProperties("", "app.tar.gz", "", ""));

        assertThat(script).contains("not published yet").doesNotContain("curl").doesNotContain("shasum");
    }

    @Test
    void theInstallerShowsTheBannerAndTheStepsOfTheDockerInstallerInTheLanguageAskedFor() {
        String spanish = VmInstallScriptRenderer.render(published(), MacChip.APPLE, InstallLanguage.ES);

        assertThat(spanish).contains("cat <<'BANNER'\n    _         _        ___",
                "'AulaQuest - Instalador del IDE de prácticos para macOS'", "'Herramientas que necesita el instalador'",
                "'Cómo resolverlo:'", "APP-E23", "APP-E25").doesNotContain("@@");
        assertThat(VmInstallScriptRenderer.render(published(), MacChip.APPLE, InstallLanguage.PT))
                .contains("'Instalando a IDE'");
        // Without a language the installer stays in English, as it was.
        assertThat(VmInstallScriptRenderer.render(published())).contains("'Installing the IDE'");
    }

    @Test
    void anUnpublishedAppIsExplainedInTheLanguageAskedFor() {
        assertThat(VmInstallScriptRenderer.render(new VmReleaseProperties("", "app.tar.gz", "", ""),
                InstallLanguage.ES)).contains("APP-E13", "todavía no publicó la app de macOS");
    }

    @Test
    void aMessageWithAQuoteCannotBreakOutOfItsQuotes() {
        assertThat(VmInstallScriptRenderer.messageScript("it's")).contains("'it'\\''s'");
    }

    @Test
    void theSettingsRefuseAnythingThatCouldReachAShell() {
        assertThatThrownBy(() -> new VmReleaseProperties("http://x.test/a", "a.tar.gz", SHA, "1"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new VmReleaseProperties("https://x.test/a'; rm -rf ~; '", "a.tar.gz", SHA, "1"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new VmReleaseProperties("https://x.test/a", "a b.tar.gz", SHA, "1"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new VmReleaseProperties("https://x.test/a", "a.tar.gz", "ABC", "1"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new VmReleaseProperties("https://x.test/a", "a.tar.gz", SHA, "1; id"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void theAppCountsAsPublishedOnlyWithAnAddressAndAChecksum() {
        assertThat(published().isPublished()).isTrue();
        assertThat(new VmReleaseProperties("https://x.test/a", "a.tar.gz", "", "").isPublished()).isFalse();
        assertThat(new VmReleaseProperties("", "a.tar.gz", SHA, "").downloadUrl()).isEmpty();
    }

    @Test
    void theInstallerWithoutAChipInstallsWhatThisMacNeeds() {
        assertThat(VmInstallScriptRenderer.render(published())).contains("case '':$chip in");
    }

    @Test
    void theInstallerOfOneChipStopsOnTheOtherKindOfMacAndSaysWhichCommandToUse() {
        String apple = VmInstallScriptRenderer.render(published(), MacChip.APPLE);
        String intel = VmInstallScriptRenderer.render(published(), MacChip.INTEL);

        assertThat(apple).contains("case 'apple':$chip in")
                .contains("apple:intel) fail APP-E21 'This command is for the other kind of Mac' 'This Mac has an "
                        + "Intel processor, but this command installs the app for an Apple chip.\nGo back to the web "
                        + "page and copy the command for a Mac with an Intel processor.'");
        assertThat(intel).contains("case 'intel':$chip in")
                .contains("intel:apple) fail APP-E21 'This command is for the other kind of Mac' 'This Mac has an "
                        + "Apple chip, but this command installs the app for an Intel processor.\nGo back to the web "
                        + "page and copy the command for a Mac with an Apple chip.'");
        // The check runs before anything is downloaded.
        assertThat(apple.indexOf("apple:intel)")).isLessThan(apple.indexOf("curl -fL"));
        assertThat(apple).doesNotContain("@@");
    }
}
