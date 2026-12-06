package ar.edu.utn.frc.tup.p4.composition.application;

import ar.edu.utn.frc.tup.p4.composition.application.ComponentScaffoldPlanner.Chosen;
import ar.edu.utn.frc.tup.p4.composition.application.ComponentScaffoldPlanner.PlanContext;
import ar.edu.utn.frc.tup.p4.composition.application.ComponentScaffoldPlanner.ScaffoldIntent;
import ar.edu.utn.frc.tup.p4.composition.application.ComponentScaffoldPlanner.ScaffoldProposal;
import ar.edu.utn.frc.tup.p4.composition.application.ComponentTemplateSources.TemplateSource;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionLimits;
import ar.edu.utn.frc.tup.p4.composition.domain.ExecutionMode;
import ar.edu.utn.frc.tup.p4.enums.ExecutionFunction;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A console backend gets a console stack only when it runs a language other than the challenge's: in a challenge of
 * its own language the job profile already grades it, and naming a stack would make {@code component_stacks} travel.
 */
class ComponentScaffoldConsoleStackTest {

    private static final String SHA = "adf8a365d58dfd577eb287cebcd34d536cfd3e3f";

    private static final TemplateSource TEMPLATE = TemplateSource.of("Org/base-template", SHA, "");

    private static final Set<String> PATHS = Set.of(".tpi/composition.json", "pom.xml", "src/main/java/Main.java",
            "frontend/package.json");

    private static ScaffoldProposal scripts(String technology, String challengeTechnology) {
        ScaffoldIntent intent = new ScaffoldIntent(technology, ExecutionFunction.BACKEND, "scripts",
                "components/scripts");
        return new ComponentScaffoldPlanner(new CompositionLimits(6)).plan(new PlanContext(intent,
                CompositionParserTest.fixture("java-angular-v1-isomorphic.json"), PATHS,
                new Chosen(runtimeOf(technology), ExecutionMode.CONSOLE), TEMPLATE,
                () -> List.of(new WorkspaceFile("pom.xml", "<project/>")), List.of("pom.xml"),
                document -> List.of(), null, null, challengeTechnology));
    }

    private static String runtimeOf(String technology) {
        return switch (technology) {
            case "java" -> "java";
            case "csharp" -> "dotnet";
            default -> "node";
        };
    }

    private static String stackOfScripts(ScaffoldProposal proposal) {
        assertThat(proposal.proposed()).as(proposal.diagnostics().toString()).isTrue();
        CompositionDocument document = CompositionParser.parsePublic(proposal.files().get(0).content()
                .getBytes(StandardCharsets.UTF_8)).document();
        return document.components().stream().filter(item -> "scripts".equals(item.id())).findFirst()
                .orElseThrow().stackId();
    }

    @Test
    void aScriptConsoleBackendOfAnotherLanguageThanTheChallengeGetsItsConsoleStack() {
        assertThat(stackOfScripts(scripts("javascript", "java"))).isEqualTo("javascript-console");
        assertThat(stackOfScripts(scripts("typescript", "java"))).isEqualTo("typescript-console");
    }

    @Test
    void aScriptConsoleBackendOfTheLanguageOfTheChallengeStaysWithoutAStack() {
        assertThat(stackOfScripts(scripts("javascript", "javascript"))).isNull();
        assertThat(stackOfScripts(scripts("typescript", "typescript"))).isNull();
    }

    @Test
    void theStackIsStillNamedWhenTheLanguageOfTheChallengeIsNotKnown() {
        assertThat(stackOfScripts(scripts("javascript", null))).isEqualTo("javascript-console");
    }

    @Test
    void aJavaConsoleBackendOfAJavaChallengeStaysWithoutAStack() {
        assertThat(stackOfScripts(scripts("java", "java"))).isNull();
    }

    @Test
    void aJavaOrCsharpConsoleBackendOfAnotherLanguageGetsItsConsoleStack() {
        assertThat(stackOfScripts(scripts("java", "csharp"))).isEqualTo("java-console");
        assertThat(stackOfScripts(scripts("csharp", "java"))).isEqualTo("csharp-console");
        assertThat(stackOfScripts(scripts("csharp", "csharp"))).isNull();
    }
}
