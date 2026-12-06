package ar.edu.utn.frc.tup.p4.sql.git;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.workspace.domain.GitTreeEntry;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;

import org.junit.jupiter.api.Test;

import java.util.List;

class SqlAnswerBlobPolicyTest {

    private static final String PATH = "solution.sql";

    private static final int LIMIT = 200;

    private static SqlAnswerRead read(String content) {
        return SqlAnswerBlobPolicy.read(List.of(new WorkspaceFile("README.md", "# x"),
                new WorkspaceFile(PATH, content)), List.of(), PATH, LIMIT);
    }

    @Test
    void aReadableFileInsideTheLimitIsTheAnswerWithTheIdGitGivesItsBlob() {
        SqlAnswerRead answer = read("hello\n");

        assertThat(answer.outcome()).isEqualTo(SqlAnswerOutcome.PRESENT);
        assertThat(answer.script()).isEqualTo("hello\n");
        // git hash-object de un archivo con "hello\n"
        assertThat(answer.blobSha()).isEqualTo("ce013625030ba8dba906f756967f9e9ca394464a");
    }

    private static SqlAnswerRead readEntry(String mode, String type) {
        return SqlAnswerBlobPolicy.read(List.of(new WorkspaceFile(PATH, "../../etc/passwd")),
                List.of(new GitTreeEntry("README.md", "100644", "blob", 3L, "aaa"),
                        new GitTreeEntry(PATH, mode, type, 16L, "bbb")), PATH, LIMIT);
    }

    @Test
    void aSymlinkAtTheAnswerPathIsNotFollowedAndGradesAsEmpty() {
        assertThat(readEntry(GitTreeEntry.MODE_SYMLINK, "blob"))
                .isEqualTo(SqlAnswerRead.unusable(SqlAnswerOutcome.SYMLINK));
    }

    @Test
    void aSubmoduleAtTheAnswerPathIsNotReadAndGradesAsEmpty() {
        assertThat(readEntry(GitTreeEntry.MODE_SUBMODULE, "commit"))
                .isEqualTo(SqlAnswerRead.unusable(SqlAnswerOutcome.SUBMODULE));
    }

    @Test
    void aRegularFileOrAnExecutableFileIsReadAsBefore() {
        assertThat(readEntry("100644", "blob").outcome()).isEqualTo(SqlAnswerOutcome.PRESENT);
        assertThat(readEntry("100755", "blob").outcome()).isEqualTo(SqlAnswerOutcome.PRESENT);
    }

    @Test
    void aSymlinkElsewhereInTheTreeDoesNotAffectTheAnswer() {
        SqlAnswerRead answer = SqlAnswerBlobPolicy.read(List.of(new WorkspaceFile(PATH, "select 1")),
                List.of(new GitTreeEntry("link", GitTreeEntry.MODE_SYMLINK, "blob", 5L, "ccc"),
                        new GitTreeEntry("other/" + PATH, GitTreeEntry.MODE_SYMLINK, "blob", 5L, "ddd")), PATH, LIMIT);

        assertThat(answer.outcome()).isEqualTo(SqlAnswerOutcome.PRESENT);
    }

    @Test
    void anEmptyFileIsPresentAndEmpty() {
        SqlAnswerRead answer = read("");

        assertThat(answer.outcome()).isEqualTo(SqlAnswerOutcome.PRESENT);
        assertThat(answer.script()).isEmpty();
        assertThat(answer.blobSha()).isEqualTo("e69de29bb2d1d6434b8b29ae775ad8c2e48c5391");
    }

    @Test
    void aFileThatIsNotThereIsMissing() {
        SqlAnswerRead answer = SqlAnswerBlobPolicy.read(List.of(new WorkspaceFile("README.md", "# x")), List.of(), PATH,
                LIMIT);

        assertThat(answer).isEqualTo(SqlAnswerRead.unusable(SqlAnswerOutcome.MISSING));
        assertThat(SqlAnswerBlobPolicy.read(List.of(), List.of(), PATH, LIMIT).outcome()).isEqualTo(SqlAnswerOutcome.MISSING);
    }

    @Test
    void thePathIsExactSoAnotherFileWithTheSameNameDoesNotCount() {
        SqlAnswerRead answer = SqlAnswerBlobPolicy.read(List.of(new WorkspaceFile("other/" + PATH, "select 1")), List.of(), PATH,
                LIMIT);

        assertThat(answer.outcome()).isEqualTo(SqlAnswerOutcome.MISSING);
    }

    @Test
    void aFileOverTheLimitIsTooLargeAndGradesAsEmpty() {
        SqlAnswerRead answer = read("x".repeat(LIMIT + 1));

        assertThat(answer).isEqualTo(SqlAnswerRead.unusable(SqlAnswerOutcome.TOO_LARGE));
        assertThat(read("x".repeat(LIMIT)).outcome()).isEqualTo(SqlAnswerOutcome.PRESENT);
    }

    @Test
    void binaryOrBadlyEncodedTextIsNotText() {
        assertThat(read("select\0 1").outcome()).isEqualTo(SqlAnswerOutcome.NOT_TEXT);
        assertThat(read("select �").outcome()).isEqualTo(SqlAnswerOutcome.NOT_TEXT);
    }

    @Test
    void aGitLfsPointerIsNotTheScript() {
        SqlAnswerRead answer = read("version https://git-lfs.github.com/spec/v1\noid sha256:abc\nsize 12\n");

        assertThat(answer.outcome()).isEqualTo(SqlAnswerOutcome.LFS_POINTER);
        assertThat(answer.script()).isEmpty();
    }
}
