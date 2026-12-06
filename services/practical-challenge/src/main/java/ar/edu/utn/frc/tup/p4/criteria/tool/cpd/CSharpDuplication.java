package ar.edu.utn.frc.tup.p4.criteria.tool.cpd;

import ar.edu.utn.frc.tup.p4.criteria.tool.pmd.PmdUnavailableException;
import ar.edu.utn.frc.tup.p4.engine.SourceFile;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Duplication detector for C#. PMD does not ship a C# tokenizer in this application, so this reader
 * tokenizes the source itself and looks for windows of at least the configured number of tokens that
 * appear more than once. Comments and layout never become tokens, so they cannot hide a copy.
 *
 * <p>It has the same hard limit as the CPD runs: a project over it leaves the criterion pending. A
 * malformed file is tokenized as far as it can be read; nothing is compiled or executed.
 */
@SuppressWarnings({"PMD.AvoidInstantiatingObjectsInLoops", "PMD.AvoidLiteralsInIfCondition",
    "PMD.AvoidFieldNameMatchingMethodName", "PMD.CognitiveComplexity", "PMD.CommentSize", "PMD.GodClass",
    "PMD.UnnecessaryConstructor", "PMD.UseVarargs"})
public final class CSharpDuplication implements DuplicationFinder {

    /** Name of the tool in the evidence. */
    public static final String TOOL = "csharp-tokenizer";

    /** Version of the tokenizer in the evidence. */
    public static final String VERSION = "1";

    /** Readable name of the tool. */
    public static final String LABEL = "el tokenizador de C#";

    /** Most characters in one run, the same limit CPD uses. */
    private static final int MAX_TOTAL_CHARACTERS = 3_000_000;

    /** Operators of two or three characters, longest first so they win over their prefix. */
    private static final List<String> OPERATORS = List.of("<<=", ">>=", "??=", "=>", "==", "!=", "<=", ">=", "&&",
            "||", "++", "--", "+=", "-=", "*=", "/=", "%=", "&=", "|=", "^=", "<<", ">>", "??", "?.", "::", "->");

    /** Quotation marks that open and close a raw string literal. */
    private static final int RAW_DELIMITER = 3;

    /** Bits a window start is shifted to fit next to its hash in one long. */
    private static final int HASH_SHIFT = 32;

    /** Multiplier of the polynomial hash of a window. */
    private static final int HASH_MULTIPLIER = 31;

    /**
     * One token of the source.
     *
     * @param image the text of the token, which is what two blocks are compared by
     * @param line the line where the token starts, counted from 1
     */
    private record Token(String image, int line) {
    }

