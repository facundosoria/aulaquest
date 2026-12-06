package ar.edu.utn.frc.tup.p4.workspace.validation.application;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import ar.edu.utn.frc.tup.p4.workspace.domain.GitTreeEntry;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateTree;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.ValidationLimits;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Which template blobs are read, and in which order, under the read caps. */
class BlobSelectionTest {

    private static final int MAX_READ_BYTES = 10_000;

    @Test
    void readsOnlyRegularBlobsThatHaveAShaAndFitTheReadBound() {
        TemplateTree tree = tree(
                blob("ok.java", 100L),
                new GitTreeEntry("link.java", "120000", "blob", 10L, "sha"),
                new GitTreeEntry("sub", "160000", "commit", null, "sha"),
                new GitTreeEntry("dir", "040000", "tree", null, "sha"),
                new GitTreeEntry("nosha.java", "100644", "blob", 10L, null),
                blob("edge.java", (long) MAX_READ_BYTES),
                blob("over.java", MAX_READ_BYTES + 1L));

        assertEquals(List.of("ok.java", "edge.java"), paths(select(tree, 50)));
    }

    @Test
    void readsAnUnknownSizeOnlyWhenTheFileIsADescriptor() {
        TemplateTree tree = tree(blob("Main.java", null), blob("pom.xml", null));

        assertEquals(List.of("pom.xml"), paths(select(tree, 50)));
    }

    @Test
    void picksPriorityFilesBeforeTinyOnesBeforeSortedTextFilesAndSkipsTheRest() {
        TemplateTree tree = tree(
                blob("big.txt", 5_000L),
                blob("small.txt", 600L),
                blob("tiny-b.bin", 20L),
                blob("tiny-a.bin", 10L),
                blob("edge-tiny.bin", 512L),
                blob("edge-over.bin", 513L),
                blob("pom.xml", 9_000L),
                blob(".env", 9_500L),
                blob("id_rsa", 9_900L));

        assertEquals(List.of("pom.xml", ".env", "id_rsa", "tiny-a.bin", "tiny-b.bin", "edge-tiny.bin",
                "small.txt", "big.txt"), paths(select(tree, 50)));
    }

    @Test
    void takesCompositionAndEvaluationFilesAtAnyDepthAsPriorityButNotLookalikes() {
        TemplateTree tree = tree(
                blob(".tpi/composition.json", 9_000L),
                blob("sub/.tpi/composition.json", 8_000L),
                blob("tests/composition-evaluation.json", 7_000L),
                blob("x/tests/composition-evaluation.json", 6_000L));

        assertEquals(4, select(tree, 50).size());
        TemplateTree lookalikes = tree(
                blob("x.tpi/composition.json", 9_000L),
                blob("mytests/composition-evaluation.json", 9_000L),
                blob("tiny.bin", 5L));
        assertEquals(List.of("tiny.bin"), paths(select(lookalikes, 1)));
    }

    @Test
    void respectsTheBlobReadCapExactly() {
        TemplateTree tree = tree(blob("a.bin", 1L), blob("b.bin", 2L), blob("c.bin", 3L));

        assertEquals(0, select(tree, 0).size());
        assertEquals(List.of("a.bin"), paths(select(tree, 1)));
        assertEquals(List.of("a.bin", "b.bin"), paths(select(tree, 2)));
        assertEquals(3, select(tree, 3).size());
    }

    @Test
    void keepsTheTreeOfEachChosenBlob() {
        TemplateTree main = new TemplateTree(TemplateTree.MAIN, "c1", List.of(blob("pom.xml", 100L)));
        TemplateTree tests = new TemplateTree(TemplateTree.TESTS, "c2", List.of(blob("grading.yml", 100L)));

        List<BlobSelection.Candidate> chosen = BlobSelection.select(List.of(main, tests), limits(50));

        assertEquals(List.of(TemplateTree.MAIN, TemplateTree.TESTS),
                chosen.stream().map(candidate -> candidate.tree().branch()).toList());
    }

    private static List<BlobSelection.Candidate> select(TemplateTree tree, int cap) {
        return BlobSelection.select(List.of(tree), limits(cap));
    }

    private static List<String> paths(List<BlobSelection.Candidate> chosen) {
        return chosen.stream().map(candidate -> candidate.entry().path()).toList();
    }

    private static TemplateTree tree(GitTreeEntry... entries) {
        return new TemplateTree(TemplateTree.MAIN, "commit", List.of(entries));
    }

    private static GitTreeEntry blob(String path, Long size) {
        return new GitTreeEntry(path, "100644", "blob", size, "sha-" + path);
    }

    private static ValidationLimits limits(int maxBlobReads) {
        return new ValidationLimits(1000, 1_000_000L, 10_000_000L, 10, 200, 100, maxBlobReads, MAX_READ_BYTES,
                1000L, Set.of(), Set.of());
    }
}
