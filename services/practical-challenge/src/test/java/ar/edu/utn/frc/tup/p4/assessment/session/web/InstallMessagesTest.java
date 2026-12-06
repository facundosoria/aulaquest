package ar.edu.utn.frc.tup.p4.assessment.session.web;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.Set;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class InstallMessagesTest {

    private static final Set<String> KEYS = Set.of(
            "banner.subtitle",
            "step.system", "step.docker", "step.wsl", "step.display", "step.resources", "step.image",
            "label.detected", "label.minimum", "label.recommended", "label.howto",
            "ok.image", "pull.skip",
            "summary.failed",
            "e01.title", "e01.fix.windows", "e01.fix.linux",
            "e02.title", "e02.fix.windows",
            "e03.title", "e03.fix.windows", "e03.fix.linux",
            "e04.title", "e04.fix.windows", "e04.fix.linux",
            "e05.title", "e05.fix.linux",
            "e06.title", "e06.fix.windows", "e06.fix.linux",
            "e07.title", "e07.fix.windows",
            "e08.title", "e08.fix.windows", "e08.fix.linux",
            "e09.title", "e09.fix.windows", "e09.fix.linux",
            "e10.title", "e10.fix.windows", "e10.fix.linux",
            "e11.title", "e11.fix.linux",
            "e12.title", "e12.fix.windows", "e12.fix.linux",
            "e13.title", "e13.fix.windows", "e13.fix.linux",
            "w01.text", "w02.text", "w03.text", "w04.text",
            // The launcher, which runs the installer first when the IDE is missing.
            "launch.subtitle", "step.memory", "step.start",
            "label.installing", "label.docker_starting", "label.waiting", "label.limit",
            "ok.started", "ok.closed", "hint.stop", "hint.no_window", "hint.xhost.linux",
            "summary.launch_failed", "note.code_not_used", "note.code_expiry", "note.new_code",
            "wsl.over", "wsl.under", "wsl.unknown", "wsl.distros", "wsl.restart_prompt", "wsl.restarting",
            "wsl.continuing",
            "e14.title", "e14.fix.windows", "e14.fix.linux",
            "e15.title", "e15.fix.windows", "e15.fix.linux",
            "e16.title", "e16.fix.windows", "e16.fix.linux",
            "e17.title", "e17.fix.windows", "e17.fix.linux",
            "e18.title", "e18.fix",
            "e19.title", "e19.fix.windows",
            "e20.title", "e20.fix",
            "w05.text", "w06.declined", "w06.failed", "w06.missing", "w06.no_cli", "w07.text", "w08.text",
            // The macOS app that needs no Docker.
            "vm.subtitle", "vm.step.tools", "vm.step.download", "vm.step.install", "vm.label.apple",
            "vm.label.intel", "vm.ok.checksum", "vm.ok.installed", "vm.done", "vm.summary_failed",
            "e01.fix.mac", "e12.fix.mac", "e13.fix.mac", "e13.fix.intel",
            "e21.title", "e21.fix.apple", "e21.fix.intel", "e22.title", "e22.fix.mac", "e23.title", "e23.fix.mac",
            "e24.title", "e24.fix.mac", "e25.title", "e25.fix.mac",
            "e26.title", "e26.fix.linux",
            "review.note.code_not_used", "review.note.new_code");

    @ParameterizedTest
    @EnumSource(InstallLanguage.class)
    void everyLanguageHasExactlyTheSameKeys(InstallLanguage language) {
        assertThat(InstallMessages.load(language).all().keySet()).containsExactlyInAnyOrderElementsOf(KEYS);
    }

    @ParameterizedTest
    @EnumSource(InstallLanguage.class)
    void everyMessageHasText(InstallLanguage language) {
        assertThat(InstallMessages.load(language).all().values()).allSatisfy(
                value -> assertThat(value).isNotBlank());
    }

    @ParameterizedTest
    @EnumSource(InstallLanguage.class)
    void everyXhostAdviceNamesThePackageThatBringsXhost(InstallLanguage language) {
        InstallMessages messages = InstallMessages.load(language);

        // xhost is missing on minimal desktops, so telling the student to run it alone is a dead end.
        assertThat(messages.message("e15.fix.linux")).contains("sudo apt install x11-xserver-utils",
                "sudo pacman -S xorg-xhost", "sudo dnf install xhost", "xhost +SI:localuser:$(id -un)",
                "xhost -SI:localuser:$(id -un)");
        assertThat(messages.message("e15.fix.linux").indexOf("x11-xserver-utils"))
                .isLessThan(messages.message("e15.fix.linux").indexOf("xhost +SI:localuser:"));
        assertThat(messages.message("hint.xhost.linux")).contains("x11-xserver-utils", "xorg-xhost",
                "xhost +SI:localuser:$(id -un)");
    }

    @Test
    void theSpanishBundleIsReadAsUtf8() {
        String text = String.join(" ", InstallMessages.load(InstallLanguage.ES).all().values());

        assertThat(text).containsPattern(Pattern.compile("[áéíóúñ¿¡]"));
    }

    @Test
    void anUnknownKeyIsRefused() {
        assertThatThrownBy(() -> InstallMessages.load(InstallLanguage.EN).message("nope"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("nope");
    }

    @Test
    void allIsUnmodifiable() {
        assertThatThrownBy(() -> InstallMessages.load(InstallLanguage.EN).all().put("x", "y"))
                .isInstanceOf(UnsupportedOperationException.class);
    }
}
