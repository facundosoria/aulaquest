package ar.edu.utn.frc.tup.p4.assessment.similarity.domain;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Turns source text into tokens. Code is normalized, so renaming a variable, changing a literal, reformatting or
 * editing a comment does not change the result: identifiers, string literals and numbers collapse into one class
 * each, keywords and punctuation stay as they are. Markup and style sheets keep their names and values instead,
 * because two pages or style sheets always share their shape and only a verbatim stretch means anything.
 * Declarations every file of a language starts with (imports, packages, using and preprocessor directives) carry
 * no work of the student and are dropped. It is language-agnostic on purpose: it knows the comment style by file
 * extension and the keywords of the languages the platform grades.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.CyclomaticComplexity", "PMD.CognitiveComplexity",
        "PMD.AvoidLiteralsInIfCondition", "PMD.GodClass", "PMD.TooManyMethods", "PMD.NPathComplexity"})
public final class SourceTokenizer {

    /** Hash of the class every identifier collapses into. */
    private static final long IDENTIFIER = fnv("<id>");

    /** Hash of the class every string literal collapses into. */
    private static final long STRING = fnv("<str>");

    /** Hash of the class every number collapses into. */
    private static final long NUMBER = fnv("<num>");

    /** FNV-1a offset basis. */
    private static final long FNV_OFFSET = 0xcbf29ce484222325L;

    /** FNV-1a prime. */
    private static final long FNV_PRIME = 0x100000001b3L;

    /** Extensions whose lines comment with a hash sign. */
    private static final Set<String> HASH_COMMENTS = Set.of("py", "rb", "sh");

    /** Extensions whose lines comment with two dashes. */
    private static final Set<String> DASH_COMMENTS = Set.of("sql");

    /** Extensions of markup and style sheets, compared verbatim. */
    private static final Set<String> LITERAL = Set.of("html", "css", "scss");

    /** Extensions whose lines starting with a hash sign are preprocessor directives. */
    private static final Set<String> PREPROCESSOR = Set.of("c", "h", "cpp", "cc", "hpp", "cs");

    /** Words that open a declaration of dependencies when they start a line. */
    private static final Set<String> DECLARATIONS = Set.of("import", "package");

    /** Opening of an HTML comment. */
    private static final String HTML_COMMENT_OPEN = "<!--";

    /** Closing of an HTML comment. */
    private static final String HTML_COMMENT_CLOSE = "-->";

    /** Words kept verbatim: reserved words shared by the languages of the platform. */
    private static final Set<String> KEYWORDS = Set.of("abstract", "and", "as", "assert", "async", "await", "boolean",
            "break", "byte", "case", "catch", "char", "class", "const", "continue", "def", "default", "del", "do",
            "double", "elif", "else", "enum", "except", "export", "extends", "false", "final", "finally", "float",
            "for", "from", "fn", "func", "function", "global", "if", "implements", "import", "in", "instanceof",
            "int", "interface", "is", "lambda", "let", "long", "match", "new", "none", "not", "null", "or", "package",
            "pass", "private", "protected", "public", "raise", "return", "select", "short", "static", "struct",
            "super", "switch", "this", "throw", "throws", "true", "try", "type", "typeof", "undefined", "var", "void",
            "volatile", "where", "while", "with", "yield", "insert", "update", "delete", "join", "group", "order",
            "having", "union", "create", "table", "values", "into", "limit", "distinct");

    private SourceTokenizer() {
    }

    /**
     * Whether a file is markup or a style sheet, compared verbatim.
     * @param path path of the file
     * @return true for HTML, CSS and SCSS
     */
    public static boolean isLiteral(String path) {
        return LITERAL.contains(extensionOf(path));
    }