    /**
     * Creates the reader.
     */
    public CSharpDuplication() {
        // No state to initialize: every run works on its own token stream.
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public String tool() {
        return TOOL;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public String version() {
        return VERSION;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public String label() {
        return LABEL;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public List<CpdEngine.Duplicate> find(List<SourceFile> files, int minimumTokens) {
        checkLimits(files);
        List<Token> tokens = new ArrayList<>();
        List<Integer> fileOfToken = new ArrayList<>();
        for (int index = 0; index < files.size(); index++) {
            int before = tokens.size();
            tokenize(files.get(index).getContent(), tokens);
            for (int added = before; added < tokens.size(); added++) {
                fileOfToken.add(index);
            }
        }
        return findDuplicates(files, tokens, fileOfToken, Math.max(1, minimumTokens));
    }

    private void checkLimits(List<SourceFile> files) {
        long total = 0;
        for (SourceFile file : files) {
            total += file.getContent() == null ? 0 : file.getContent().length();
        }
        if (total > MAX_TOTAL_CHARACTERS) {
            throw new PmdUnavailableException("El proyecto supera " + MAX_TOTAL_CHARACTERS + " caracteres");
        }
    }

    private List<CpdEngine.Duplicate> findDuplicates(List<SourceFile> files, List<Token> tokens,
            List<Integer> fileOfToken, int minimumTokens) {
        int size = tokens.size();
        if (size < minimumTokens * 2) {
            return List.of();
        }
        int windows = size - minimumTokens + 1;
        long[] packed = new long[windows];
        for (int start = 0; start < windows; start++) {
            packed[start] = ((long) rollingHash(tokens, start, minimumTokens) << HASH_SHIFT) | start;
        }
        Arrays.sort(packed);
        Blocks blocks = new Blocks(files, tokens, fileOfToken, minimumTokens);
        int from = 0;
        while (from < windows) {
            int to = from + 1;
            long group = packed[from] >>> HASH_SHIFT;
            while (to < windows && packed[to] >>> HASH_SHIFT == group) {
                to++;
            }
            if (to - from > 1) {
                blocks.collect(packed, from, to);
            }
            from = to;
        }
        return ordered(blocks.duplicates());
    }

    private int rollingHash(List<Token> tokens, int start, int minimumTokens) {
        int hash = 1;
        for (int offset = 0; offset < minimumTokens; offset++) {
            hash = hash * HASH_MULTIPLIER + tokens.get(start + offset).image().hashCode();
        }
        return hash;
    }

    /**
     * The windows of one hash and what has already been reported. It is a class instead of a long list
     * of parameters because every group of duplicates works on the same state.
     */
    private static final class Blocks {

        /** The files of the solution. */
        private final List<SourceFile> files;

        /** Every token of the solution, in file order. */
        private final List<Token> tokens;

        /** The file each token belongs to. */
        private final List<Integer> fileOfToken;

        /** Smallest block that is reported. */
        private final int minimumTokens;

        /** Tokens already reported as part of a duplicate. */
        private final boolean[] consumed;

        /** The duplicates found so far. */
        private final List<CpdEngine.Duplicate> found = new ArrayList<>();

        private Blocks(List<SourceFile> sourceFiles, List<Token> allTokens, List<Integer> ownerOfToken,
                int smallestBlock) {
            this.files = sourceFiles;
            this.tokens = allTokens;
            this.fileOfToken = ownerOfToken;
            this.minimumTokens = smallestBlock;
            this.consumed = new boolean[allTokens.size()];
        }

        private List<CpdEngine.Duplicate> duplicates() {
            return found;
        }

        private void collect(long[] packed, int from, int to) {
            int[] starts = new int[to - from];
            for (int index = from; index < to; index++) {
                starts[index - from] = (int) packed[index];
            }
            for (int index = 0; index < starts.length; index++) {
                int start = starts[index];
                if (consumed[start]) {
                    continue;
                }
                int length = matchLength(starts, index);
                if (length < minimumTokens) {
                    continue;
                }
                List<CpdEngine.Occurrence> occurrences = new ArrayList<>();
                for (int other = index; other < starts.length; other++) {
                    int place = starts[other];
                    if (place + length <= tokens.size() && sameBlock(start, place, length)) {
                        occurrences.add(new CpdEngine.Occurrence(files.get(fileOfToken.get(place)).getPath(),
                                tokens.get(place).line(), tokens.get(place + length - 1).line()));
                        for (int at = place; at < place + length && at < consumed.length; at++) {
                            consumed[at] = true;
                        }
                    }
                }
                if (occurrences.size() > 1) {
                    found.add(new CpdEngine.Duplicate(length, merge(occurrences)));
                }
            }
        }

        private int matchLength(int[] starts, int index) {
            int start = starts[index];
            int length = minimumTokens;
            boolean extended = true;
            while (extended && start + length < tokens.size()) {
                String image = tokens.get(start + length).image();
                extended = false;
                for (int other = index + 1; other < starts.length; other++) {
                    int place = starts[other];
                    if (place + length < tokens.size() && tokens.get(place + length).image().equals(image)) {
                        extended = true;
                        break;
                    }
                }
                length += extended ? 1 : 0;
            }
            return length;
        }

        private boolean sameBlock(int first, int second, int length) {
            for (int offset = 0; offset < length; offset++) {
                if (!tokens.get(first + offset).image().equals(tokens.get(second + offset).image())) {
                    return false;
                }
            }
            return true;
        }

        private List<CpdEngine.Occurrence> merge(List<CpdEngine.Occurrence> occurrences) {
            List<CpdEngine.Occurrence> sorted = new ArrayList<>(occurrences);
            sorted.sort(Comparator.comparing(CpdEngine.Occurrence::file)
                    .thenComparingInt(CpdEngine.Occurrence::beginLine));
            List<CpdEngine.Occurrence> merged = new ArrayList<>();
            for (CpdEngine.Occurrence occurrence : sorted) {
                CpdEngine.Occurrence last = merged.isEmpty() ? null : merged.get(merged.size() - 1);
                boolean overlapping = last != null && last.file().equals(occurrence.file())
                        && occurrence.beginLine() <= last.endLine();
                if (overlapping) {
                    merged.set(merged.size() - 1, new CpdEngine.Occurrence(last.file(), last.beginLine(),
                            Math.max(last.endLine(), occurrence.endLine())));
                } else {
                    merged.add(occurrence);
                }
            }
            return List.copyOf(merged);
        }
    }

    private List<CpdEngine.Duplicate> ordered(List<CpdEngine.Duplicate> duplicates) {
        List<CpdEngine.Duplicate> sorted = new ArrayList<>(duplicates);
        sorted.sort(Comparator.comparing((CpdEngine.Duplicate duplicate) -> duplicate.occurrences().get(0).file())
                .thenComparingInt(duplicate -> duplicate.occurrences().get(0).beginLine())
                .thenComparingInt(CpdEngine.Duplicate::tokens));
        Map<String, CpdEngine.Duplicate> unique = new LinkedHashMap<>();
        for (CpdEngine.Duplicate duplicate : sorted) {
            CpdEngine.Occurrence first = duplicate.occurrences().get(0);
            unique.putIfAbsent(duplicate.tokens() + "|" + first.file() + ":" + first.beginLine(), duplicate);
        }
        return List.copyOf(unique.values());
    }

    private void tokenize(String content, List<Token> tokens) {
        int[] line = {1};
        int index = 0;
        int length = content.length();
        while (index < length) {
            char current = content.charAt(index);
            if (current == '\n') {
                line[0]++;
                index++;
            } else if (Character.isWhitespace(current)) {
                index++;
            } else if (current == '/' && index + 1 < length && content.charAt(index + 1) == '/') {
                while (index < length && content.charAt(index) != '\n') {
                    index++;
                }
            } else if (current == '/' && index + 1 < length && content.charAt(index + 1) == '*') {
                int end = content.indexOf("*/", index + 2);
                end = end < 0 ? length : end + 2;
                countLines(content, index, end, line);
                index = end;
            } else if (startsString(content, index)) {
                int begin = index;
                int end = endOfString(content, index);
                tokens.add(new Token(content.charAt(begin) == '$' ? "$\"" : "\"", line[0]));
                countLines(content, begin, end, line);
                index = end;
            } else if (current == '\'') {
                int end = endOfCharacter(content, index);
                tokens.add(new Token("'", line[0]));
                countLines(content, index, end, line);
                index = end;
            } else if (Character.isDigit(current)) {
                int begin = index;
                while (index < length && (Character.isLetterOrDigit(content.charAt(index))
                        || content.charAt(index) == '.' || content.charAt(index) == '_')) {
                    index++;
                }
                tokens.add(new Token(content.substring(begin, index), line[0]));
            } else if (Character.isLetter(current) || current == '_' || current == '@') {
                int begin = index;
                index++;
                while (index < length && (Character.isLetterOrDigit(content.charAt(index))
                        || content.charAt(index) == '_')) {
                    index++;
                }
                tokens.add(new Token(content.substring(begin, index), line[0]));
            } else {
                String operator = operatorAt(content, index);
                tokens.add(new Token(operator, line[0]));
                index += operator.length();
            }
        }
    }

    private static boolean startsString(String content, int index) {
        char current = content.charAt(index);
        if (current == '"') {
            return true;
        }
        if (current != '$' && current != '@') {
            return false;
        }
        int next = index + 1;
        while (next < content.length() && (content.charAt(next) == '$' || content.charAt(next) == '@')) {
            next++;
        }
        return next < content.length() && content.charAt(next) == '"';
    }

    private static int endOfString(String content, int start) {
        int index = start;
        boolean verbatim = false;
        while (index < content.length() && (content.charAt(index) == '@' || content.charAt(index) == '$')) {
            verbatim |= content.charAt(index) == '@';
            index++;
        }
        boolean raw = index + RAW_DELIMITER - 1 < content.length() && content.charAt(index) == '"'
                && content.charAt(index + 1) == '"' && content.charAt(index + RAW_DELIMITER - 1) == '"';
        if (raw) {
            int end = content.indexOf("\"\"\"", index + RAW_DELIMITER);
            return end < 0 ? content.length() : end + RAW_DELIMITER;
        }
        index++;
        while (index < content.length()) {
            char current = content.charAt(index);
            if (!verbatim && current == '\\' && index + 1 < content.length()) {
                index += 2;
            } else if (current == '"') {
                if (verbatim && index + 1 < content.length() && content.charAt(index + 1) == '"') {
                    index += 2;
                } else {
                    return index + 1;
                }
            } else {
                index++;
            }
        }
        return content.length();
    }

    private static int endOfCharacter(String content, int start) {
        int index = start + 1;
        while (index < content.length() && content.charAt(index) != '\'') {
            index += content.charAt(index) == '\\' && index + 1 < content.length() ? 2 : 1;
        }
        return Math.min(content.length(), index + 1);
    }

    private static void countLines(String content, int from, int to, int[] line) {
        for (int index = from; index < to && index < content.length(); index++) {
            if (content.charAt(index) == '\n') {
                line[0]++;
            }
        }
    }

    private static String operatorAt(String content, int index) {
        for (String operator : OPERATORS) {
            if (content.startsWith(operator, index)) {
                return operator;
            }
        }
        return String.valueOf(content.charAt(index));
    }
}
