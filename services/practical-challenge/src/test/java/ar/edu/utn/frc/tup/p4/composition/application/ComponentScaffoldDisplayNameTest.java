package ar.edu.utn.frc.tup.p4.composition.application;

import ar.edu.utn.frc.tup.p4.composition.application.ComponentScaffoldPlanner.Chosen;
import ar.edu.utn.frc.tup.p4.composition.application.ComponentScaffoldPlanner.ScaffoldDiagnostic;
import ar.edu.utn.frc.tup.p4.composition.application.ComponentScaffoldPlanner.ScaffoldIntent;
import ar.edu.utn.frc.tup.p4.composition.application.ComponentScaffoldPlanner.ScaffoldProposal;
import ar.edu.utn.frc.tup.p4.composition.application.ComponentTemplateSources.TemplateSource;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionLimits;
import ar.edu.utn.frc.tup.p4.composition.domain.ExecutionMode;
import ar.edu.utn.frc.tup.p4.composition.web.ScaffoldPreviewRequest;
import ar.edu.utn.frc.tup.p4.enums.ExecutionFunction;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;

import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/** The optional display name typed in the scaffold dialog reaches the proposed composition, and only then. */
class ComponentScaffoldDisplayNameTest {

    private static final String SHA = "adf8a365d58dfd577eb287cebcd34d536cfd3e3f";
    private static final TemplateSource JAVA = TemplateSource.of("Org/base-template", SHA, "");
    private static final Chosen BACKEND = new Chosen("java", ExecutionMode.CONSOLE);
    private static final Set<String> PATHS = Set.of(".tpi/composition.json", "pom.xml", "src/main/java/Main.java",
            "frontend/package.json");

    private static String draft() {
        return CompositionParserTest.fixture("java-angular-v1-isomorphic.json");
    }

    private static ScaffoldProposal plan(String displayName, String composition) {
        ScaffoldIntent intent = new ScaffoldIntent("java", ExecutionFunction.BACKEND, "api-2", "components/api-2",
                false, null, displayName);
        return new ComponentScaffoldPlanner(new CompositionLimits(6)).plan(intent, composition, PATHS, BACKEND, JAVA,
                () -> List.of(new WorkspaceFile("pom.xml", "<project/>")), List.of("pom.xml"));
    }

    private static CompositionDocument composition(ScaffoldProposal proposal) {
        return CompositionParser.parsePublic(proposal.files().get(0).content().getBytes(StandardCharsets.UTF_8))
                .document();
    }

    @Test
    void aTypedNameIsWrittenOnTheNewComponentAndOnlyOnIt() {
        ScaffoldProposal proposal = plan("  Orders API ", draft());

        assertThat(proposal.proposed()).isTrue();
        List<CompositionDocument.Component> components = composition(proposal).components();
        assertThat(components.get(components.size() - 1).displayName()).isEqualTo("Orders API");
        assertThat(components.subList(0, components.size() - 1)).allSatisfy(component ->
                assertThat(component.displayName()).isNull());
        assertThat(proposal.files().get(0).content()).contains("\"display_name\" : \"Orders API\"")
                .doesNotContain("\"display_name\" : null");
    }

    @Test
    void withoutANameTheProposedFilesAreExactlyTheOnesOfAnIntentThatNeverHadTheMember() {
        ScaffoldProposal legacy = new ComponentScaffoldPlanner(new CompositionLimits(6)).plan(
                new ScaffoldIntent("java", ExecutionFunction.BACKEND, "api-2", "components/api-2"), draft(), PATHS,
                BACKEND, JAVA, () -> List.of(new WorkspaceFile("pom.xml", "<project/>")), List.of("pom.xml"));

        assertThat(plan(null, draft()).files()).isEqualTo(legacy.files());
        assertThat(plan("   ", draft()).files()).isEqualTo(legacy.files());
        assertThat(plan("", draft()).files()).isEqualTo(legacy.files());
        assertThat(legacy.files().get(0).content()).doesNotContain("display_name");
    }

    @Test
    void aTooLongNameOrOneWithControlCharactersIsRefusedOnTheDisplayNameField() {
        for (String name : List.of("n".repeat(61), "two\nlines", "tab\there")) {
            ScaffoldProposal proposal = plan(name, draft());

            assertThat(proposal.proposed()).isFalse();
            assertThat(proposal.diagnostics()).extracting(ScaffoldDiagnostic::code, ScaffoldDiagnostic::field)
                    .containsExactly(org.assertj.core.groups.Tuple.tuple("DISPLAY_NAME_INVALID", "display_name"));
        }
    }

    @Test
    void aNameAlreadyInTheDraftSurvivesWhenAnotherComponentIsAdded() {
        String named = draft().replaceFirst("\"id\": \"api\",", "\"id\": \"api\", \"display_name\": \"Main API\",");
        ScaffoldProposal proposal = plan("Second", named);

        assertThat(proposal.proposed()).isTrue();
        List<CompositionDocument.Component> components = composition(proposal).components();
        assertThat(components.get(0).displayName()).isEqualTo("Main API");
        assertThat(components.get(components.size() - 1).displayName()).isEqualTo("Second");
    }

    @Test
    void theRequestReadsDisplayNameInSnakeCaseAndKeepsOldRequestsWorking() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        ScaffoldPreviewRequest.Intent with = mapper.readValue(
                "{\"technology_id\":\"java\",\"function\":\"BACKEND\",\"name\":\"api-2\","
                        + "\"root_path\":\"components/api-2\",\"display_name\":\"Orders\"}",
                ScaffoldPreviewRequest.Intent.class);
        ScaffoldPreviewRequest.Intent without = mapper.readValue(
                "{\"technology_id\":\"java\",\"function\":\"BACKEND\",\"name\":\"api-2\","
                        + "\"root_path\":\"components/api-2\"}", ScaffoldPreviewRequest.Intent.class);

        assertThat(with.displayName()).isEqualTo("Orders");
        assertThat(without.displayName()).isNull();
        assertThat(new ScaffoldPreviewRequest.Intent("java", "BACKEND", "api-2", "components/api-2"))
                .isEqualTo(without);
    }
}
