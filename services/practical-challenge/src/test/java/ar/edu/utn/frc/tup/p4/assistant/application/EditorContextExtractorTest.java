package ar.edu.utn.frc.tup.p4.assistant.application;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** The editor block of an assistant message is told apart from the question the student typed. */
class EditorContextExtractorTest {

    private static final String PATH = "components/api/src/Exercise/Students/StudentService.cs";

    private static String editorMessage(String tail) {
        StringBuilder file = new StringBuilder();
        for (int line = 1; line <= 42; line++) {
            file.append("line ").append(line).append(" of the file\n");
        }
        return "[Active file in the editor: " + PATH + ", line 22]\n"
                + "[Other files in components/api/src/Exercise/Students/: a.cs, b.cs, c.cs, d.cs, e.cs]\n"
                + "[Content of " + PATH + ", lines 1-42; use it as the context of apply_patch:]\n"
                + "```\n" + file + "```\n" + tail;
    }

    @Test
    void splitsTheEditorBlockFromTheQuestion() {
        var split = EditorContextExtractor.split(editorMessage("levanta el backend"));

        assertThat(split.question()).isEqualTo("levanta el backend");
        assertThat(split.context().activePath()).isEqualTo(PATH);
        assertThat(split.context().line()).isEqualTo(22);
        assertThat(split.context().neighbourFiles()).isEqualTo(5);
        assertThat(split.context().contentLines()).isEqualTo(42);
        assertThat(split.context().contentSha256()).matches("[0-9a-f]{64}");
    }

    @Test
    void keepsAPlainQuestionUntouched() {
        var split = EditorContextExtractor.split("hace una clase if else");

        assertThat(split.question()).isEqualTo("hace una clase if else");
        assertThat(split.context()).isNull();
    }

    @Test
    void doesNotTakeTheStudentsOwnBracketsForContext() {
        var split = EditorContextExtractor.split("[1,2,3] no ordena");

        assertThat(split.question()).isEqualTo("[1,2,3] no ordena");
        assertThat(split.context()).isNull();
    }

    @Test
    void toleratesATruncatedBlock() {
        String cut = editorMessage("x");
        cut = cut.substring(0, cut.indexOf("line 30"));

        var split = EditorContextExtractor.split(cut);

        assertThat(split.question()).isEmpty();
        assertThat(split.context().activePath()).isEqualTo(PATH);
        assertThat(split.context().contentSha256()).isNull();
    }

    @Test
    void readsABlockWithoutLineNumberOrFileText() {
        var split = EditorContextExtractor.split("[Active file in the editor: src/Main.java]\nexplicame esto");

        assertThat(split.question()).isEqualTo("explicame esto");
        assertThat(split.context().line()).isNull();
        assertThat(split.context().neighbourFiles()).isZero();
        assertThat(split.context().contentLines()).isNull();
    }

    @Test
    void readsAContentOnlyBlockAndAnEmptyFence() {
        var split = EditorContextExtractor.split("[Content of src/A.java, lines 1-1; use it:]\n```\n```\nq");

        assertThat(split.question()).isEqualTo("q");
        assertThat(split.context().activePath()).isEqualTo("src/A.java");
        assertThat(split.context().contentLines()).isZero();
    }

    @Test
    void treatsANullMessageAsEmpty() {
        assertThat(EditorContextExtractor.split(null).question()).isEmpty();
    }
}
