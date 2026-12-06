package ar.edu.utn.frc.tup.p4.vpcr.diff;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ReviewDiffServiceTest {
    private final ReviewDiffService service = new ReviewDiffService();

    @Test
    void unchangedHasNoHunks() {
        FileDiff result = service.diff(new DiffInput("src/Main.java", "one\n", "one\n"));
        assertEquals(DiffStatus.UNCHANGED, result.status());
        assertEquals(List.of(), result.hunks());
    }

    @Test
    void usesThreeLinesOfContextAndNumbersBothSides() {
        String oldText = "1\n2\n3\n4\n5\n6\n7\n8\n";
        String newText = "1\n2\n3\nX\n5\n6\n7\n8\n";
        Hunk hunk = service.diff(new DiffInput("a.txt", oldText, newText)).hunks().getFirst();
        assertEquals(1, hunk.oldStart());
        assertEquals(8, hunk.lines().size());
        assertEquals(DiffLineType.DELETE, hunk.lines().get(3).type());
        assertEquals(4, hunk.lines().get(3).oldLine());
        assertEquals(DiffLineType.ADD, hunk.lines().get(4).type());
        assertEquals(4, hunk.lines().get(4).newLine());
    }

    @Test
    void nullSideMeansAddedOrDeletedAndBothNullIsInvalid() {
        assertEquals(DiffStatus.ADDED, service.diff(new DiffInput("a", null, "x")).status());
        assertEquals(DiffStatus.DELETED, service.diff(new DiffInput("b", "x", null)).status());
        assertThrows(IllegalArgumentException.class, () -> service.diff(new DiffInput("c", null, null)));
    }

    @Test
    void normalizesCrLfAndCrAndReportsMissingFinalNewline() {
        FileDiff result = service.diff(new DiffInput("a", "x\r\n", "x\r"));
        assertEquals(DiffStatus.UNCHANGED, result.status());
        assertEquals(List.of("modified_has_no_final_newline"), result.warnings());
    }

    @Test
    void sortsFilesAndRejectsUnsafePathsAndLimits() {
        List<FileDiff> result = service.diff(List.of(new DiffInput("z", "a", "b"), new DiffInput("a", "a", "b")));
        assertEquals(List.of("a", "z"), result.stream().map(FileDiff::path).toList());
        assertThrows(IllegalArgumentException.class, () -> service.diff(new DiffInput("../x", "a", "b")));
        List<DiffInput> ten = java.util.stream.IntStream.range(0, 11)
                .mapToObj(i -> new DiffInput("f" + i, "a", "b")).toList();
        assertThrows(IllegalArgumentException.class, () -> service.diff(ten));
    }

    @Test
    void respectsUtf8ByteAndLineLimits() {
        String bytes = "é".repeat(70_000);
        assertThrows(IllegalArgumentException.class, () -> service.diff(new DiffInput("a", bytes, "b")));
        String lines = ("x\n").repeat(1_001);
        assertThrows(IllegalArgumentException.class, () -> service.diff(new DiffInput("a", lines, "b")));
    }

    @ParameterizedTest
    @ValueSource(strings = {"/absolute.txt", "\\\\absolute.txt", "C:/absolute.txt", "a\\b.txt", "a/./b.txt", "a//b.txt", "a/../b.txt", "a\u0000b.txt"})
    void rejectsUnsafePathVariants(String path) {
        assertThrows(IllegalArgumentException.class, () -> service.diff(new DiffInput(path, "a", "b")));
    }

    @Test
    void separatesDistantChangesIntoMultipleHunks() {
        String oldText = "1\n2\n3\n4\n5\n6\n7\n8\n9\n10\n11\n12\n13\n14\n15\n16\n17\n18\n19\n20\n21\n22\n23\n24\n";
        String newText = "1\n2\nX\n4\n5\n6\n7\n8\n9\n10\n11\n12\n13\n14\n15\n16\n17\n18\n19\nY\n21\n22\n23\n24\n";
        FileDiff result = service.diff(new DiffInput("a.txt", oldText, newText));
        assertEquals(2, result.hunks().size());
    }

    @Test
    void addedAndDeletedFilesUseZeroForTheMissingSideStart() {
        FileDiff added = service.diff(new DiffInput("new.txt", null, "one\ntwo\n"));
        Hunk addedHunk = added.hunks().getFirst();
        assertEquals(0, addedHunk.oldStart());
        assertEquals(0, addedHunk.oldCount());
        assertEquals(1, addedHunk.newStart());

        FileDiff deleted = service.diff(new DiffInput("old.txt", "one\ntwo\n", null));
        Hunk deletedHunk = deleted.hunks().getFirst();
        assertEquals(1, deletedHunk.oldStart());
        assertEquals(0, deletedHunk.newStart());
        assertEquals(0, deletedHunk.newCount());
    }

    @Test
    void emptyFileCreationAndDeletionHaveCorrectSideCounts() {
        FileDiff added = service.diff(new DiffInput("new.txt", null, ""));
        FileDiff deleted = service.diff(new DiffInput("old.txt", "", null));
        assertEquals(DiffStatus.ADDED, added.status());
        assertEquals(0, added.oldLineCount());
        assertEquals(0, added.newLineCount());
        assertEquals(DiffStatus.DELETED, deleted.status());
    }
}
