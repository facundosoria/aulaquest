package ar.edu.utn.frc.tup.p4.workspace.application;

import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaScriptProjectLayout;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class InlineTemplateContentTest {

    private static final String MAIN = ChallengeTemplateContent.MAIN_SOURCE_FILE;

    private static final String README = ChallengeTemplateContent.README_FILE;

    private static final String KEY = "tests/answer-key.yml";

    private static final String SOURCE = "line 1\nline 2\nline 3\nline 4\n";

    private static final String BUG_KEY = """
            schema_version: 1
            type: BUG_HUNTING
            bugs:
              - id: b1
                lines: { from: 2, to: 3 }
            """;

    @Test
    void anInlineTemplateNeedsNeitherMavenNorHiddenTests() {
        List<WorkspaceFile> main = List.of(new WorkspaceFile(README, "# Find the bug"), new WorkspaceFile(MAIN, SOURCE));
        List<WorkspaceFile> hidden = List.of(new WorkspaceFile(KEY, BUG_KEY));

        assertThat(ChallengeTemplateContent.missing("", main, hidden, ChallengeType.BUG_HUNTING)).isEmpty();
    }

    @Test
    void reportsTheMissingReadmeKeyAndSource() {
        assertThat(ChallengeTemplateContent.missing("", List.of(), List.of(), ChallengeType.CODE_COMPLETION))
                .containsExactly(README, KEY, MAIN);
    }

    @Test
    void anInlineTemplateOfAnotherLanguageReadsTheSourceItsKeyNames() {
        String source = JavaScriptProjectLayout.INSTANCE.mainSource();
        List<WorkspaceFile> main = List.of(new WorkspaceFile(README, "# Find the bug"),
                new WorkspaceFile(source, SOURCE));
        List<WorkspaceFile> hidden = List.of(new WorkspaceFile(KEY, BUG_KEY + "source: " + source + "\n"));

        assertThat(ChallengeTemplateContent.missing("", main, hidden, ChallengeType.BUG_HUNTING,
                JavaScriptProjectLayout.INSTANCE)).isEmpty();
    }

    @Test
    void aKeyWithoutSourceReadsTheMainSourceOfTheLanguageNotJavas() {
        String source = JavaScriptProjectLayout.INSTANCE.mainSource();
        List<WorkspaceFile> hidden = List.of(new WorkspaceFile(KEY, BUG_KEY));

        assertThat(ChallengeTemplateContent.missing("", List.of(new WorkspaceFile(README, "# Find the bug"),
                new WorkspaceFile(source, SOURCE)), hidden, ChallengeType.BUG_HUNTING,
                JavaScriptProjectLayout.INSTANCE)).isEmpty();
        assertThat(ChallengeTemplateContent.missing("", List.of(new WorkspaceFile(README, "# Find the bug"),
                new WorkspaceFile(MAIN, SOURCE)), hidden, ChallengeType.BUG_HUNTING,
                JavaScriptProjectLayout.INSTANCE)).containsExactly(KEY + ": the source file " + source
                + " does not exist");
    }

    @Test
    void anSqlBugHuntingTemplateIsReadyWithTheSqlFileItsKeyNames() {
        List<WorkspaceFile> main = List.of(new WorkspaceFile(README, "# Find the bug"),
                new WorkspaceFile("query.sql", SOURCE));
        List<WorkspaceFile> hidden = List.of(new WorkspaceFile(KEY, BUG_KEY + "source: query.sql\n"));

        assertThat(ChallengeTemplateContent.missing("", main, hidden, ChallengeType.BUG_HUNTING)).isEmpty();
        assertThat(ChallengeTemplateContent.missing("", List.of(new WorkspaceFile(README, "# Find the bug")),
                hidden, ChallengeType.BUG_HUNTING)).containsExactly(KEY + ": the source file query.sql does not exist");
    }

    @Test
    void reportsTheMainSourceOfTheLanguageWhenThereIsNoKey() {
        assertThat(ChallengeTemplateContent.missing("", List.of(), List.of(), ChallengeType.CODE_COMPLETION,
                JavaScriptProjectLayout.INSTANCE)).containsExactly(README, KEY,
                JavaScriptProjectLayout.INSTANCE.mainSource());
    }

    @Test
    void reportsAnswerKeyProblemsPrefixedWithItsPath() {
        List<WorkspaceFile> main = List.of(new WorkspaceFile(README, "# Find the bug"), new WorkspaceFile(MAIN, "one line"));
        List<WorkspaceFile> hidden = List.of(new WorkspaceFile(KEY, BUG_KEY));

        assertThat(ChallengeTemplateContent.missing("", main, hidden, ChallengeType.BUG_HUNTING))
                .containsExactly(KEY + ": bug b1 lines 2-3 are outside the source (1-1)");
        assertThat(ChallengeTemplateContent.missing("", main, List.of(new WorkspaceFile(KEY, "schema_version: 1")),
                ChallengeType.BUG_HUNTING)).containsExactly(KEY + ": type is required");
    }

    @Test
    void findsTheKeyUnderTheEditorRootWhileItIsBeingSaved() {
        List<WorkspaceFile> main = List.of(new WorkspaceFile("root/" + README, "# Find the bug"),
                new WorkspaceFile("root/" + MAIN, SOURCE), new WorkspaceFile("root/" + KEY, BUG_KEY));

        assertThat(ChallengeTemplateContent.missing("root", main, List.of(), ChallengeType.BUG_HUNTING)).isEmpty();
        assertThat(InlineTemplateContent.answerKeyContent("root", main, List.of())).contains(BUG_KEY);
    }

    @Test
    void keepsTheWorkspaceRulesForWorkspaceTypesAndUnknownTypes() {
        List<WorkspaceFile> main = List.of(new WorkspaceFile(README, "# Sum"), new WorkspaceFile(MAIN, SOURCE));

        assertThat(ChallengeTemplateContent.missing("", main, List.of(), ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS))
                .isEqualTo(ChallengeTemplateContent.missing("", main, List.of()));
        assertThat(ChallengeTemplateContent.missing("", main, List.of(), (ChallengeType) null))
                .isEqualTo(ChallengeTemplateContent.missing("", main, List.of()));
    }

    private static final String SQL_KEY = """
            schema_version: 1
            type: SQL_QUERY
            kind: QUERY
            schema: "CREATE TABLE t (a INT)"
            datasets:
              - { id: visible, seed: "INSERT INTO t VALUES (1)" }
            reference: "SELECT a FROM t"
            """;

    @Test
    void anSqlTemplateNeedsOnlyTheReadmeAndAValidKeyBecauseTheStarterIsOptional() {
        List<WorkspaceFile> main = List.of(new WorkspaceFile(README, "# Query the table"));
        List<WorkspaceFile> hidden = List.of(new WorkspaceFile(KEY, SQL_KEY));

        assertThat(ChallengeTemplateContent.missing("", main, hidden, ChallengeType.SQL_QUERY)).isEmpty();
        assertThat(ChallengeTemplateContent.missing("", List.of(), List.of(), ChallengeType.SQL_QUERY))
                .containsExactly(README, KEY);
    }

    @Test
    void reportsTheProblemsOfAnSqlKeyPrefixedWithItsPath() {
        List<WorkspaceFile> main = List.of(new WorkspaceFile(README, "# Query the table"));
        String broken = SQL_KEY.replace("SELECT a FROM t", "DROP TABLE t");

        assertThat(ChallengeTemplateContent.missing("", main, List.of(new WorkspaceFile(KEY, broken)),
                ChallengeType.SQL_QUERY)).singleElement().asString().startsWith(KEY + ": reference: ");
    }
}
