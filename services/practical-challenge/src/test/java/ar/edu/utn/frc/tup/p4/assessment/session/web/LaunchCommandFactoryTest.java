package ar.edu.utn.frc.tup.p4.assessment.session.web;

import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.DesktopAppProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class LaunchCommandFactoryTest {

    private static final String PUBLIC_PATH = "/api/practical-challenge/public";

    private static LaunchCommandFactory factory(String baseUrl) {
        return new LaunchCommandFactory(new DesktopAppProperties("", baseUrl), PUBLIC_PATH);
    }

    @Test
    void buildsBothOneLinersFromTheBaseUrlAndThePublicPath() {
        LaunchCommandFactory factory = factory("https://aulaquest.example.edu");

        assertThat(factory.windowsCommand("7KQX-M2XP", InstallLanguage.ES)).contains("irm 'https://aulaquest.example.edu"
                + "/api/practical-challenge/public/assessment/launch/run.ps1?code=7KQX-M2XP&lang=ES' | iex");
        assertThat(factory.unixCommand("7KQX-M2XP", InstallLanguage.ES)).contains("curl -fsSL 'https://aulaquest.example.edu"
                + "/api/practical-challenge/public/assessment/launch/run.sh?code=7KQX-M2XP&lang=ES' | bash");
    }

    @Test
    void keepsAPathPrefixOfTheBaseUrlAndDropsItsTrailingSlash() {
        assertThat(factory("https://gateway.example.edu/tpi/").windowsCommand("7KQX-M2XP", InstallLanguage.ES))
                .hasValueSatisfying(command -> assertThat(command).contains(
                        "'https://gateway.example.edu/tpi/api/practical-challenge/public/assessment/launch/"
                                + "run.ps1?code=7KQX-M2XP&lang=ES'"));
    }

    @Test
    void aPathPrefixShowsUpInBothCommands() {
        LaunchCommandFactory factory = factory("https://gateway.example.edu:8443/tpi/v1");

        assertThat(factory.windowsCommand("7KQX-M2XP", InstallLanguage.ES)).contains("irm 'https://gateway.example.edu:8443/tpi/v1"
                + "/api/practical-challenge/public/assessment/launch/run.ps1?code=7KQX-M2XP&lang=ES' | iex");
        assertThat(factory.unixCommand("7KQX-M2XP", InstallLanguage.ES)).contains("curl -fsSL 'https://gateway.example.edu:8443/tpi/v1"
                + "/api/practical-challenge/public/assessment/launch/run.sh?code=7KQX-M2XP&lang=ES' | bash");
    }

    @Test
    void eachLanguageReachesTheUrl() {
        LaunchCommandFactory factory = factory("https://aulaquest.example.edu");

        assertThat(factory.windowsCommand("7KQX-M2XP", InstallLanguage.EN)).hasValueSatisfying(
                command -> assertThat(command).contains("run.ps1?code=7KQX-M2XP&lang=EN'"));
        assertThat(factory.unixCommand("7KQX-M2XP", InstallLanguage.PT)).hasValueSatisfying(
                command -> assertThat(command).contains("run.sh?code=7KQX-M2XP&lang=PT'"));
    }

    @Test
    void offersNothingWithoutABaseUrl() {
        assertThat(factory("").windowsCommand("7KQX-M2XP", InstallLanguage.ES)).isEmpty();
        assertThat(factory("").unixCommand("7KQX-M2XP", InstallLanguage.ES)).isEmpty();
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"7KQXM2XP", "7kqx-m2xp", "7KQX-M2X", "7KQX-M2XP'; calc", "7KQX-M2X0", " 7KQX-M2XP"})
    void neverPutsAnythingButACanonicalCodeInACommand(String code) {
        LaunchCommandFactory factory = factory("https://aulaquest.example.edu");

        assertThat(factory.windowsCommand(code, InstallLanguage.ES)).isEmpty();
        assertThat(factory.unixCommand(code, InstallLanguage.ES)).isEmpty();
    }
}
