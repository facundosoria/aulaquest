package ar.edu.utn.frc.tup.p4.composition.domain;

import ar.edu.utn.frc.tup.p4.composition.application.CompositionParser;
import ar.edu.utn.frc.tup.p4.composition.application.ComponentScaffoldPlanner;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument.Component;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CompositionStackIdTest {

    private static final String SINGLE = """
            {"composition_version": 2, "catalog_version": 1, "components": [
              {"id": "api", "technology_id": "java", "runtime_ref": "java", "function": "BACKEND",
               "mode": "HTTP_SERVICE", "root": ".",
               "tasks": [{"id": "run", "kind": "RUN"}, {"id": "test", "kind": "TEST"}],
               "depends_on": [], "tests": []STACK}
            ]}
            """;

    private static String with(String stackMember) {
        return SINGLE.replace("STACK", stackMember);
    }

    private static CompositionDocument parse(String text) {
        return CompositionParser.parsePublic(text.getBytes(StandardCharsets.UTF_8)).document();
    }

    private static List<String> codes(CompositionDocument document) {
        return CompositionValidator.validate(document, new CompositionLimits(6)).stream()
                .map(CompositionDiagnostic::code).toList();
    }

    @Test
    void stackIdIsAnOptionalStringMemberOfTheComponent() {
        assertThat(parse(with("")).components().get(0).stackId()).isNull();
        assertThat(parse(with(", \"stack_id\": \"spring-boot\"")).components().get(0).stackId())
                .isEqualTo("spring-boot");
    }

    @Test
    void stackIdIsNotCoercedAndTheOtherUnknownMembersAreStillRefused() {
        assertThatThrownBy(() -> parse(with(", \"stack_id\": 5"))).isInstanceOf(InvalidCompositionException.class);
        assertThatThrownBy(() -> parse(with(", \"stackId\": \"spring-boot\"")))
                .isInstanceOf(InvalidCompositionException.class);
        assertThatThrownBy(() -> parse(with(", \"framework\": \"spring_boot\"")))
                .isInstanceOf(InvalidCompositionException.class);
    }

    @Test
    void theMemberIsWrittenOnlyWhenPresent() {
        assertThat(ComponentScaffoldPlanner.write(parse(with("")))).doesNotContain("stack_id");
        assertThat(ComponentScaffoldPlanner.write(parse(with(", \"stack_id\": \"spring-boot\""))))
                .contains("\"stack_id\" : \"spring-boot\"");
    }

    @Test
    void theFormatOfAStackIdIsValidatedByThePureValidator() {
        assertThat(codes(parse(with(", \"stack_id\": \"spring-boot-jpa-h2\"")))).isEmpty();
        for (String bad : List.of("", "Spring", "spring boot", "-spring", "spring-", "a", "../x", "x".repeat(60))) {
            assertThat(codes(parse(with(", \"stack_id\": \"" + bad + "\""))))
                    .as(bad).containsExactly("STACK_ID_INVALID");
        }
    }

    @Test
    void aCompositionWithAStackIdIsNeverProjectedOntoVersionOneScalars() {
        V1Projection plain = V1Projection.of(parse(with("")));
        V1Projection stacked = V1Projection.of(parse(with(", \"stack_id\": \"spring-boot\"")));

        assertThat(plain.compatible()).isFalse();
        assertThat(stacked.compatible()).isFalse();
        assertThat(stacked.language()).isNull();
        assertThat(stacked.frontendKind()).isNull();
        assertThat(stacked.executionFunction()).isNull();
        assertThat(stacked.reason()).contains("stack_id");
    }

    @Test
    void aComponentBuiltWithoutAStackIdHasNone() {
        Component legacy = new Component("api", "java", "java", null, null, ".", List.of(), List.of(), List.of(), null, null);

        assertThat(legacy.stackId()).isNull();
    }
}
