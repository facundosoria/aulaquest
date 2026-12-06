package ar.edu.utn.frc.tup.p4.assessment.session.web;

import ar.edu.utn.frc.tup.p4.assessment.session.web.LaunchScriptRenderer.Shell;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.io.InputStream;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The script templates under {@code src/main/resources/launch}: where they are loaded from, their line
 * endings, and that none of their {@code @@NAME@@} markers can reach a served script.
 */
class LaunchScriptTemplateTest {

    private static final String CODE = "7KQX-M2XP";
    private static final String IMAGE =
            "registro.example.invalid/aulaquest/tpi-desktop@sha256:7c73e7304a117d6d3a2419d559f293929866a8c8d5d9d76887e02410aabad8a5";
    private static final Pattern MARKER = Pattern.compile("@@[A-Z0-9_]+@@");

    private static Set<String> markersOf(String text) {
        Set<String> markers = new TreeSet<>();
        Matcher matcher = MARKER.matcher(text);
        while (matcher.find()) {
            markers.add(matcher.group());
        }
        return markers;
    }

    /** The bytes of a resource exactly as the checkout left them, with no normalisation. */
    private static String resourceText(String resource) throws Exception {
        try (InputStream in = LaunchScriptTemplateTest.class.getClassLoader().getResourceAsStream(resource)) {
            assertThat(in).as(resource).isNotNull();
            return new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        }
    }

    @Test
    void aMissingTemplateFailsFastNamingTheResource() {
        assertThatThrownBy(() -> LaunchScriptRenderer.loadTemplate("launch/does-not-exist.tpl"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Launch script template not found on the classpath: launch/does-not-exist.tpl");
    }

    @Test
    void theShippedTemplatesLoadFromTheClasspath() {
        assertThat(LaunchScriptRenderer.loadTemplate(LaunchScriptRenderer.POWERSHELL_RESOURCE))
                .startsWith("# AulaQuest practical IDE launcher for Windows PowerShell").endsWith("}\n");
        assertThat(LaunchScriptRenderer.loadTemplate(LaunchScriptRenderer.POSIX_RESOURCE))
                .startsWith("#!/usr/bin/env bash\n").endsWith("\nmain \"$@\"\n");
    }

    @Test
    void theLoaderNormalisesAnyLineEndingToLf() {
        assertThat(LaunchScriptRenderer.normalizeLineEndings("a\r\nb\rc\nd")).isEqualTo("a\nb\nc\nd");
    }

    @ParameterizedTest
    @EnumSource(Shell.class)
    void theTemplateFilesAreCommittedWithLfOnly(Shell shell) throws Exception {
        String resource = shell == Shell.POWERSHELL ? LaunchScriptRenderer.POWERSHELL_RESOURCE
                : LaunchScriptRenderer.POSIX_RESOURCE;

        assertThat(resourceText(resource)).as("raw bytes of " + resource).doesNotContain("\r");
    }

    @ParameterizedTest
    @EnumSource(Shell.class)
    void noRenderedScriptContainsACarriageReturn(Shell shell) {
        List<String> outputs = List.of(
                LaunchScripts.render(shell, CODE, IMAGE),
                LaunchScripts.render(shell, CODE, "sha256:" + "a".repeat(64)),
                LaunchScripts.render(shell, CODE, null),
                LaunchScripts.render(shell, "not a code", IMAGE),
                LaunchScripts.renderOpen(shell, IMAGE),
                LaunchScripts.renderOpen(shell, null),
                LaunchScripts.invalidCode(shell));

        outputs.forEach(output -> assertThat(output).doesNotContain("\r"));
    }

    @Test
    void theTemplatesUseOnlyTheMarkersTheRenderersReplace() {
        Set<String> messageMarkers = new TreeSet<>();
        InstallMessages.load(InstallLanguage.EN).all().keySet().forEach(key -> messageMarkers.add(
                "@@M_" + key.toUpperCase(java.util.Locale.ROOT).replace('.', '_') + "@@"));
        Set<String> notes = Set.of("@@NOTE_CODE_NOT_USED@@", "@@NOTE_NEW_CODE@@", "@@NOTE_CODE_EXPIRY@@");

        Set<String> powershell = markersOf(LaunchScriptRenderer.template(Shell.POWERSHELL));
        powershell.removeAll(messageMarkers);
        assertThat(powershell).containsExactlyInAnyOrder("@@ARGS@@", "@@INSTALL_CORE@@", "@@WAIT_MS@@",
                "@@NOTE_CODE_NOT_USED@@", "@@NOTE_NEW_CODE@@", "@@NOTE_CODE_EXPIRY@@", "@@CODE_PROMPT@@");
        Set<String> posix = markersOf(LaunchScriptRenderer.template(Shell.POSIX));
        posix.removeAll(messageMarkers);
        assertThat(posix).containsExactlyInAnyOrder("@@ARGS@@", "@@INSTALL_CORE@@", "@@WAIT_SECONDS@@",
                "@@NOTE_CODE_NOT_USED@@", "@@NOTE_NEW_CODE@@", "@@NOTE_CODE_EXPIRY@@", "@@CODE_PROMPT@@");
        assertThat(notes).allSatisfy(note -> assertThat(LaunchScriptRenderer.template(Shell.POSIX)).contains(note));
    }

    @ParameterizedTest
    @EnumSource(Shell.class)
    void theLaunchersPasteTheSharedCoreOfTheInstaller(Shell shell) throws Exception {
        String core = resourceText(shell == Shell.POWERSHELL ? "launch/install-core.ps1.tpl"
                : "launch/install-core.sh.tpl");
        String installer = resourceText(shell == Shell.POWERSHELL ? "launch/install.ps1.tpl"
                : "launch/install.sh.tpl");

        assertThat(LaunchScriptRenderer.template(shell)).contains("@@INSTALL_CORE@@");
        assertThat(installer).contains("@@INSTALL_CORE@@");
        assertThat(core).doesNotContain("@@INSTALL_CORE@@").doesNotContain("\r");
        String script = LaunchScripts.render(shell, CODE, IMAGE);
        assertThat(script).contains(shell == Shell.POWERSHELL ? "function Install-Ide()" : "install_ide() {");
    }

    @ParameterizedTest
    @EnumSource(Shell.class)
    void noUnreplacedMarkerEverReachesARenderedScript(Shell shell) {
        List<String> outputs = List.of(
                LaunchScripts.render(shell, CODE, IMAGE),
                LaunchScripts.render(shell, "abcd efgh", "registry.local:5000/team/app@sha256:" + "f".repeat(64)),
                LaunchScripts.render(shell, CODE, "sha256:" + "a".repeat(64)),
                LaunchScripts.render(shell, CODE, null),
                LaunchScripts.renderOpen(shell, IMAGE),
                LaunchScripts.renderOpen(shell, null),
                LaunchScripts.invalidCode(shell));

        outputs.forEach(output -> assertThat(markersOf(output)).as(output).isEmpty());
        assertThat(LaunchScripts.render(shell, CODE, IMAGE)).doesNotContain("@@");
    }
}
