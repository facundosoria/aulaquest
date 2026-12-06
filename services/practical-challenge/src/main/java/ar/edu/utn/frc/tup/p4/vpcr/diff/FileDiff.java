package ar.edu.utn.frc.tup.p4.vpcr.diff;

import java.util.List;

/** @param path file path
 * @param status diff status
 * @param hunks diff hunks
 * @param warnings diagnostics
 * @param oldLineCount original line count
 * @param newLineCount modified line count */
public record FileDiff(String path, DiffStatus status, List<Hunk> hunks, List<String> warnings,
                       int oldLineCount, int newLineCount) {
    /** Defensive copy of collection components. */
    public FileDiff {
        hunks = List.copyOf(hunks);
        warnings = List.copyOf(warnings);
    }
}
