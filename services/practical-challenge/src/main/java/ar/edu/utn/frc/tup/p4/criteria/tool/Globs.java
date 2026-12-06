package ar.edu.utn.frc.tup.p4.criteria.tool;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Matches file paths against simple globs without regular expressions, so no pattern can make it
 * backtrack: it is a dynamic program bounded by the length of the pattern and of the path.
 * {@code ?} is one character, {@code *} any characters but a slash, and {@code **} any
 * characters including slashes. A pattern that ends in a slash names a directory; one with no slash
 * is matched against the file name at any depth.
 */
@SuppressWarnings({"PMD.AvoidLiteralsInIfCondition", "PMD.CommentRequired", "PMD.CommentSize"})
public final class Globs {

    /** Longest pattern accepted. */
    public static final int MAX_PATTERN = 200;

    /** Longest path considered; a longer one never matches. */
    public static final int MAX_PATH = 500;

    /** Most wildcards a pattern may have. */
    public static final int MAX_WILDCARDS = 8;

    /** The token that crosses directories and swallows the slash after it. */
    private static final String DOUBLE_STAR_SLASH = "**/";

    private Globs() {
    }

    /**
     * Whether a pattern is acceptable.
     * @param pattern the glob
     * @return the problem in Spanish, or null if the pattern is valid
     */
    public static String problem(String pattern) {
        if (pattern == null || pattern.isBlank()) {
            return "El patrón está vacío";
        }
        if (pattern.length() > MAX_PATTERN) {
            return "El patrón supera " + MAX_PATTERN + " caracteres";
        }
        long wildcards = pattern.chars().filter(character -> character == '*' || character == '?').count();
        return wildcards > MAX_WILDCARDS ? "El patrón tiene más de " + MAX_WILDCARDS + " comodines" : null;
    }

    /**
     * Whether a project path matches a glob.
     * @param pattern a valid glob
     * @param path path of the file, relative to the project root
     * @return true if it matches
     */
    public static boolean matches(String pattern, String path) {
        String normalized = normalize(path);
        if (normalized.length() > MAX_PATH || problem(pattern) != null) {
            return false;
        }
        String clean = pattern.replace('\\', '/');
        if (clean.startsWith("./")) {
            clean = clean.substring(2);
        }
        if (clean.endsWith("/")) {
            return matchesDirectory(clean.substring(0, clean.length() - 1), normalized);
        }
        if (clean.indexOf('/') < 0) {
            return matchTokens(tokens(clean), normalized.substring(normalized.lastIndexOf('/') + 1));
        }
        return matchTokens(tokens(clean.startsWith("/") ? clean.substring(1) : clean), normalized);
    }

    /**
     * Path with forward slashes and no leading dot-slash or slash.
     * @param path the raw path
     * @return the normalized path
     */
    public static String normalize(String path) {
        String clean = path.replace('\\', '/');
        while (clean.startsWith("./") || clean.startsWith("/")) {
            clean = clean.startsWith("./") ? clean.substring(2) : clean.substring(1);
        }
        return clean;
    }

    private static boolean matchesDirectory(String directory, String path) {
        String[] segments = path.split("/");
        List<Token> tokens = tokens(directory);
        boolean anchored = directory.indexOf('/') >= 0;
        for (int last = 0; last < segments.length - 1; last++) {
            int start = anchored ? 0 : last;
            if (matchTokens(tokens, String.join("/", Arrays.copyOfRange(segments, start, last + 1)))) {
                return true;
            }
        }
        return false;
    }

    private static List<Token> tokens(String pattern) {
        List<Token> tokens = new ArrayList<>();
        int index = 0;
        while (index < pattern.length()) {
            char current = pattern.charAt(index);
            if (current == '*' && pattern.startsWith(DOUBLE_STAR_SLASH, index)) {
                tokens.add(new Token(Kind.ANY_DEPTH_SLASH, current));
                index += DOUBLE_STAR_SLASH.length();
            } else if (current == '*' && pattern.startsWith("**", index)) {
                tokens.add(new Token(Kind.ANY, current));
                index += 2;
            } else if (current == '*') {
                tokens.add(new Token(Kind.STAR, current));
                index++;
            } else if (current == '?') {
                tokens.add(new Token(Kind.ONE, current));
                index++;
            } else {
                tokens.add(new Token(Kind.LITERAL, current));
                index++;
            }
        }
        return tokens;
    }

    private static boolean matchTokens(List<Token> tokens, String text) {
        int rows = tokens.size() + 1;
        int columns = text.length() + 1;
        boolean[][] reach = new boolean[rows][columns];
        reach[0][0] = true;
        for (int row = 0; row < tokens.size(); row++) {
            Token token = tokens.get(row);
            for (int column = 0; column < columns; column++) {
                if (reach[row][column]) {
                    advance(token, text, column, reach[row + 1], row + 1 < rows);
                }
            }
        }
        return reach[tokens.size()][text.length()];
    }

    private static void advance(Token token, String text, int column, boolean[] next, boolean hasNext) {
        if (!hasNext) {
            return;
        }
        switch (token.kind()) {
            case LITERAL -> mark(next, column, text, column < text.length() && text.charAt(column) == token.value());
            case ONE -> mark(next, column, text, column < text.length() && text.charAt(column) != '/');
            case STAR -> {
                next[column] = true;
                for (int end = column; end < text.length() && text.charAt(end) != '/'; end++) {
                    next[end + 1] = true;
                }
            }
            case ANY -> {
                for (int end = column; end <= text.length(); end++) {
                    next[end] = true;
                }
            }
            default -> {
                next[column] = true;
                for (int end = column; end < text.length(); end++) {
                    if (text.charAt(end) == '/') {
                        next[end + 1] = true;
                    }
                }
            }
        }
    }

    private static void mark(boolean[] next, int column, String text, boolean condition) {
        if (condition && column < text.length()) {
            next[column + 1] = true;
        }
    }

    /** Kind of glob token. */
    private enum Kind {

        /** A character that must match itself. */
        LITERAL,

        /** The question mark: any one character but a slash. */
        ONE,

        /** A star: any characters but a slash. */
        STAR,

        /** A double star: any characters, slashes included. */
        ANY,

        /** A double star followed by a slash: any directories, or none. */
        ANY_DEPTH_SLASH
    }

    // One glob token.
    private record Token(Kind kind, char value) {
    }
}
