package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.ChallengeEnvironmentPort;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKindPort;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity;
import ar.edu.utn.frc.tup.p4.entities.LanguageEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.entities.ProfileEntity;
import ar.edu.utn.frc.tup.p4.enums.ExecutionFunction;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullSource;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.JsonNode;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Offline contract fixtures, not proof that a Desktop server or Sandbox executes the challenge. */
class StandaloneJavascriptStackTest {

    private static final String JS = "app.assessment.stack.languages.javascript.";

    private static final String IMAGE = "node@sha256:"
            + "7c73e7304a117d6d3a2419d559f293929866a8c8d5d9d76887e02410aabad8a5";

    @Test
    void unknownFunctionCannotBecomeLegacyPreview() {
        assertThatThrownBy(() -> JsonMapper.builder().build().readValue("\"HTTP_API\"", ExecutionFunction.class))
                .hasMessageContaining("HTTP_API");
    }

    @ParameterizedTest
    @EnumSource(ExecutionFunction.class)
    @NullSource
    void persistedFunctionSelectsPreviewWithoutChangingRuntime(ExecutionFunction function) throws Exception {
        var language = LanguageEntity.builder().name("JAVASCRIPT").build();
        var profile = ProfileEntity.builder().language(language).build();
        var type = ChallengeTypeEntity.builder().profile(profile).build();
        var challenge = PracticalChallengeEntity.builder().challengeType(type).executionFunction(function).build();
        var attempt = AttemptEntity.builder().practicalChallenge(challenge).build();
        String name = function == null ? "legacy" : function.name().toLowerCase(java.util.Locale.ROOT);
        JsonMapper mapper = JsonMapper.builder().build();
        String fixture;
        try (var input = getClass().getResourceAsStream("/assessment/session/stack-javascript-" + name + ".json")) {
            assertThat(input).isNotNull();
            fixture = new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
        var expected = mapper.readTree(fixture);
        // An unrelated frontend declaration and Java config must not select a composed runtime or a preview.
        for (FrontendKind kind : FrontendKind.values()) {
            new ApplicationContextRunner().withUserConfiguration(ConfiguredChallengeEnvironmentAdapter.class)
                    .withBean(FrontendKindPort.class, () -> ignored -> kind)
                    .withPropertyValues("app.assessment.stack.toolchain-alias=maven",
                            "app.assessment.stack.image=maven@sha256:" + "a".repeat(64),
                            JS + "toolchain-alias=node", JS + "image=" + IMAGE)
                    .run(context -> assertThat(mapper.<JsonNode>valueToTree(context.getBean(ChallengeEnvironmentPort.class)
                            .stackOf(attempt))).isEqualTo(expected));
        }
    }
}
