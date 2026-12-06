package ar.edu.utn.frc.tup.p4.workspace.domain;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TemplateBaselineTest {

    private static final String TREE = "9fceb02d0ae598e95dc970b74767f19372d61af8";

    private static TemplateSnapshot snapshot(String treeSha) {
        return new TemplateSnapshot("commit", "org/base", treeSha, List.of(new WorkspaceFile("a", "b")));
    }

    @Test
    void matchesWhenTheTreeShasAreEqual() {
        assertThat(TemplateBaseline.matches(snapshot(TREE), TREE)).isTrue();
    }

    @Test
    void ignoresCaseAndSurroundingWhitespace() {
        assertThat(TemplateBaseline.matches(snapshot(TREE), "  " + TREE.toUpperCase() + " ")).isTrue();
    }

    @Test
    void doesNotMatchWhenTheTreesDiffer() {
        assertThat(TemplateBaseline.matches(snapshot(TREE), "0000000000000000000000000000000000000000")).isFalse();
    }

    @Test
    void neverMatchesWhenAnySideIsUnknown() {
        assertThat(TemplateBaseline.matches(null, TREE)).isFalse();
        assertThat(TemplateBaseline.matches(snapshot(null), TREE)).isFalse();
        assertThat(TemplateBaseline.matches(snapshot(" "), " ")).isFalse();
        assertThat(TemplateBaseline.matches(snapshot(TREE), null)).isFalse();
        assertThat(TemplateBaseline.matches(snapshot(TREE), "")).isFalse();
    }

    @Test
    void theSnapshotFileListIsImmutable() {
        List<WorkspaceFile> source = new ArrayList<>(List.of(new WorkspaceFile("a", "b")));
        TemplateSnapshot snapshot = new TemplateSnapshot("commit", "org/base", TREE, source);
        source.add(new WorkspaceFile("c", "d"));

        assertThat(snapshot.files()).hasSize(1);
        assertThatThrownBy(() -> snapshot.files().add(new WorkspaceFile("e", "f")))
                .isInstanceOf(UnsupportedOperationException.class);
    }
}
