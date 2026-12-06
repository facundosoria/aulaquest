package ar.edu.utn.frc.tup.p4.vpcr.services;

import ar.edu.utn.frc.tup.p4.vpcr.diff.DiffLine;
import ar.edu.utn.frc.tup.p4.vpcr.diff.DiffLineType;
import ar.edu.utn.frc.tup.p4.vpcr.diff.FileDiff;
import ar.edu.utn.frc.tup.p4.vpcr.diff.Hunk;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;

/** Implements the deterministic D36 identities and anchor reconciliation. */
@SuppressWarnings("PMD.CommentSize")
final class ReviewAnchorIdentitySupport {
    /** D36 diff algorithm identifier. */
    private static final String DIFF_FORMAT = "vpcr-diff-v1";
    /** D36 anchor algorithm identifier. */
    private static final String ANCHOR_FORMAT = "vpcr-anchor-v1";
    /** Cryptographic digest required by D36. */
    private static final String SHA_256 = "SHA-256";
    /** Single-match cardinality. */
    private static final int UNIQUE_MATCH_COUNT = 1;
    /** Contract value for the original side. */
    private static final String OLD_SIDE = "OLD";
    /** Configured diff algorithm identifier. */
    private final String diffFormat;

    /** Creates the D36 identity calculator. */
    ReviewAnchorIdentitySupport() {
        diffFormat = DIFF_FORMAT;
    }

    /** Computes the D36 identity of a complete structured diff.
     * @param files structured diff files
     * @return prefixed lowercase SHA-256 identity
     */
    String diffHash(List<FileDiff> files) {
        StringBuilder canonical = new StringBuilder();
        field(canonical, "format", diffFormat);
        field(canonical, "file_count", Integer.toString(files.size()));
        files.stream().sorted(java.util.Comparator.comparing(FileDiff::path)).forEach(file -> {
            field(canonical, "path", file.path());
            field(canonical, "status", file.status().name());
            field(canonical, "additions", Integer.toString(additions(file)));
            field(canonical, "deletions", Integer.toString(deletions(file)));
            file.hunks().forEach(hunk -> appendHunk(canonical, hunk));
        });
        return digest("vpcr-diff-v1:sha256:", canonical);
    }

    /** Computes the D36 identity of an inclusive range on one diff side.
     * @param file structured file diff
     * @param side OLD or NEW
     * @param startLine inclusive first line
     * @param endLine inclusive last line
     * @return prefixed lowercase SHA-256 fingerprint
     */
    String fingerprint(FileDiff file, String side, int startLine, int endLine) {
        List<DiffLine> selected = select(file, side, startLine, endLine);
        StringBuilder canonical = new StringBuilder();
        field(canonical, "format", ANCHOR_FORMAT);
        field(canonical, "path", file.path());
        field(canonical, "side", side);
        field(canonical, "line_count", Integer.toString(selected.size()));
        selected.forEach(line -> {
            field(canonical, "kind", kind(line));
            field(canonical, "content", normalize(line.content()));
        });
        return digest("vpcr-anchor-v1:sha256:", canonical);
    }

    /** Returns the visible lines selected by an inclusive side range.
     * @param file structured file diff
     * @param side OLD or NEW
     * @param startLine inclusive first line
     * @param endLine inclusive last line
     * @return selected visible lines
     */
    List<DiffLine> select(FileDiff file, String side, int startLine, int endLine) {
        boolean old = OLD_SIDE.equals(side);
        return file.hunks().stream().flatMap(hunk -> hunk.lines().stream())
                .filter(line -> visible(line, old))
                .filter(line -> lineNumber(line, old) >= startLine && lineNumber(line, old) <= endLine)
                .toList();
    }

