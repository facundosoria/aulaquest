package ar.edu.utn.frc.tup.p4.vpcr.services;

import ar.edu.utn.frc.tup.p4.vpcr.diff.DiffLine;
import ar.edu.utn.frc.tup.p4.vpcr.diff.DiffLineType;
import ar.edu.utn.frc.tup.p4.vpcr.diff.DiffStatus;
import ar.edu.utn.frc.tup.p4.vpcr.diff.FileDiff;
import ar.edu.utn.frc.tup.p4.vpcr.diff.Hunk;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Contract tests for D36 hash and reconciliation behavior. */
class ReviewAnchorIdentitySupportTest {
    private final ReviewAnchorIdentitySupport identity = new ReviewAnchorIdentitySupport();

    @Test
    void computesTheDocumentedD36Vector() {
        FileDiff diff = file("A.java", List.of(
                new DiffLine(DiffLineType.DELETE, "a", 1, null),
                new DiffLine(DiffLineType.ADD, "b", null, 1)));
        assertEquals("vpcr-diff-v1:sha256:e60dda1005cc2a8691574b1faca6e7ad6013f066fd80b68abc7f9757c0291c6a",
                identity.diffHash(List.of(diff)));
        assertEquals("vpcr-anchor-v1:sha256:53233a3813d7e45281ab5e6e6434d6209277027cd011d242f593eb77ffb39e17",
                identity.fingerprint(diff, "NEW", 1, 1));
    }

    @Test
    void normalizesLineEndingsButPreservesContent() {
        FileDiff lf = file("A.java", List.of(new DiffLine(DiffLineType.ADD, "á\tvalue", null, 1)));
        FileDiff crlf = file("A.java", List.of(new DiffLine(DiffLineType.ADD, "á\tvalue", null, 1)));

        assertEquals(identity.fingerprint(lf, "NEW", 1, 1), identity.fingerprint(crlf, "NEW", 1, 1));
        assertEquals(identity.fingerprint(lf, "NEW", 1, 1),
                "vpcr-anchor-v1:sha256:e71780a509f394d94cbe926d50623c07735f8ad3dd6f85af281722d6dc2b0f7e");
    }

    @Test
    void normalizesCarriageReturnsWithoutChangingSpacesOrTabs() {
        FileDiff lf = file("A.java", List.of(new DiffLine(DiffLineType.ADD, "line\n\tvalue", null, 1)));
        FileDiff crlf = file("A.java", List.of(new DiffLine(DiffLineType.ADD, "line\r\n\tvalue", null, 1)));
        FileDiff cr = file("A.java", List.of(new DiffLine(DiffLineType.ADD, "line\r\tvalue", null, 1)));

        assertEquals(identity.fingerprint(lf, "NEW", 1, 1), identity.fingerprint(crlf, "NEW", 1, 1));
        assertEquals(identity.fingerprint(lf, "NEW", 1, 1), identity.fingerprint(cr, "NEW", 1, 1));
    }

    @Test
    void reconcilesOneExactBlockAfterLineShift() {
        FileDiff previous = file("A.java", List.of(
                new DiffLine(DiffLineType.CONTEXT, "target", 1, 1),
                new DiffLine(DiffLineType.ADD, "new", null, 2)));
        FileDiff current = file("A.java", List.of(
                new DiffLine(DiffLineType.CONTEXT, "prefix", 1, 1),
                new DiffLine(DiffLineType.CONTEXT, "target", 2, 2),
                new DiffLine(DiffLineType.ADD, "new", null, 3)));

        ReviewAnchorIdentitySupport.Reconciliation result = identity.reconcile(previous, current, "NEW", 1, 2);

        assertEquals(2, result.startLine());
        assertEquals(3, result.endLine());
        assertFalse(result.stale());
    }

    @Test
    void marksAmbiguousReconciliationAsStale() {
        FileDiff previous = file("A.java", List.of(new DiffLine(DiffLineType.CONTEXT, "same", 1, 1)));
        FileDiff current = file("A.java", List.of(
                new DiffLine(DiffLineType.CONTEXT, "same", 1, 1),
                new DiffLine(DiffLineType.CONTEXT, "same", 2, 2)));

        assertTrue(identity.reconcile(previous, current, "NEW", 1, 1).stale());
    }

    private FileDiff file(String path, List<DiffLine> lines) {
        int oldCount = (int) lines.stream().filter(line -> line.type() != DiffLineType.ADD).count();
        int newCount = (int) lines.stream().filter(line -> line.type() != DiffLineType.DELETE).count();
        Hunk hunk = new Hunk(1, oldCount, 1, newCount, lines);
        return new FileDiff(path, DiffStatus.MODIFIED, List.of(hunk), List.of(), lines.size(), lines.size());
    }
}