    /**
     * Tokenizes a file.
     * @param path path of the file, whose extension picks the comment style and whether names are kept
     * @param content the text
     * @return the tokens in order
     */
    public static List<Token> tokenize(String path, String content) {
        String extension = extensionOf(path);
        boolean hash = HASH_COMMENTS.contains(extension);
        boolean dash = DASH_COMMENTS.contains(extension);
        boolean literal = LITERAL.contains(extension);
        boolean html = "html".equals(extension);
        boolean preprocessor = PREPROCESSOR.contains(extension);
        boolean csharp = "cs".equals(extension);
        List<Token> tokens = new ArrayList<>();
        int line = 1;
        int index = 0;
        int length = content.length();
        boolean lineStart = true;
        while (index < length) {
            char current = content.charAt(index);
            if (current == '\n') {
                line++;
                index++;
                lineStart = true;
            } else if (Character.isWhitespace(current)) {
                index++;
            } else if (html && startsWith(content, index, HTML_COMMENT_OPEN)) {
                int close = content.indexOf(HTML_COMMENT_CLOSE, index + HTML_COMMENT_OPEN.length());
                int stop = close < 0 ? length : close + HTML_COMMENT_CLOSE.length();
                line += countLines(content, index, stop);
                index = stop;
            } else if (lineStart && preprocessor && current == '#') {
                index = endOfLine(content, index);
            } else if (hash && current == '#' || dash && startsWith(content, index, "--")
                    || !hash && !dash && startsWith(content, index, "//")) {
                index = endOfLine(content, index);
            } else if (!hash && startsWith(content, index, "/*")) {
                int close = content.indexOf("*/", index + 2);
                int stop = close < 0 ? length : close + 2;
                line += countLines(content, index, stop);
                index = stop;
            } else if (current == '"' || current == '\'' || current == '`') {
                int stop = endOfString(content, index);
                tokens.add(new Token(literal ? fnv(content.substring(index, stop)) : STRING, line));
                line += countLines(content, index, stop);
                index = stop;
                lineStart = false;
            } else if (Character.isDigit(current)) {
                int stop = endOfWord(content, index);
                tokens.add(new Token(literal ? fnv(content.substring(index, stop)) : NUMBER, line));
                index = stop;
                lineStart = false;
            } else if (Character.isLetter(current) || current == '_' || current == '$') {
                int stop = endOfWord(content, index);
                String word = content.substring(index, stop).toLowerCase(Locale.ROOT);
                if (lineStart && !literal && isDeclaration(word, hash, csharp, content, stop)) {
                    int end = endOfDeclaration(content, stop);
                    line += countLines(content, index, end);
                    index = end;
                } else {
                    tokens.add(new Token(literal || KEYWORDS.contains(word) ? fnv(word) : IDENTIFIER, line));
                    index = stop;
                    lineStart = false;
                }
            } else {
                tokens.add(new Token(fnv(String.valueOf(current)), line));
                index++;
                lineStart = false;
            }
        }
        return tokens;
    }

    /**
     * FNV-1a hash of a text.
     * @param text the text
     * @return the 64-bit hash
     */
    static long fnv(String text) {
        long value = FNV_OFFSET;
        for (int index = 0; index < text.length(); index++) {
            value = (value ^ text.charAt(index)) * FNV_PRIME;
        }
        return value;
    }

    private static boolean isDeclaration(String word, boolean python, boolean csharp, String content, int after) {
        if (DECLARATIONS.contains(word) || python && "from".equals(word)) {
            return after >= content.length() || content.charAt(after) != '(';
        }
        if (csharp && "using".equals(word)) {
            String rest = content.substring(after, endOfLine(content, after));
            return rest.indexOf('(') < 0 && rest.indexOf('{') < 0;
        }
        return false;
    }

    /**
     * The end of a declaration: a bracketed list may span lines, the rest ends with its line.
     * @param content the text
     * @param from the position right after the opening word
     * @return the position of the newline that ends the declaration, or the end of the text
     */
    private static int endOfDeclaration(String content, int from) {
        int index = from;
        int depth = 0;
        while (index < content.length()) {
            char current = content.charAt(index);
            if (current == '{' || current == '(') {
                depth++;
            } else if ((current == '}' || current == ')') && depth > 0) {
                depth--;
            } else if (current == '\n' && depth == 0) {
                return index;
            }
            index++;
        }
        return index;
    }

    private static String extensionOf(String path) {
        if (path == null) {
            return "";
        }
        int dot = path.lastIndexOf('.');
        return dot < 0 ? "" : path.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    private static boolean startsWith(String content, int index, String prefix) {
        return content.startsWith(prefix, index);
    }

    private static int endOfLine(String content, int from) {
        int newline = content.indexOf('\n', from);
        return newline < 0 ? content.length() : newline;
    }

    private static int endOfWord(String content, int from) {
        int index = from;
        while (index < content.length() && (Character.isLetterOrDigit(content.charAt(index))
                || content.charAt(index) == '_' || content.charAt(index) == '$' || content.charAt(index) == '.'
                && index + 1 < content.length() && Character.isDigit(content.charAt(index + 1)))) {
            index++;
        }
        return index;
    }

    private static int endOfString(String content, int from) {
        char quote = content.charAt(from);
        int index = from + 1;
        while (index < content.length()) {
            char current = content.charAt(index);
            if (current == '\\') {
                index += 2;
            } else if (current == quote) {
                return index + 1;
            } else if (current == '\n' && quote != '`') {
                return index;
            } else {
                index++;
            }
        }
        return content.length();
    }

    private static int countLines(String content, int from, int to) {
        int lines = 0;
        for (int index = from; index < Math.min(to, content.length()); index++) {
            if (content.charAt(index) == '\n') {
                lines++;
            }
        }
        return lines;
    }
}
