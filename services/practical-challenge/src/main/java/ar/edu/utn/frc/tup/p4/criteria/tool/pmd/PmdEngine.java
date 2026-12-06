package ar.edu.utn.frc.tup.p4.criteria.tool.pmd;

import ar.edu.utn.frc.tup.p4.engine.SourceFile;

import net.sourceforge.pmd.PMDConfiguration;
import net.sourceforge.pmd.PMDVersion;
import net.sourceforge.pmd.PmdAnalysis;
import net.sourceforge.pmd.lang.document.FileId;
import net.sourceforge.pmd.lang.rule.Rule;
import net.sourceforge.pmd.lang.rule.RuleSet;
import net.sourceforge.pmd.lang.rule.RuleSetLoader;
import net.sourceforge.pmd.properties.PropertyDescriptor;
import net.sourceforge.pmd.reporting.Report;
import net.sourceforge.pmd.reporting.RuleViolation;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Runs rules of PMD 7 in this process on the Java files of a solution, without running the code of
 * the student. A run has hard limits: how many files, how big, how long, and how many runs at once.
 * Going over any of them is not a failure of the student: it answers with {@link PmdUnavailableException}
 * and the criterion stays pending.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.PreserveStackTrace"})
public final class PmdEngine {

    /** Name of the tool in the evidence. */
    public static final String TOOL = "pmd";

    /** Most Java files in one run. */
    public static final int MAX_FILES = 300;

    /** Largest Java file, in characters. */
    public static final int MAX_FILE_CHARACTERS = 300_000;

    /** Most characters in one run. */
    public static final int MAX_TOTAL_CHARACTERS = 3_000_000;

    /** Time a run may take. */
    private static final long DEFAULT_TIMEOUT_MILLIS = 30_000;

    /** Analyses that may run at the same time. */
    private static final int CONCURRENT_RUNS = 2;

    /** Analyses that may wait for a free slot. */
    private static final int QUEUED_RUNS = 4;

    /** Seconds an idle worker thread is kept. */
    private static final long KEEP_ALIVE_SECONDS = 60;

    /** Shared, bounded pool: PMD is CPU heavy and must not take over the service. */
    private static final ThreadPoolExecutor POOL = new ThreadPoolExecutor(CONCURRENT_RUNS, CONCURRENT_RUNS,
            KEEP_ALIVE_SECONDS, TimeUnit.SECONDS, new LinkedBlockingQueue<>(QUEUED_RUNS), runnable -> {
                Thread thread = new Thread(runnable, "criteria-pmd");
                thread.setDaemon(true);
                return thread;
            });

    /** Time a run may take. */
    private final long timeoutMillis;

    /**
     * Creates the engine with the default time limit.
     */
    public PmdEngine() {
        this(DEFAULT_TIMEOUT_MILLIS);
    }

    /**
     * Creates the engine with a time limit.
     * @param timeout milliseconds a run may take
     */
    public PmdEngine(long timeout) {
        this.timeoutMillis = timeout;
    }

    /**
     * Exact version of the PMD library in use.
     * @return the version, such as {@code 7.28.0}
     */
    public static String version() {
        return PMDVersion.VERSION;
    }

    /**
     * Runs the rules on the files.
     * @param files the Java files of the solution
     * @param rules the rules to run, from the curated catalog
     * @return the violations, in a stable order
     * @throws PmdUnavailableException if the solution is over the limits, the run timed out or PMD failed
     */
    public PmdResult analyze(List<SourceFile> files, List<PmdRule> rules) {
        checkLimits(files);
        Future<PmdResult> run;
        try {
            run = POOL.submit(() -> execute(files, rules));
        } catch (RejectedExecutionException busy) {
            throw new PmdUnavailableException("El análisis de código está ocupado; se reintenta más tarde", busy);
        }
        try {
            return run.get(timeoutMillis, TimeUnit.MILLISECONDS);
        } catch (TimeoutException late) {
            run.cancel(true);
            throw new PmdUnavailableException("El análisis de código superó el tiempo máximo", late);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            run.cancel(true);
            throw new PmdUnavailableException("El análisis de código fue interrumpido", interrupted);
        } catch (ExecutionException failure) {
            throw new PmdUnavailableException("PMD falló al analizar el proyecto", failure.getCause());
        }
    }

    private void checkLimits(List<SourceFile> files) {
        if (files.size() > MAX_FILES) {
            throw new PmdUnavailableException("El proyecto tiene más de " + MAX_FILES + " archivos Java");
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
            throw new PmdUnavailableException("El proyecto supera " + MAX_TOTAL_CHARACTERS + " caracteres de Java");
        }
    }

    private PmdResult execute(List<SourceFile> files, List<PmdRule> rules) {
        PMDConfiguration configuration = new PMDConfiguration();
        configuration.setDefaultLanguageVersion(configuration.getLanguageRegistry().getLanguageById("java")
                .getLatestVersion());
        try (PmdAnalysis analysis = PmdAnalysis.create(configuration)) {
            analysis.addRuleSet(RuleSet.create("criteria", "Curated criteria rules", "criteria.xml", List.of(),
                    List.of(), loadRules(analysis.newRuleSetLoader(), rules)));
            for (SourceFile file : files) {
                analysis.files().addSourceFile(FileId.fromPathLikeString(file.getPath()), file.getContent());
            }
            Report report = analysis.performAnalysisAndCollectReport();
            List<PmdViolation> violations = new ArrayList<>(report.getViolations().stream()
                    .map(PmdEngine::toViolation).toList());
            violations.sort(Comparator.comparing(PmdViolation::file).thenComparingInt(PmdViolation::line)
                    .thenComparing(PmdViolation::rule).thenComparing(PmdViolation::message));
            List<String> unparsed = report.getProcessingErrors().stream()
                    .map(error -> error.getFileId().getOriginalPath()).distinct().sorted().toList();
            return new PmdResult(List.copyOf(violations), unparsed, files.size());
        }
    }

    private List<Rule> loadRules(RuleSetLoader loader, List<PmdRule> wanted) {
        Map<String, RuleSet> byCategory = new HashMap<>();
        List<Rule> loaded = new ArrayList<>();
        for (PmdRule spec : wanted) {
            RuleSet category = byCategory.computeIfAbsent(spec.category(),
                    name -> loader.loadFromResource("category/java/" + name + ".xml"));
            Rule rule = category.getRuleByName(spec.name());
            if (rule == null) {
                throw new IllegalStateException("PMD " + version() + " has no rule " + spec.category() + "/"
                        + spec.name());
            }
            spec.properties().forEach((property, value) -> setProperty(rule, property, value));
            loaded.add(rule);
        }
        return loaded;
    }

    @SuppressWarnings("unchecked")
    private static <T> void setProperty(Rule rule, String property, String value) {
        PropertyDescriptor<T> descriptor = (PropertyDescriptor<T>) rule.getPropertyDescriptor(property);
        if (descriptor == null) {
            throw new IllegalStateException("The rule " + rule.getName() + " has no property " + property);
        }
        rule.setProperty(descriptor, descriptor.serializer().fromString(value));
    }

    private static PmdViolation toViolation(RuleViolation violation) {
        Map<String, String> info = violation.getAdditionalInfo();
        return new PmdViolation(violation.getFileId().getOriginalPath(), violation.getBeginLine(),
                violation.getRule().getName(), violation.getDescription(), info.get("methodName"),
                info.get("className"), info.get("variableName"));
    }
}
