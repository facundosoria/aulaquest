package ar.edu.utn.frc.tup.p4.assessment.similarity.domain;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Winnowing (Schleimer, Wilkerson and Aiken, 2003) over the tokens of {@link SourceTokenizer}: every k
 * consecutive tokens are hashed and, in each window of w hashes, the smallest one is kept. Two texts that share a
 * run of at least k + w - 1 tokens are guaranteed to share a fingerprint. The k-grams that also appear in the
 * starter are dropped, because the whole class received them, and so are the files a tool writes for every
 * student alike: the short test skeletons a front-end generator writes next to every component and the migrations
 * Entity Framework writes from the model. A longer test file or a hand-written migration of another stack is
 * compared, because it may be the very deliverable of the exercise.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidInstantiatingObjectsInLoops"})
public final class SourceFingerprinter {

    /** Mixing factor of the rolling combination of token hashes. */
    private static final long MIX = 1_000_003L;

    /** Extensions of the files that carry the logic of a solution. */
    private static final Set<String> CODE_EXTENSIONS = Set.of("java", "js", "jsx", "ts", "tsx", "py", "c", "h",
            "cpp", "cc", "hpp", "cs", "go", "rs", "kt", "rb", "php", "swift", "sql", "html", "css", "scss", "sh");

    /** Directories whose content is a dependency or a build output, never the student's work. */
    private static final List<String> EXCLUDED_DIRECTORIES = List.of("node_modules/", "target/", "build/", "dist/",
            "out/", ".git/", "vendor/", "__pycache__/", ".gradle/", ".idea/", "coverage/", "bin/", "obj/");

    /** Directory of the migrations Entity Framework writes from the model. */
    private static final String EF_MIGRATIONS = "/migrations/";

    /** What every migration Entity Framework writes refers to. */
    private static final String EF_MIGRATION_NAMESPACE = "Microsoft.EntityFrameworkCore.Migrations";

    /** Name parts of the test skeletons a front-end generator writes next to every component. */
    private static final List<String> GENERATED_TEST_PARTS = List.of(".spec.", ".test.");

    /** Most non-blank lines of a test file still taken as a generator skeleton; a longer one is written by hand. */
    private static final int SKELETON_MAX_LINES = 30;

    /** Name endings of the files a designer or a migration tool writes. */
    private static final List<String> GENERATED_SUFFIXES = List.of(".designer.cs", "modelsnapshot.cs");

    /** Marks in the first lines of a file that say a tool wrote it. */
    private static final List<String> GENERATED_MARKS = List.of("generated", "do not edit", "auto-generated");

    /** Lines inspected for a generated mark. */
    private static final int GENERATED_HEAD_LINES = 5;

    /** Longest file read; a bigger one is a data dump, not source. */
    private static final int MAX_FILE_CHARS = 400_000;

    private SourceFingerprinter() {
    }

    /**
     * Whether a file may carry the student's logic: a known code extension, outside dependency and build
     * directories, not minified, not a generator test skeleton, an Entity Framework migration or a designer file,
     * not written by a tool and of a sane size.
     * @param file the file
     * @return true when it is compared
     */
    public static boolean isComparable(SourceText file) {
        String path = file.path() == null ? "" : file.path().replace('\\', '/');
        String lower = path.toLowerCase(Locale.ROOT);
        int dot = lower.lastIndexOf('.');
        if (dot < 0 || !CODE_EXTENSIONS.contains(lower.substring(dot + 1)) || file.content() == null
                || file.content().length() > MAX_FILE_CHARS || lower.contains(".min.")) {
            return false;
        }
        String guarded = "/" + lower;
        if (EXCLUDED_DIRECTORIES.stream().anyMatch(directory -> guarded.contains("/" + directory))
                || GENERATED_SUFFIXES.stream().anyMatch(lower::endsWith)
                || isEfMigration(guarded, file.content())
                || isTestSkeleton(lower.substring(lower.lastIndexOf('/') + 1), file.content())) {
            return false;
        }
        String head = String.join("\n", file.content().lines().limit(GENERATED_HEAD_LINES).toList())
                .toLowerCase(Locale.ROOT);
        return GENERATED_MARKS.stream().noneMatch(head::contains);
    }

    private static boolean isEfMigration(String guarded, String content) {
        return guarded.endsWith(".cs") && guarded.contains(EF_MIGRATIONS) && content.contains(EF_MIGRATION_NAMESPACE);
    }

    private static boolean isTestSkeleton(String name, String content) {
        boolean script = name.endsWith(".ts") || name.endsWith(".js") || name.endsWith(".tsx") || name.endsWith(".jsx");
        return script && GENERATED_TEST_PARTS.stream().anyMatch(name::contains)
                && content.lines().filter(line -> !line.isBlank()).count() <= SKELETON_MAX_LINES;
    }

    /**
     * Hashes every k-gram of the starter, the text nobody wrote.
     * @param starter the starter files
     * @param k tokens per k-gram
     * @return the hashes of all its k-grams
     */
    public static Set<Long> kgramHashes(List<SourceText> starter, int k) {
        Set<Long> hashes = new HashSet<>();
        for (SourceText file : starter) {
            if (isComparable(file)) {
                long[] grams = grams(SourceTokenizer.tokenize(file.path(), file.content()), k);
                for (long gram : grams) {
                    hashes.add(gram);
                }
            }
        }
        return hashes;
    }

    /**
     * Fingerprints a submission.
     * @param files the submitted files
     * @param starterHashes k-gram hashes of the starter, removed from the result
     * @param k tokens per k-gram
     * @param window k-grams per winnowing window
     * @return the fingerprints
     */
    public static FingerprintSet fingerprint(List<SourceText> files, Set<Long> starterHashes, int k, int window) {
        List<String> paths = new ArrayList<>();
        List<Fingerprint> prints = new ArrayList<>();
        int effective = 0;
        for (SourceText file : files) {
            if (!isComparable(file)) {
                continue;
            }
            List<Token> tokens = SourceTokenizer.tokenize(file.path(), file.content());
            long[] grams = grams(tokens, k);
            for (long gram : grams) {
                effective += starterHashes.contains(gram) ? 0 : 1;
            }
            int fileIndex = paths.size();
            winnow(tokens, grams, k, window, fileIndex, prints);
            prints.removeIf(print -> print.file() == fileIndex && starterHashes.contains(print.hash()));
            paths.add(file.path());
        }
        return new FingerprintSet(paths, prints, effective);
    }

    private static long[] grams(List<Token> tokens, int k) {
        int count = Math.max(0, tokens.size() - k + 1);
        long[] grams = new long[count];
        for (int start = 0; start < count; start++) {
            long value = 0;
            for (int offset = 0; offset < k; offset++) {
                value = value * MIX + tokens.get(start + offset).hash();
            }
            grams[start] = value;
        }
        return grams;
    }

    private static void winnow(List<Token> tokens, long[] grams, int k, int window, int fileIndex,
            List<Fingerprint> out) {
        int selected = -1;
        for (int start = 0; start + window <= grams.length || start == 0 && grams.length > 0; start++) {
            int end = Math.min(start + window, grams.length);
            int minimum = end - 1;
            for (int position = end - 1; position >= start; position--) {
                if (grams[position] < grams[minimum]) {
                    minimum = position;
                }
            }
            if (minimum != selected) {
                selected = minimum;
                out.add(new Fingerprint(grams[minimum], fileIndex, tokens.get(minimum).line(),
                        tokens.get(minimum + k - 1).line(), minimum));
            }
            if (end == grams.length) {
                break;
            }
        }
    }
}
