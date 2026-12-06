package ar.edu.utn.frc.tup.p4.assistant.application;

import ar.edu.utn.frc.tup.p4.tutor.domain.AiRequestEvidence.EditorContext;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Separates the editor block that the tpi.assistant extension writes before the student's question. Only the exact
 * prefixes the extension builds are recognized, so a question that starts with the student's own brackets stays
 * whole. The file text of the block is reduced to a hash and a line count and never kept.
 */
@SuppressWarnings("PMD.CommentSize")
public final class EditorContextExtractor {

    /** Prefix of the header with the file open in the editor. */
    private static final String ACTIVE_PREFIX = "[Active file in the editor: ";

    /** Header with the file open in the editor and, when known, the cursor line. */
    private static final Pattern ACTIVE = Pattern.compile("^\\[Active file in the editor: (.+?)(?:, line (\\d+))?]$");

    /** Prefix of the header with the other files of the same folder. */
    private static final String OTHER_PREFIX = "[Other files in ";

    /** Prefix of the header with the file text that follows in a fenced block. */
    private static final String CONTENT_PREFIX = "[Content of ";

    /** Marker that opens and closes the fenced block. */
    private static final String FENCE = "```";

    /** Separator between the files of the neighbour list. */
    private static final String FILE_SEPARATOR = ", ";

    /** Line separator the extension uses. */
    private static final String NEWLINE = "\n";

    private EditorContextExtractor() {
    }

    /**
     * Splits a message into the student's question and the editor context that preceded it.
     *
     * @param message text of the last user message
     * @return the question and its context, with a null context when the message has no editor block
     */
    public static Split split(String message) {
        if (message == null || !isHeader(message)) {
            return new Split(message == null ? "" : message, null);
        }
        Cursor cursor = new Cursor(message);
        Headers headers = readHeaders(cursor);
        String line = cursor.peek();
        FileText text = line != null && line.startsWith(FENCE) ? readFence(cursor) : FileText.NONE;
        return new Split(cursor.rest(), new EditorContext(headers.path(), headers.line(), headers.neighbours(),
                text.sha256(), text.lines()));
    }

    private static boolean isHeader(String text) {
        return text.startsWith(ACTIVE_PREFIX) || text.startsWith(OTHER_PREFIX) || text.startsWith(CONTENT_PREFIX);
    }

    private static Headers readHeaders(Cursor cursor) {
        Headers headers = new Headers("", null, 0);
        String header = cursor.peek();
        while (header != null && isHeader(header)) {
            cursor.next();
            headers = headers.with(header);
            header = cursor.peek();
        }
        return headers;
    }

    private static FileText readFence(Cursor cursor) {
        cursor.next();
        String block = cursor.untilFence();
        if (block == null) {
            return FileText.NONE;
        }
        return new FileText(ContextSanitizer.sha256(block), block.isEmpty() ? 0 : block.split(NEWLINE, -1).length);
    }

    private static Integer lineOf(String digits) {
        return digits == null ? null : Integer.valueOf(digits);
    }

    private static int countFiles(String header) {
        int colon = header.indexOf(": ");
        String list = colon < 0 ? "" : header.substring(colon + 2, header.length() - 1);
        return list.isBlank() ? 0 : list.split(FILE_SEPARATOR).length;
    }

    /**
     * The result of splitting a message.
     *
     * @param question what the student wrote, empty when the block was cut before it
     * @param context the editor facts, or null when the message had no editor block
     */
    public record Split(String question, EditorContext context) {
    }

    /**
     * What the header lines of the block said.
     *
     * @param path the file open in the editor
     * @param line the cursor line, or null
     * @param neighbours how many other files of the folder were listed
     */
    private record Headers(String path, Integer line, int neighbours) {

        Headers with(String header) {
            Matcher active = ACTIVE.matcher(header);
            if (active.matches()) {
                return new Headers(active.group(1), lineOf(active.group(2)), neighbours);
            }
            if (header.startsWith(OTHER_PREFIX)) {
                return new Headers(path, line, countFiles(header));
            }
            if (header.startsWith(CONTENT_PREFIX) && path.isEmpty()) {
                int comma = header.indexOf(',');
                return new Headers(header.substring(CONTENT_PREFIX.length(), comma < 0 ? header.length() : comma),
                        line, neighbours);
            }
            return this;
        }
    }

    /**
     * The facts of the fenced file text.
     *
     * @param sha256 hash of the text, or null when the block was cut
     * @param lines number of lines of the text, or null when the block was cut
     */
    private record FileText(String sha256, Integer lines) {

        /** No file text. */
        static final FileText NONE = new FileText(null, null);
    }

    /** Reads the message line by line and remembers where it stopped. */
    private static final class Cursor {

        /** The whole message. */
        private final String text;

        /** Index of the first character not read yet. */
        private int position;

        Cursor(String source) {
            this.text = source;
        }

        String peek() {
            if (position >= text.length()) {
                return null;
            }
            int end = text.indexOf(NEWLINE, position);
            return text.substring(position, end < 0 ? text.length() : end);
        }

        void next() {
            int end = text.indexOf(NEWLINE, position);
            position = end < 0 ? text.length() : end + 1;
        }

        /**
         * Reads up to the closing fence.
         *
         * @return the text before the closing fence, or null when the block was cut
         */
        String untilFence() {
            int close = text.startsWith(FENCE, position) ? position : text.indexOf(NEWLINE + FENCE, position - 1) + 1;
            if (close <= 0) {
                position = text.length();
                return null;
            }
            String block = close <= position ? "" : text.substring(position, close - 1);
            position = close;
            next();
            return block;
        }

        String rest() {
            return position >= text.length() ? "" : text.substring(position);
        }
    }
}
