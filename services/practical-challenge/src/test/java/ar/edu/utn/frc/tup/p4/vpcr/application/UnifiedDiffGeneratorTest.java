package ar.edu.utn.frc.tup.p4.vpcr.application;

import ar.edu.utn.frc.tup.p4.workspace.domain.SubmissionDiff;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class UnifiedDiffGeneratorTest {
    private final UnifiedDiffGenerator generator = new UnifiedDiffGenerator();

    @Test
    void generatesDiffForModifiedFiles() {
        Map<String, String> original = Map.of("file.txt", "line1\nline2");
        Map<String, String> modified = Map.of("file.txt", "line1\nline2 modified");

        SubmissionDiff diff = generator.generateDiff(original, modified);
        assertEquals(1, diff.files().size());
        assertTrue(diff.files().get(0).patch().contains("-line2"));
        assertTrue(diff.files().get(0).patch().contains("+line2 modified"));
    }

    @Test
    void handlesNewFiles() {
        Map<String, String> original = Map.of();
        Map<String, String> modified = Map.of("new.txt", "hello");

        SubmissionDiff diff = generator.generateDiff(original, modified);
        assertEquals(1, diff.files().size());
        assertEquals("ADDED", diff.files().get(0).status().name());
    }

    @Test
    void handlesDeletedFiles() {
        Map<String, String> original = Map.of("old.txt", "content");
        Map<String, String> modified = Map.of();

        SubmissionDiff diff = generator.generateDiff(original, modified);
        assertEquals(1, diff.files().size());
        assertEquals("REMOVED", diff.files().get(0).status().name());
    }

    @Test
    void handlesIdenticalFiles() {
        Map<String, String> original = Map.of("file.txt", "content");
        Map<String, String> modified = Map.of("file.txt", "content");

        SubmissionDiff diff = generator.generateDiff(original, modified);
        assertEquals(0, diff.files().size());
    }

    @Test
    void handlesWindowsLineEndings() {
        Map<String, String> original = Map.of("file.txt", "line1\r\nline2\r\n");
        Map<String, String> modified = Map.of("file.txt", "line1\r\nline2 modified\r\n");

        SubmissionDiff diff = generator.generateDiff(original, modified);
        assertEquals(1, diff.files().size());
        assertTrue(diff.files().get(0).patch().contains("-line2"));
    }

    @Test
    void handlesEOFWithoutNewline() {
        Map<String, String> original = Map.of("file.txt", "line1");
        Map<String, String> modified = Map.of("file.txt", "line1\nline2");

        SubmissionDiff diff = generator.generateDiff(original, modified);
        assertEquals(1, diff.files().size());
        assertTrue(diff.files().get(0).patch().contains("+line2"));
    }

    @Test
    void outputIsDeterministicAndSorted() {
        Map<String, String> original = new LinkedHashMap<>();
        original.put("z.txt", "z");
        original.put("a.txt", "a");
        Map<String, String> modified = new LinkedHashMap<>();
        modified.put("z.txt", "z2");
        modified.put("a.txt", "a2");
        SubmissionDiff first = generator.generateDiff(original, modified);
        SubmissionDiff second = generator.generateDiff(original, modified);
        assertEquals(List.of("a.txt", "z.txt"), first.files().stream().map(file -> file.path()).toList());
        assertEquals(first, second);
    }

    @Test
    void emptyExistingFileIsModifiedNotAdded() {
        SubmissionDiff diff = generator.generateDiff(Map.of("empty.txt", ""), Map.of("empty.txt", "x"));
        assertEquals("MODIFIED", diff.files().getFirst().status().name());
    }

    @Test
    void rejectsFileMissingBothSides() {
        Map<String, String> original = new HashMap<>();
        original.put("empty.txt", null);
        Map<String, String> modified = new HashMap<>();
        modified.put("empty.txt", null);
        assertThrows(IllegalArgumentException.class, () -> generator.generateDiff(original, modified));
    }
}
