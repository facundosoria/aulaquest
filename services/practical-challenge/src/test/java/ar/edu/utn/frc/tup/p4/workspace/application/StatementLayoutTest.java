package ar.edu.utn.frc.tup.p4.workspace.application;

import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class StatementLayoutTest {

    @Test
    void aTemplateWithoutConsignaKeepsTheStatementInTheChallengeRow() {
        List<WorkspaceFile> files = List.of(
                new WorkspaceFile("src/main/java/ar/edu/utn/Main.java", "class Main {}"),
                new WorkspaceFile("README.md", "# Challenge"));

        assertThat(StatementLayout.livesInRepository("", files)).isFalse();
    }

    @Test
    void theLegacyTemplateKeepsTheStatementInTheRepository() {
        List<WorkspaceFile> files = List.of(
                new WorkspaceFile("template/starter/Main.java", "class Main {}"),
                new WorkspaceFile("template/consigna.md", "Read two numbers"));

        assertThat(StatementLayout.livesInRepository("", files)).isTrue();
    }

    @Test
    void aConfiguredEditorRootOwnsTheStatementPath() {
        List<WorkspaceFile> files = List.of(
                new WorkspaceFile("template/consigna.md", "Read two numbers"));

        assertThat(StatementLayout.livesInRepository("template", files)).isTrue();
        assertThat(StatementLayout.livesInRepository("other", files)).isFalse();
    }
}
