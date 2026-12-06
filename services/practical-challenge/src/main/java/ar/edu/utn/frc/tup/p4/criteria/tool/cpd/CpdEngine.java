package ar.edu.utn.frc.tup.p4.criteria.tool.cpd;

import ar.edu.utn.frc.tup.p4.criteria.tool.pmd.PmdUnavailableException;
import ar.edu.utn.frc.tup.p4.engine.SourceFile;

import net.sourceforge.pmd.PMDVersion;
import net.sourceforge.pmd.cpd.CPDConfiguration;
import net.sourceforge.pmd.cpd.CpdAnalysis;
import net.sourceforge.pmd.cpd.Mark;
import net.sourceforge.pmd.cpd.Match;
import net.sourceforge.pmd.lang.document.FileId;
import net.sourceforge.pmd.lang.document.FileLocation;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Finds duplicated code with CPD, the copy-paste detector that comes with PMD, in this process. CPD
 * works on the tokens of the language, so renamed layout and comments do not hide a copy. A run has the
 * same hard limits as the PMD runs; going over them leaves the criterion pending.
 */
@SuppressWarnings({"PMD.AvoidInstantiatingObjectsInLoops", "PMD.CommentSize", "PMD.PreserveStackTrace"})
public final class CpdEngine {

    /** Name of the tool in the evidence. */
    public static final String TOOL = "cpd";

    /** Most files in one run. */
    public static final int MAX_FILES = 300;

    /** Largest file, in characters. */
    public static final int MAX_FILE_CHARACTERS = 300_000;

    /** Most characters in one run. */
    public static final int MAX_TOTAL_CHARACTERS = 3_000_000;

    /** Time a run may take. */
    private static final long DEFAULT_TIMEOUT_MILLIS = 30_000;

    /** Runs that may go on at the same time. */
    private static final int CONCURRENT_RUNS = 2;

    /** Runs that may wait for a free slot. */
    private static final int QUEUED_RUNS = 4;

    /** Seconds an idle worker thread is kept. */
    private static final long KEEP_ALIVE_SECONDS = 60;

    /** Shared, bounded pool. */
    private static final ThreadPoolExecutor POOL = new ThreadPoolExecutor(CONCURRENT_RUNS, CONCURRENT_RUNS,
            KEEP_ALIVE_SECONDS, TimeUnit.SECONDS, new LinkedBlockingQueue<>(QUEUED_RUNS), runnable -> {
                Thread thread = new Thread(runnable, "criteria-cpd");
                thread.setDaemon(true);
                return thread;
            });

    /** Time a run may take. */
    private final long timeoutMillis;

    /**
     * One place of a duplicated block.
     *
     * @param file path of the file
     * @param beginLine first line of the block in the file
     * @param endLine last line of the block in the file
     */
    public record Occurrence(String file, int beginLine, int endLine) {
    }

    /**
     * A block that appears more than once.
     *
     * @param tokens size of the block in tokens
     * @param occurrences every place where it appears, sorted by file and line
     */
    public record Duplicate(int tokens, List<Occurrence> occurrences) {
    }

    /**
     * Creates the engine with the default time limit.
     */
    public CpdEngine() {
        this(DEFAULT_TIMEOUT_MILLIS);
    }

    /**
     * Creates the engine with a time limit.
     * @param timeout milliseconds a run may take
     */
    public CpdEngine(long timeout) {
        this.timeoutMillis = timeout;
    }

    /**
     * Exact version of the library, which is the one of PMD.
     * @return the version
     */
    public static String version() {
        return PMDVersion.VERSION;
    }

    /**
     * Finds the duplicated blocks.
     * @param files the files of one language
     * @param languageId id of the language in CPD, such as {@code java} or {@code ecmascript}
     * @param minimumTokens smallest duplicated block that is reported
     * @return the duplicates, in a stable order
     * @throws PmdUnavailableException if the solution is over the limits, the run timed out or CPD failed
     */
    public List<Duplicate> analyze(List<SourceFile> files, String languageId, int minimumTokens) {
        checkLimits(files);
        Future<List<Duplicate>> run;
        try {
            run = POOL.submit(() -> execute(files, languageId, minimumTokens));
        } catch (RejectedExecutionException busy) {
            throw new PmdUnavailableException("La detección de duplicación está ocupada; se reintenta más tarde",
                    busy);
        }
        try {
            return run.get(timeoutMillis, TimeUnit.MILLISECONDS);
        } catch (TimeoutException late) {
            run.cancel(true);
            throw new PmdUnavailableException("La detección de duplicación superó el tiempo máximo", late);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            run.cancel(true);
            throw new PmdUnavailableException("La detección de duplicación fue interrumpida", interrupted);
        } catch (ExecutionException failure) {
            throw new PmdUnavailableException("CPD falló al analizar el proyecto", failure.getCause());
        }
    }

    private void checkLimits(List<SourceFile> files) {
        if (files.size() > MAX_FILES) {
            throw new PmdUnavailableException("El proyecto tiene más de " + MAX_FILES + " archivos para comparar");
        }
        long total = 0;
        for (SourceFile file : files) {
            int size = file.getContent() == null ? 0 : file.getContent().length();
            if (size > MAX_FILE_CHARACTERS) {
                throw new PmdUnavailableException("El archivo " + file.getPath() + " supera "
                        + MAX_FILE_CHARACTERS + " caracteres");
            }
            total += size;
        }
        if (total > MAX_TOTAL_CHARACTERS) {
            throw new PmdUnavailableException("El proyecto supera " + MAX_TOTAL_CHARACTERS + " caracteres");
        }
    }

    private List<Duplicate> execute(List<SourceFile> files, String languageId, int minimumTokens) {
        CPDConfiguration configuration = new CPDConfiguration();
        configuration.setOnlyRecognizeLanguage(configuration.getLanguageRegistry().getLanguageById(languageId));
        configuration.setMinimumTileSize(minimumTokens);
        List<Duplicate> duplicates = new ArrayList<>();
        try (CpdAnalysis analysis = CpdAnalysis.create(configuration)) {
            for (SourceFile file : files) {
                analysis.files().addSourceFile(FileId.fromPathLikeString(file.getPath()), file.getContent());
            }
            analysis.performAnalysis(report -> {
                for (Match match : report.getMatches()) {
                    List<Occurrence> occurrences = new ArrayList<>();
                    for (Mark mark : match) {
                        FileLocation location = mark.getLocation();
                        occurrences.add(new Occurrence(location.getFileId().getOriginalPath(),
                                location.getStartLine(), location.getEndLine()));
                    }
                    occurrences.sort(Comparator.comparing(Occurrence::file).thenComparingInt(Occurrence::beginLine));
                    duplicates.add(new Duplicate(match.getTokenCount(), List.copyOf(occurrences)));
                }
            });
        } catch (java.io.IOException failure) {
            throw new IllegalStateException("CPD could not be closed", failure);
        }
        duplicates.sort(Comparator.comparing((Duplicate duplicate) -> duplicate.occurrences().get(0).file())
                .thenComparingInt(duplicate -> duplicate.occurrences().get(0).beginLine())
                .thenComparingInt(Duplicate::tokens));
        return List.copyOf(duplicates);
    }
}
