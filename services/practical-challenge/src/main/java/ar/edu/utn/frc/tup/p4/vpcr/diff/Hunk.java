package ar.edu.utn.frc.tup.p4.vpcr.diff;

import java.util.List;

/** Immutable contiguous context/change region.
 * @param oldStart original start line
 * @param oldCount original line count
 * @param newStart modified start line
 * @param newCount modified line count
 * @param lines hunk lines
 */
public record Hunk(int oldStart, int oldCount, int newStart, int newCount, List<DiffLine> lines) {
    /** Defensive copy of line components. */
    public Hunk {
        lines = List.copyOf(lines);
    }
}
