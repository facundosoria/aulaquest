package ar.edu.utn.frc.tup.p4.assessment.session.web;

import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.ConfiguredRuntimeImage;
import ar.edu.utn.frc.tup.p4.assessment.session.web.dto.AssessmentEnvironmentResponse.Toolchain;
import ar.edu.utn.frc.tup.p4.assessment.session.web.dto.AssessmentEnvironmentResponse.Toolchains;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.context.properties.bind.BindException;
import org.springframework.mock.env.MockEnvironment;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ToolchainAnswersTest {

    private static final String JAVA_SETTING = "app.assessment.stack.image";
    private static final String NODE_SETTING = "app.assessment.stack.languages.javascript.image";
    private static final String CSHARP_SETTING = "app.assessment.stack.languages.csharp.image";
    private static final String TYPESCRIPT_SETTING = "app.assessment.stack.languages.typescript.image";
    private static final String DIGEST = "7c73e7304a117d6d3a2419d559f293929866a8c8d5d9d76887e02410aabad8a5";
    private static final String UPPER_DIGEST = "0123456789ABCDEF0123456789ABCDEF0123456789ABCDEF0123456789ABCDEF";
    private static final String JAVA_IMAGE = "registry.example/java-stack@sha256:" + DIGEST;
    private static final String NODE_IMAGE = "registry.example/node-stack@sha256:" + DIGEST;
    private static final String CSHARP_IMAGE = "registry.example/dotnet-stack@sha256:" + DIGEST;

    private static ToolchainAnswers answersFor(MockEnvironment environment) {
        return new ToolchainAnswers(new ConfiguredRuntimeImage(environment));
    }

    @Test
    void everyToolchainWithAPinnedImageIsReadyWithThatImage() {
        MockEnvironment environment = new MockEnvironment()
                .withProperty(JAVA_SETTING, JAVA_IMAGE)
                .withProperty(NODE_SETTING, NODE_IMAGE)
                .withProperty(CSHARP_SETTING, CSHARP_IMAGE);

        Toolchains answer = answersFor(environment).answer();

        assertThat(answer.java()).isEqualTo(Toolchain.ready(JAVA_IMAGE));
        assertThat(answer.node()).isEqualTo(Toolchain.ready(NODE_IMAGE));
        assertThat(answer.csharp()).isEqualTo(Toolchain.ready(CSHARP_IMAGE));
    }

    @Test
    void nodeIsReadyWhenTheTypeScriptImageIsTheSameAsTheJavaScriptOne() {
        MockEnvironment environment = new MockEnvironment()
                .withProperty(NODE_SETTING, NODE_IMAGE)
                .withProperty(TYPESCRIPT_SETTING, NODE_IMAGE);

        assertThat(answersFor(environment).answer().node()).isEqualTo(Toolchain.ready(NODE_IMAGE));
    }

    @Test
    void nodeIsNotConfiguredWhenTheTypeScriptImageDiffersFromTheJavaScriptOne() {
        MockEnvironment environment = new MockEnvironment()
                .withProperty(NODE_SETTING, NODE_IMAGE)
                .withProperty(TYPESCRIPT_SETTING, "registry.example/other-node@sha256:" + DIGEST.replace('0', '1'));

        assertThat(answersFor(environment).answer().node()).isEqualTo(Toolchain.notConfigured(TYPESCRIPT_SETTING));
    }

    @Test
    void nodeIsNotConfiguredWhenTheTypeScriptImageIsUnpinned() {
        MockEnvironment environment = new MockEnvironment()
                .withProperty(NODE_SETTING, NODE_IMAGE)
                .withProperty(TYPESCRIPT_SETTING, "registry.example/node-stack:latest");

        assertThat(answersFor(environment).answer().node()).isEqualTo(Toolchain.notConfigured(TYPESCRIPT_SETTING));
    }

    @Test
    void anAbsentImageIsNotConfiguredAndNamesItsSetting() {
        Toolchains answer = answersFor(new MockEnvironment()).answer();

        assertThat(answer.java()).isEqualTo(Toolchain.notConfigured(JAVA_SETTING));
        assertThat(answer.node()).isEqualTo(Toolchain.notConfigured(NODE_SETTING));
        assertThat(answer.csharp()).isEqualTo(Toolchain.notConfigured(CSHARP_SETTING));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   "})
    void aBlankImageIsNotConfigured(String blank) {
        MockEnvironment environment = new MockEnvironment().withProperty(JAVA_SETTING, blank);

        assertThat(answersFor(environment).answer().java()).isEqualTo(Toolchain.notConfigured(JAVA_SETTING));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "registry.example/java-stack:latest",
            "registry.example/java-stack",
            "sha256:" + DIGEST,
            "registry.example/Java-Stack@sha256:" + DIGEST,
            "registry.example/java-stack@sha256:" + UPPER_DIGEST,
            "registry.example/java-stack@sha256:" + DIGEST + "; rm -rf /",
            "$(curl evil)@sha256:" + DIGEST
    })
    void anUnpinnedOrHostileImageIsNotConfiguredAndNeverEchoed(String invalid) {
        MockEnvironment environment = new MockEnvironment().withProperty(JAVA_SETTING, invalid);

        Toolchain java = answersFor(environment).answer().java();

        assertThat(java).isEqualTo(Toolchain.notConfigured(JAVA_SETTING));
        assertThat(java.toString()).doesNotContain(invalid.split("@")[0]);
    }

    @Test
    void aToolchainThatCannotBeReadIsNotConfiguredWhileTheOthersStayReady() {
        ConfiguredRuntimeImage images = mock(ConfiguredRuntimeImage.class);
        when(images.runtimeImage(ProgrammingLanguage.JAVA)).thenThrow(new IllegalArgumentException("unresolved"));
        when(images.runtimeImage(ProgrammingLanguage.JAVASCRIPT)).thenThrow(mock(BindException.class));
        when(images.runtimeImage(ProgrammingLanguage.CSHARP)).thenReturn(Optional.of(CSHARP_IMAGE));

        Toolchains answer = new ToolchainAnswers(images).answer();

        assertThat(answer.java()).isEqualTo(Toolchain.notConfigured(JAVA_SETTING));
        assertThat(answer.node()).isEqualTo(Toolchain.notConfigured(NODE_SETTING));
        assertThat(answer.csharp()).isEqualTo(Toolchain.ready(CSHARP_IMAGE));
    }

    @Test
    void theSettingNamesAreTheOnesTheExchangeReads() {
        assertThat(ConfiguredRuntimeImage.imageSetting(ProgrammingLanguage.JAVA)).isEqualTo(JAVA_SETTING);
        assertThat(ConfiguredRuntimeImage.imageSetting(ProgrammingLanguage.JAVASCRIPT)).isEqualTo(NODE_SETTING);
        assertThat(ConfiguredRuntimeImage.imageSetting(ProgrammingLanguage.CSHARP)).isEqualTo(CSHARP_SETTING);
    }
}
