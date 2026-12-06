package ar.edu.utn.frc.tup.p4.vpcr.diff;

import java.util.ArrayList;
import java.util.List;

/** Builds unified-diff hunks from line-level LCS operations. */
final class ReviewDiffHunkBuilder {
    /** Missing operation index marker. */
    private static final int MISSING_INDEX = -1;
    /** Number of context lines. */
    private final int context;

    ReviewDiffHunkBuilder(int contextLines) {
        this.context = contextLines;
    }

    List<Hunk> build(List<String> oldLines, List<String> newLines,
            boolean oldFinalNewline, boolean newFinalNewline) {
        List<Operation> operations = operations(oldLines, newLines);
        List<Hunk> result = new ArrayList<>();
        int index = 0;
        while (index < operations.size()) {
            int change = nextChange(operations, index);
            if (change < 0) {
                break;
            }
            int end = hunkEnd(operations, change);
            result.add(makeHunk(operations.subList(Math.max(index, change - context), end), oldLines.size(),
                    newLines.size(), oldFinalNewline, newFinalNewline));
            index = end;
        }
        return result;
    }

    private int nextChange(List<Operation> operations, int start) {
        for (int index = start; index < operations.size(); index++) {
            if (operations.get(index).kind != Kind.EQUAL) {
                return index;
            }
        }
        return MISSING_INDEX;
    }

    private int hunkEnd(List<Operation> operations, int change) {
        int lastChange = lastChange(operations, change);
        int end = Math.min(operations.size(), lastChange + 1 + context);
        while (end < operations.size()) {
            int next = nextChange(operations, end);
            if (next < 0 || next - end > context * 2) {
                break;
            }
            end = Math.min(operations.size(), next + 1 + context);
        }
        return end;
    }

    private int lastChange(List<Operation> operations, int start) {
        int last = start;
        for (int index = start + 1; index < operations.size()
                && operations.get(index).kind != Kind.EQUAL; index++) {
            last = index;
        }
        return last;
    }

    private Hunk makeHunk(List<Operation> operations, int oldTotal, int newTotal,
            boolean oldFinal, boolean newFinal) {
        Position position = position(operations);
        List<DiffLine> lines = diffLines(operations, oldTotal, newTotal, oldFinal, newFinal);
        int oldCount = (int) operations.stream().filter(operation -> operation.kind != Kind.ADD).count();
        int newCount = (int) operations.stream().filter(operation -> operation.kind != Kind.DELETE).count();
        return new Hunk(position.oldStart(), oldCount, position.newStart(), newCount, lines);
    }

    private Position position(List<Operation> operations) {
        int oldStart = operations.stream().filter(operation -> operation.oldIndex >= 0)
                .mapToInt(operation -> operation.oldIndex + 1).min().orElse(0);
        int newStart = operations.stream().filter(operation -> operation.newIndex >= 0)
                .mapToInt(operation -> operation.newIndex + 1).min().orElse(0);
        return new Position(oldStart, newStart);
    }

    private List<DiffLine> diffLines(List<Operation> operations, int oldTotal, int newTotal,
            boolean oldFinal, boolean newFinal) {
        List<DiffLine> lines = new ArrayList<>();
        for (Operation operation : operations) {
            Integer oldLine = operation.oldIndex < 0 ? null : operation.oldIndex + 1;
            Integer newLine = operation.newIndex < 0 ? null : operation.newIndex + 1;
            lines.add(new DiffLine(lineType(operation), operation.text, oldLine, newLine,
                    missingNewline(oldLine, newLine, oldTotal, newTotal, oldFinal, newFinal)));
        }
        return lines;
    }

    private DiffLineType lineType(Operation operation) {
        return switch (operation.kind) {
            case EQUAL -> DiffLineType.CONTEXT;
            case ADD -> DiffLineType.ADD;
            case DELETE -> DiffLineType.DELETE;
        };
    }

    private boolean missingNewline(Integer oldLine, Integer newLine, int oldTotal, int newTotal,
            boolean oldFinal, boolean newFinal) {
        return oldLine != null && oldLine == oldTotal && !oldFinal
                || newLine != null && newLine == newTotal && !newFinal;
    }

    private List<Operation> operations(List<String> oldLines, List<String> newLines) {
        int[][] dp = longestCommonSubsequence(oldLines, newLines);
        List<Operation> result = new ArrayList<>();
        int oldIndex = 0;
        int newIndex = 0;
        while (oldIndex < oldLines.size() || newIndex < newLines.size()) {
            Operation operation = nextOperation(oldLines, newLines, dp, oldIndex, newIndex);
            result.add(operation);
            oldIndex = operation.oldIndex < 0 ? oldIndex : oldIndex + 1;
            newIndex = operation.newIndex < 0 ? newIndex : newIndex + 1;
        }
        return result;
    }

    private int[][] longestCommonSubsequence(List<String> oldLines, List<String> newLines) {
        int[][] dp = new int[oldLines.size() + 1][newLines.size() + 1];
        for (int oldIndex = oldLines.size() - 1; oldIndex >= 0; oldIndex--) {
            for (int newIndex = newLines.size() - 1; newIndex >= 0; newIndex--) {
                dp[oldIndex][newIndex] = oldLines.get(oldIndex).equals(newLines.get(newIndex))
                        ? dp[oldIndex + 1][newIndex + 1] + 1
                        : Math.max(dp[oldIndex + 1][newIndex], dp[oldIndex][newIndex + 1]);
            }
        }
        return dp;
    }

    private Operation nextOperation(List<String> oldLines, List<String> newLines, int[][] dp,
            int oldIndex, int newIndex) {
        if (oldIndex < oldLines.size() && newIndex < newLines.size()
                && oldLines.get(oldIndex).equals(newLines.get(newIndex))) {
            return new Operation(Kind.EQUAL, oldLines.get(oldIndex), oldIndex, newIndex);
        }
        if (oldIndex < oldLines.size()
                && (newIndex == newLines.size() || dp[oldIndex + 1][newIndex] >= dp[oldIndex][newIndex + 1])) {
            return new Operation(Kind.DELETE, oldLines.get(oldIndex), oldIndex, MISSING_INDEX);
        }
        return new Operation(Kind.ADD, newLines.get(newIndex), MISSING_INDEX, newIndex);
    }

    /** Diff operation kind. */
    private enum Kind {
        /** Equal line. */
        EQUAL,
        /** Deleted line. */
        DELETE,
        /** Added line. */
        ADD
    }

    private record Operation(Kind kind, String text, int oldIndex, int newIndex) { }

    private record Position(int oldStart, int newStart) { }
}
