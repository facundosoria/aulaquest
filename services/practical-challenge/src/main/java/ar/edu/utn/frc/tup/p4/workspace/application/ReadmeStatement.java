package ar.edu.utn.frc.tup.p4.workspace.application;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Derives a challenge statement from the template README.
 *
 * <p>STOPGAP until the editor has an explicit statement field. Sections about the planted
 * bugs ("switches") and the teacher-only material (paths of the hidden tests and of the reference
 * solution) are dropped, with their sub-sections, so they never reach the grader or the student.
 * Headings are recognized in both Markdown flavours (ATX and setext), code fences hide their
 * content from heading detection, and a result with no body beyond headings counts as empty.
 */
@SuppressWarnings("PMD.CommentSize")
public final class ReadmeStatement {

    /** Markdown ATX heading: up to three spaces, one to six hashes, a space and the title. */
    private static final Pattern ATX_HEADING = Pattern.compile("^ {0,3}(#{1,6})[ \\t]+(.*?)[ \\t]*#*[ \\t]*$");

    /** Underline of a setext heading; a run of equals signs is level one, of dashes level two. */
    private static final Pattern SETEXT_UNDERLINE = Pattern.compile("^ {0,3}(=+|-+)[ \\t]*$");

    /** Opening or closing line of a fenced code block: up to three spaces, then a run of the marker. */
    private static final Pattern FENCE = Pattern.compile("^ {0,3}(`{3,}|~{3,})(.*)$");

    /**
     * Headings of material for the project author, never for the grader or the student: the planted bugs
     * ("switches") and the teacher-only section that names the hidden tests and the reference solution.
     */
    private static final Pattern HIDDEN_HEADING = Pattern.compile("(?iu).*(\\b(interruptor(es)?|switch(es)?)\\b"
            + "|\\bteacher[- ]only\\b|\\bsolo (para )?(el |la )?(docentes?|profesor(es|a)?)\\b"
            + "|\\bmaterial (del|para el|de los) (docente|profesor)(es)?\\b).*");

    /** Lines of a setext heading: the text and its underline. */
    private static final int SETEXT_LINES = 2;

    private ReadmeStatement() {
    }

    /**
     * Builds the statement from the README text.
     * @param readme the README content, may be null
     * @return the README without the hidden sections, trimmed; empty when nothing but headings is left
     */
    public static String derive(String readme) {
        if (readme == null || readme.isBlank()) {
            return "";
        }
        String[] lines = readme.replace("\r\n", "\n").split("\n", -1);
        List<String> kept = new ArrayList<>();
        int hiddenLevel = 0;
        int index = 0;
        while (index < lines.length) {
            Block block = blockAt(lines, index);
            if (block.level() > 0) {
                hiddenLevel = hiddenLevelAfter(block.level(), block.title(), hiddenLevel);
            }
            if (hiddenLevel == 0) {
                kept.addAll(List.of(lines).subList(index, index + block.length()));
            }
            index += block.length();
        }
        String statement = String.join("\n", kept).strip();
        return hasBody(statement) ? statement : "";
    }

    /**
     * A run of consecutive lines read as one unit.
     * @param length how many lines it spans
     * @param level the heading level, 0 when it is not a heading
     * @param title the heading text, empty when it is not a heading
     */
    private record Block(int length, int level, String title) { }

    private static Block blockAt(String[] lines, int index) {
        int fenceEnd = fenceEnd(lines, index);
        if (fenceEnd > index) {
            return new Block(fenceEnd - index + 1, 0, "");
        }
        if (setextHeadingLines(lines, index) == SETEXT_LINES) {
            return new Block(SETEXT_LINES, setextLevel(lines[index + 1]), lines[index].strip());
        }
        int level = atxLevel(lines[index]);
        return new Block(1, level, level > 0 ? atxTitle(lines[index]) : "");
    }

    /**
     * Finds the closing line of a fenced code block that opens at a line.
     * @param lines the README lines
     * @param start the index of a candidate opening line
     * @return the index of the closing line, or {@code start} when the line opens no closed fence;
     *         an unclosed fence is plain text so it never hides the rest of the file
     */
    private static int fenceEnd(String[] lines, int start) {
        Matcher open = FENCE.matcher(lines[start]);
        if (!open.matches()) {
            return start;
        }
        String marker = open.group(1);
        if (marker.charAt(0) == '`' && open.group(2).indexOf('`') >= 0) {
            return start;
        }
        for (int index = start + 1; index < lines.length; index++) {
            Matcher close = FENCE.matcher(lines[index]);
            if (close.matches() && close.group(1).charAt(0) == marker.charAt(0)
                    && close.group(1).length() >= marker.length() && close.group(2).isBlank()) {
                return index;
            }
        }
        return start;
    }

    /**
     * Tells whether a line starts a setext heading, which is a text line followed by an underline.
     * @param lines the README lines
     * @param index the index of the candidate text line
     * @return {@code SETEXT_LINES} when the line and the next one form a setext heading, 1 otherwise
     */
    private static int setextHeadingLines(String[] lines, int index) {
        if (index + 1 >= lines.length || lines[index].isBlank() || atxLevel(lines[index]) > 0
                || FENCE.matcher(lines[index]).matches() || SETEXT_UNDERLINE.matcher(lines[index]).matches()) {
            return 1;
        }
        return SETEXT_UNDERLINE.matcher(lines[index + 1]).matches() ? SETEXT_LINES : 1;
    }

    private static int setextLevel(String underline) {
        return underline.strip().charAt(0) == '=' ? 1 : 2;
    }

    private static int atxLevel(String line) {
        Matcher heading = ATX_HEADING.matcher(line);
        return heading.matches() ? heading.group(1).length() : 0;
    }

    private static String atxTitle(String line) {
        Matcher heading = ATX_HEADING.matcher(line);
        return heading.matches() ? heading.group(2) : "";
    }

    /**
     * Tells the level of the hidden section a heading leaves open.
     * @param level the level of the heading
     * @param title the text of the heading
     * @param hiddenLevel the level of the hidden section being skipped, 0 when none
     * @return the level after the heading, 0 when the text is visible
     */
    private static int hiddenLevelAfter(int level, String title, int hiddenLevel) {
        if (hiddenLevel > 0 && level > hiddenLevel) {
            return hiddenLevel;
        }
        return HIDDEN_HEADING.matcher(title).matches() ? level : 0;
    }

    /**
     * Tells whether a text has any line that is not a heading, a setext underline or blank.
     * @param text the derived text
     * @return true when there is body text to grade against
     */
    private static boolean hasBody(String text) {
        String[] lines = text.split("\n", -1);
        for (int index = 0; index < lines.length; index++) {
            String line = lines[index];
            boolean heading = line.isBlank() || atxLevel(line) > 0 || SETEXT_UNDERLINE.matcher(line).matches()
                    || setextHeadingLines(lines, index) == SETEXT_LINES;
            if (!heading) {
                return true;
            }
        }
        return false;
    }
}