    /** Reconciles a previous exact block against a candidate diff.
     * @param previous previous file diff
     * @param current candidate file diff
     * @param side OLD or NEW
     * @param startLine previous inclusive first line
     * @param endLine previous inclusive last line
     * @return reconciliation result
     */
    Reconciliation reconcile(FileDiff previous, FileDiff current, String side,
            int startLine, int endLine) {
        List<DiffLine> expected = select(previous, side, startLine, endLine);
        if (expected.isEmpty()) {
            return new Reconciliation(true, null, null);
        }
        List<Integer> matches = new ArrayList<>();
        List<DiffLine> visible = current.hunks().stream().flatMap(hunk -> hunk.lines().stream())
                .filter(line -> visible(line, OLD_SIDE.equals(side))).toList();
        for (int index = 0; index <= visible.size() - expected.size(); index++) {
            if (consecutive(visible, index, expected.size(), OLD_SIDE.equals(side))
                    && sameBlock(visible, index, expected)) {
                matches.add(lineNumber(visible.get(index), "OLD".equals(side)));
            }
        }
        if (matches.size() != UNIQUE_MATCH_COUNT) {
            return new Reconciliation(true, null, null);
        }
        int newStart = matches.get(0);
        return new Reconciliation(false, newStart, newStart + expected.size() - 1);
    }

    private void appendHunk(StringBuilder canonical, Hunk hunk) {
        field(canonical, "old_start", Integer.toString(hunk.oldStart()));
        field(canonical, "old_count", Integer.toString(hunk.oldCount()));
        field(canonical, "new_start", Integer.toString(hunk.newStart()));
        field(canonical, "new_count", Integer.toString(hunk.newCount()));
        hunk.lines().forEach(line -> {
            field(canonical, "kind", kind(line));
            field(canonical, "old_line", value(line.oldLine()));
            field(canonical, "new_line", value(line.newLine()));
            field(canonical, "content", normalize(line.content()));
            field(canonical, "eof", Boolean.toString(line.noNewlineAtEndOfFile()));
        });
    }

    private boolean sameBlock(List<DiffLine> actual, int start, List<DiffLine> expected) {
        for (int offset = 0; offset < expected.size(); offset++) {
            DiffLine left = actual.get(start + offset);
            DiffLine right = expected.get(offset);
            if (!kind(left).equals(kind(right)) || !normalize(left.content()).equals(normalize(right.content()))) {
                return false;
            }
        }
        return true;
    }

    private boolean consecutive(List<DiffLine> lines, int start, int length, boolean old) {
        for (int index = start + 1; index < start + length; index++) {
            if (lineNumber(lines.get(index), old) != lineNumber(lines.get(index - 1), old) + 1) {
                return false;
            }
        }
        return true;
    }

    private boolean visible(DiffLine line, boolean old) {
        return lineNumber(line, old) != null
                && (!old || line.type() != DiffLineType.ADD)
                && (old || line.type() != DiffLineType.DELETE);
    }

    private Integer lineNumber(DiffLine line, boolean old) {
        return old ? line.oldLine() : line.newLine();
    }

    private String kind(DiffLine line) {
        return switch (line.type()) {
            case ADD -> "ADD";
            case DELETE -> "DEL";
            case CONTEXT -> "CTX";
        };
    }

    private int additions(FileDiff file) {
        return (int) file.hunks().stream().flatMap(hunk -> hunk.lines().stream())
                .filter(line -> line.type() == DiffLineType.ADD).count();
    }

    private int deletions(FileDiff file) {
        return (int) file.hunks().stream().flatMap(hunk -> hunk.lines().stream())
                .filter(line -> line.type() == DiffLineType.DELETE).count();
    }

    private String value(Object value) {
        return value == null ? "NULL" : value.toString();
    }

    private String normalize(String value) {
        return Objects.requireNonNullElse(value, "").replace("\r\n", "\n").replace('\r', '\n');
    }

    private void field(StringBuilder target, String name, String value) {
        String safeValue = value == null ? "NULL" : value;
        target.append(name).append('=').append(safeValue.getBytes(StandardCharsets.UTF_8).length)
                .append(':').append(safeValue);
    }

    private String digest(String prefix, StringBuilder canonical) {
        try {
            byte[] hash = MessageDigest.getInstance(SHA_256)
                    .digest(canonical.toString().getBytes(StandardCharsets.UTF_8));
            return prefix + HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    /** Result of deterministic anchor reconciliation.
     * @param stale whether reconciliation failed or was ambiguous
     * @param startLine unique candidate first line
     * @param endLine unique candidate last line
     */
    record Reconciliation(boolean stale, Integer startLine, Integer endLine) { }
}
