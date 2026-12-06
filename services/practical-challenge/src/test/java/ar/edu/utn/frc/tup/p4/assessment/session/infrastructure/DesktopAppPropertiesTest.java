package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DesktopAppPropertiesTest {

    private static final String DIGEST = "sha256:7c73e7304a117d6d3a2419d559f293929866a8c8d5d9d76887e02410aabad8a5";

    @Test
    void noImageIsAnEmptyReference() {
        assertThat(new DesktopAppProperties("").configuredImageRef()).isEmpty();
        assertThat(new DesktopAppProperties(null).configuredImageRef()).isEmpty();
        assertThat(new DesktopAppProperties("   ").configuredImageRef()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "registro.example.invalid/aulaquest/tpi-desktop@" + DIGEST,
        "registry.local:5000/team/tpi-desktop@" + DIGEST,
        DIGEST,
    })
    void acceptsAPinnedReferenceOrALocalImageId(String reference) {
        assertThat(new DesktopAppProperties(" " + reference + " ").configuredImageRef()).contains(reference);
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "registro.example.invalid/aulaquest/tpi-desktop:1.0.0",
        "registro.example.invalid/aulaquest/tpi-desktop:1.0.0@" + DIGEST,
        "GHCR.io/team/app@" + DIGEST,
        "ghcr.io/team/app@sha256:abc",
        "ghcr.io/team/app@" + DIGEST + "; rm -rf /",
        "-ghcr.io/team/app@" + DIGEST,
    })
    void refusesATagOrAnythingADockerCommandMustNotCarry(String reference) {
        assertThatThrownBy(() -> new DesktopAppProperties(reference))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("app.assessment.desktop.image-ref")
                .hasMessageNotContaining(reference);
    }

    @Test
    void noLaunchScriptBaseUrlByDefault() {
        assertThat(new DesktopAppProperties("").configuredLaunchScriptBaseUrl()).isEmpty();
        assertThat(new DesktopAppProperties("", null).configuredLaunchScriptBaseUrl()).isEmpty();
        assertThat(new DesktopAppProperties("", "  ").configuredLaunchScriptBaseUrl()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "https://aulaquest.example.edu",
        "https://aulaquest.example.edu/",
        "https://aulaquest.example.edu:8443",
        "https://gateway.example.edu/tpi/api-prefix/",
        "https://localhost",
    })
    void acceptsAnHttpsOriginAndDropsTheTrailingSlash(String base) {
        assertThat(new DesktopAppProperties("", " " + base + " ").configuredLaunchScriptBaseUrl())
                .hasValueSatisfying(url -> assertThat(url).isEqualTo(base.replaceAll("/$", "")));
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "http://aulaquest.example.edu",
        "//aulaquest.example.edu",
        "aulaquest.example.edu",
        "https://",
        "https://aulaquest.example.edu?x=1",
        "https://aulaquest.example.edu/path?x=1",
        "https://aulaquest.example.edu/#frag",
        "https://user:pass@aulaquest.example.edu",
        "https://aulaquest.example.edu/a b",
        "https://aulaquest.example.edu/'; rm -rf ~; '",
        "https://aulaquest.example.edu/\"x",
        "https://aulaquest.example.edu/$(id)",
        "https://aulaquest.example.edu/a`b",
        "https://aulaquest.example.edu/a\0b",
        "ftp://aulaquest.example.edu",
    })
    void refusesAnythingButAPlainHttpsOrigin(String base) {
        String fixedMessage = "app.assessment.desktop.launch-script-base-url must be an absolute https:// URL "
                + "without query or fragment";

        assertThatThrownBy(() -> new DesktopAppProperties("", base))
                .isInstanceOf(IllegalArgumentException.class)
                // The whole message is a constant, so the rejected value can never be echoed.
                .hasMessage(fixedMessage);
    }

    @Test
    void recognisesAPinnedReferenceWithoutThrowing() {
        assertThat(DesktopAppProperties.isPinnedImageRef(DIGEST)).isTrue();
        assertThat(DesktopAppProperties.isPinnedImageRef("ghcr.io/team/app:1.0")).isFalse();
        assertThat(DesktopAppProperties.isPinnedImageRef(null)).isFalse();
        assertThat(DesktopAppProperties.isPinnedImageRef("")).isFalse();
    }
}
