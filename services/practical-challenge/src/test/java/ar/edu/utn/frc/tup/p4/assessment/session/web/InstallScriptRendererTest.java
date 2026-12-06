package ar.edu.utn.frc.tup.p4.assessment.session.web;

import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.DesktopAppProperties;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.DesktopRequirementsProperties;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;

class InstallScriptRendererTest {

    private static final String IMAGE_REF = "registro.example.invalid/aulaquest/tpi-desktop@sha256:"
            + "7c73e7304a117d6d3a2419d559f293929866a8c8d5d9d76887e02410aabad8a5";

    private static final String LOCAL_IMAGE = "sha256:"
            + "7c73e7304a117d6d3a2419d559f293929866a8c8d5d9d76887e02410aabad8a5";

    private static final DesktopAppProperties PUBLISHED = new DesktopAppProperties(IMAGE_REF);

    private static final DesktopAppProperties LOCAL = new DesktopAppProperties(LOCAL_IMAGE);

    private static final DesktopAppProperties UNPUBLISHED = new DesktopAppProperties("");

    private static final DesktopRequirementsProperties REQUIREMENTS =
            new DesktopRequirementsProperties(12, 5, 3, 32, 20, 6, "27.9", 20348);

    private static final Path SAMPLES = Path.of("target", "install-script-samples");

    @ParameterizedTest
    @EnumSource(InstallLanguage.class)
    void everyLanguageAndShellIsFullyRendered(InstallLanguage language) {
        for (InstallScriptRenderer.Shell shell : InstallScriptRenderer.Shell.values()) {
            String script = InstallScriptRenderer.render(shell, language, PUBLISHED, REQUIREMENTS);

            assertThat(script).as("%s/%s", language, shell).doesNotContain("@@").contains("AulaQuest");
            assertThat(script).doesNotContain("{min_ram}", "{min_disk}", "{min_cpu}", "{rec_ram}",
                    "{rec_disk}", "{rec_cpu}", "{min_docker}", "{min_windows_build}");
            assertThat(script).contains(IMAGE_REF, "12", "32");
            if (shell == InstallScriptRenderer.Shell.POWERSHELL) {
                assertThat(script).contains("APP-E01", "APP-E02", "APP-E03", "APP-E07", "APP-E12", "20348");
            } else {
                assertThat(script).contains("APP-E01", "APP-E03", "APP-E05", "APP-E11", "APP-E12", "27");
            }
        }
    }

    @Test
    void eachLanguageRendersDifferentMessages() {
        String english = InstallScriptRenderer.render(InstallScriptRenderer.Shell.BASH, InstallLanguage.EN,
                PUBLISHED, REQUIREMENTS);
        String spanish = InstallScriptRenderer.render(InstallScriptRenderer.Shell.BASH, InstallLanguage.ES,
                PUBLISHED, REQUIREMENTS);
        String portuguese = InstallScriptRenderer.render(InstallScriptRenderer.Shell.BASH, InstallLanguage.PT,
                PUBLISHED, REQUIREMENTS);

        assertThat(english).isNotEqualTo(spanish).isNotEqualTo(portuguese);
        assertThat(spanish).isNotEqualTo(portuguese);
    }

    @Test
    void aLocalImageIsNotPutInTheScript() {
        for (InstallScriptRenderer.Shell shell : InstallScriptRenderer.Shell.values()) {
            String script = InstallScriptRenderer.render(shell, InstallLanguage.EN, LOCAL, REQUIREMENTS);

            assertThat(script).doesNotContain("@@").doesNotContain(LOCAL_IMAGE).contains("''");
        }
    }

    @Test
    void aMessageWithAnApostropheIsQuotedForEachShell() {
        assertThat(InstallScriptRenderer.quote(InstallScriptRenderer.Shell.POWERSHELL, "it's"))
                .isEqualTo("'it''s'");
        assertThat(InstallScriptRenderer.quote(InstallScriptRenderer.Shell.BASH, "it's"))
                .isEqualTo("'it'\\''s'");
    }

    @Test
    void withoutAnImageThePowerShellScriptPrintsE13WithoutExiting() {
        String script = InstallScriptRenderer.render(InstallScriptRenderer.Shell.POWERSHELL, InstallLanguage.ES,
                UNPUBLISHED, REQUIREMENTS);

        assertThat(script).startsWith("& {").contains("APP-E13", "Write-Host").doesNotContain("exit");
        assertThat(script).doesNotContain("@@");
    }

    @Test
    void withoutAnImageTheBashScriptPrintsE13AndExitsWithAnError() {
        String script = InstallScriptRenderer.render(InstallScriptRenderer.Shell.BASH, InstallLanguage.PT,
                UNPUBLISHED, REQUIREMENTS);

        assertThat(script).contains("APP-E13", "exit 1", "main \"$@\"");
        assertThat(script).doesNotContain("@@");
    }

    @Test
    void writesTheSixSamplesForTheCoordinator() throws IOException {
        Files.createDirectories(SAMPLES);
        for (InstallLanguage language : InstallLanguage.values()) {
            String bash = InstallScriptRenderer.render(InstallScriptRenderer.Shell.BASH, language, PUBLISHED,
                    REQUIREMENTS);
            String powershell = InstallScriptRenderer.render(InstallScriptRenderer.Shell.POWERSHELL, language,
                    PUBLISHED, REQUIREMENTS);
            String prefix = "install_" + language.name().toLowerCase(Locale.ROOT);
            Files.writeString(SAMPLES.resolve(prefix + ".sh"), bash, StandardCharsets.UTF_8);
            Files.writeString(SAMPLES.resolve(prefix + ".ps1"), powershell, StandardCharsets.UTF_8);
        }
        try (var files = Files.list(SAMPLES)) {
            assertThat(files.map(path -> path.getFileName().toString()))
                    .contains("install_en.sh", "install_en.ps1", "install_es.sh", "install_es.ps1",
                            "install_pt.sh", "install_pt.ps1");
        }
    }
}
