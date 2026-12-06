package ar.edu.utn.frc.tup.p4.refactoring.domain;

import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaProjectLayout;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class RefactoringSourceSetTest {

    @Test
    void aProductionSourceChangesTheStarterIdentity() {
        assertThat(RefactoringSourceSet.changesIdentity(JavaProjectLayout.INSTANCE,
                List.of("src/main/java/Main.java"))).isTrue();
    }

    @Test
    void testsStatementAndReadmeDoNotChangeTheStarterIdentity() {
        assertThat(RefactoringSourceSet.changesIdentity(JavaProjectLayout.INSTANCE,
                List.of("src/test/java/MainTest.java", "tests/HiddenTest.java",
                        "consigna.md", "README.md"))).isFalse();
    }

    @Test
    void identicalIdentityContentDoesNotChangeTheStarter() {
        List<WorkspaceFile> source = List.of(file("src/main/java/Main.java", "class Main {}"));
        List<WorkspaceFile> saved = List.of(
                file("src/main/java/Main.java", "class Main {}"),
                file("consigna.md", "new statement"));

        assertThat(RefactoringSourceSet.identityChanged(JavaProjectLayout.INSTANCE, source, saved)).isFalse();
    }

    @Test
    void changedAddedAndDeletedSourceFilesChangeTheStarter() {
        List<WorkspaceFile> source = List.of(file("src/main/java/Main.java", "class Main {}"));
        List<WorkspaceFile> changed = List.of(file("src/main/java/Main.java", "class Main { int x; }"));
        List<WorkspaceFile> added = List.of(
                file("src/main/java/Main.java", "class Main {}"),
                file("src/main/java/Extra.java", "class Extra {}"));
        List<WorkspaceFile> deleted = List.of();

        assertThat(RefactoringSourceSet.identityChanged(JavaProjectLayout.INSTANCE, source, changed)).isTrue();
        assertThat(RefactoringSourceSet.identityChanged(JavaProjectLayout.INSTANCE, source, added)).isTrue();
        assertThat(RefactoringSourceSet.identityChanged(JavaProjectLayout.INSTANCE, source, deleted)).isTrue();
    }

    private static WorkspaceFile file(String path, String content) {
        return new WorkspaceFile(path, content);
    }
}
