package ar.edu.utn.frc.tup.p4.assessment.session.web;

import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.DesktopAppProperties;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class InstallCommandFactoryTest {

    private static final String PUBLIC_PATH = "/api/practical-challenge/public";

    private static final String IMAGE_REF = "registro.example.invalid/aulaquest/tpi-desktop@sha256:"
            + "7c73e7304a117d6d3a2419d559f293929866a8c8d5d9d76887e02410aabad8a5";

    private static final String LOCAL_IMAGE = "sha256:"
            + "7c73e7304a117d6d3a2419d559f293929866a8c8d5d9d76887e02410aabad8a5";

    private static InstallCommandFactory factory(String image, String baseUrl) {
        return new InstallCommandFactory(new DesktopAppProperties(image, baseUrl), PUBLIC_PATH);
    }

    @Test
    void buildsBothOneLinersFromTheBaseUrlAndTheUppercaseLanguage() {
        InstallCommandFactory factory = factory(IMAGE_REF, "https://aulaquest.example.edu");

        assertThat(factory.windowsCommand(InstallLanguage.ES)).contains("irm 'https://aulaquest.example.edu"
                + "/api/practical-challenge/public/assessment/launch/install.ps1?lang=ES' | iex");
        assertThat(factory.linuxCommand(InstallLanguage.ES)).contains("curl -fsSL 'https://aulaquest.example.edu"
                + "/api/practical-challenge/public/assessment/launch/install.sh?lang=ES' | bash");
    }

    @Test
    void keepsAPathPrefixOfTheBaseUrl() {
        assertThat(factory(IMAGE_REF, "https://gateway.example.edu/tpi/").windowsCommand(InstallLanguage.PT))
                .hasValueSatisfying(command -> assertThat(command).contains(
                        "'https://gateway.example.edu/tpi/api/practical-challenge/public/assessment/launch/"
                                + "install.ps1?lang=PT'"));
    }

    @Test
    void offersNothingWithoutABaseUrl() {
        assertThat(factory(IMAGE_REF, "").windowsCommand(InstallLanguage.EN)).isEmpty();
        assertThat(factory(IMAGE_REF, "").linuxCommand(InstallLanguage.EN)).isEmpty();
    }

    @Test
    void offersNothingWithoutAnImage() {
        assertThat(factory("", "https://aulaquest.example.edu").windowsCommand(InstallLanguage.EN)).isEmpty();
        assertThat(factory("", "https://aulaquest.example.edu").linuxCommand(InstallLanguage.EN)).isEmpty();
    }

    @Test
    void offersNothingForALocalImageThatAnotherMachineCannotDownload() {
        assertThat(factory(LOCAL_IMAGE, "https://aulaquest.example.edu").windowsCommand(InstallLanguage.EN))
                .isEmpty();
        assertThat(factory(LOCAL_IMAGE, "https://aulaquest.example.edu").linuxCommand(InstallLanguage.EN))
                .isEmpty();
    }

    @Test
    void buildsTheOpenOneLinersWithoutALanguageOrAnyQuery() {
        InstallCommandFactory factory = factory(IMAGE_REF, "https://aulaquest.example.edu");

        assertThat(factory.openWindowsCommand(InstallLanguage.ES)).contains("irm 'https://aulaquest.example.edu"
                + "/api/practical-challenge/public/assessment/launch/open.ps1?lang=ES' | iex");
        assertThat(factory.openLinuxCommand(InstallLanguage.ES)).contains("curl -fsSL 'https://aulaquest.example.edu"
                + "/api/practical-challenge/public/assessment/launch/open.sh?lang=ES' | bash");
    }

    @Test
    void offersNoOpenOneLinerWhenTheInstallOneLinersAreNotOffered() {
        assertThat(factory(IMAGE_REF, "").openWindowsCommand(InstallLanguage.ES)).isEmpty();
        assertThat(factory(IMAGE_REF, "").openLinuxCommand(InstallLanguage.ES)).isEmpty();
        assertThat(factory("", "https://aulaquest.example.edu").openWindowsCommand(InstallLanguage.ES)).isEmpty();
        assertThat(factory("", "https://aulaquest.example.edu").openLinuxCommand(InstallLanguage.ES)).isEmpty();
        assertThat(factory(LOCAL_IMAGE, "https://aulaquest.example.edu").openWindowsCommand(InstallLanguage.ES)).isEmpty();
        assertThat(factory(LOCAL_IMAGE, "https://aulaquest.example.edu").openLinuxCommand(InstallLanguage.ES)).isEmpty();
    }
}
