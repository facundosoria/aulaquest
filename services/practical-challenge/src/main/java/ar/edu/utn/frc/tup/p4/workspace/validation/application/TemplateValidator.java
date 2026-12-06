package ar.edu.utn.frc.tup.p4.workspace.validation.application;

import ar.edu.utn.frc.tup.p4.workspace.application.TemplateContentFacts;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitTreeEntry;
import ar.edu.utn.frc.tup.p4.workspace.validation.composition.CompositionAnalyzer;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.DiagnosticCategory;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.DiagnosticSeverity;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateDiagnostic;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateTree;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateValidationReport;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateValidationRule;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.ValidationContext;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.ValidationLimits;
import ar.edu.utn.frc.tup.p4.workspace.validation.rules.BinaryFiles;
import ar.edu.utn.frc.tup.p4.workspace.validation.rules.ProjectDetector;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The engine of the static validation. It runs the rules in stages over the inventory of two exact commits and the
 * content of the few files it reads, within a time budget, and assembles the report. It executes nothing of the
 * repository, calls no other service and keeps no state: a rule that fails internally is reported as an
 * infrastructure problem, never as invalid content.
 */
@Component
@SuppressWarnings({"PMD.AvoidInstantiatingObjectsInLoops", "PMD.CommentSize"})
public final class TemplateValidator {

    /** Version of the rule set; part of the identity of a stored report. */
    public static final String VERSION = "2";

    /** Most findings one report keeps; the rest are counted in a final INFO. */
    public static final int MAX_DIAGNOSTICS = 300;

    /** Nanoseconds in a millisecond, to turn the time budget into a deadline. */
    private static final long NANOS_PER_MILLI = 1_000_000L;

    /** Code of the findings the engine itself raises. */
    private static final String ENGINE_CODE = "VAL-000";

    /** Rules, ordered by stage and code. */
    private final List<TemplateValidationRule> rules;

    /** Clock of the reports and of the time budget. */
    private final Clock clock;

    /** Summarizes the composition of the template for the report, null when the engine runs without compositions. */
    private final CompositionAnalyzer composition;

    /**
     * Creates the engine with every rule bean, ordered by stage and code.
     * @param ruleBeans the rules
     * @param systemClock the clock of the report and of the time budget
     * @param analyzer reads the composition of the template for the summary of the report
     */
    @Autowired
    public TemplateValidator(List<TemplateValidationRule> ruleBeans, Clock systemClock, CompositionAnalyzer analyzer) {
        this.rules = ruleBeans.stream().sorted(Comparator.comparing(TemplateValidationRule::stage)
                .thenComparing(TemplateValidationRule::code)).toList();
        this.clock = systemClock;
        this.composition = analyzer;
    }

    /**
     * Creates the engine without the composition summary.
     * @param ruleBeans the rules
     * @param systemClock the clock of the report and of the time budget
     */
    public TemplateValidator(List<TemplateValidationRule> ruleBeans, Clock systemClock) {
        this(ruleBeans, systemClock, null);
    }

    /**
     * Validates two exact commits.
     * @param facts what the challenge declares about its template
     * @param main the inventory of the public branch
     * @param tests the inventory of the private branch, {@link TemplateTree#absent} when it does not exist
     * @param limits the bounds of the validation
     * @param source reads the bytes of the files the validator chooses
     * @param missingContent the pieces the layout requires that the commits lack
     * @return the report
     */
    public TemplateValidationReport validate(TemplateContentFacts facts, TemplateTree main, TemplateTree tests,
            ValidationLimits limits, BlobSource source, List<String> missingContent) {
        long deadline = System.nanoTime() + limits.timeBudgetMillis() * NANOS_PER_MILLI;
        List<TemplateDiagnostic> found = new ArrayList<>();
        ValidationContext inventory = new ValidationContext(facts, main, tests, limits, Map.of(), missingContent);
        run(TemplateValidationRule.Stage.INVENTORY, inventory, deadline, found);
        Map<String, byte[]> blobs = read(inventory, source, limits);
        ValidationContext full = new ValidationContext(facts, main, tests, limits, blobs, missingContent);
        run(TemplateValidationRule.Stage.CONTENT, full, deadline, found);
        run(TemplateValidationRule.Stage.STRUCTURE, full, deadline, found);
        List<TemplateDiagnostic> ordered = ordered(found);
        // El estado y los conteos salen de TODOS los hallazgos; el tope solo recorta el detalle que se muestra.
        TemplateValidationReport report = TemplateValidationReport.assemble(VERSION, main.commitSha(),
                tests.commitSha(), inventoryOf(full), ordered, ProjectDetector.detect(full.trees()), clock.instant())
                .withDiagnostics(shown(ordered));
        return composition == null ? report : report.withComposition(composition.summary(full));
    }

    private void run(TemplateValidationRule.Stage stage, ValidationContext context, long deadline,
            List<TemplateDiagnostic> found) {
        for (TemplateValidationRule rule : rules) {
            if (rule.stage() != stage) {
                continue;
            }
            if (System.nanoTime() > deadline) {
                found.add(engineFailure("The validation exceeded its time budget before rule " + rule.code()));
                return;
            }
            try {
                found.addAll(rule.evaluate(context));
            } catch (RuntimeException failure) {
                found.add(engineFailure("Rule " + rule.code() + " failed internally"));
            }
        }
    }

    private Map<String, byte[]> read(ValidationContext inventory, BlobSource source, ValidationLimits limits) {
        Map<String, byte[]> blobs = new HashMap<>();
        // Un inventario fuera de límites ya es INV-004: no se baja contenido de lo que igual se rechaza.
        if (!limits.allows(inventory.main()) || !limits.allows(inventory.tests())) {
            return blobs;
        }
        Map<TemplateTree, List<GitTreeEntry>> byTree = new LinkedHashMap<>();
        for (BlobSelection.Candidate candidate : BlobSelection.select(inventory.trees(), limits)) {
            byTree.computeIfAbsent(candidate.tree(), tree -> new ArrayList<>()).add(candidate.entry());
        }
        byTree.forEach((tree, entries) -> source.read(tree, entries, limits.maxReadBytes())
                .forEach((path, bytes) -> blobs.put(ValidationContext.key(tree.branch(), path), bytes)));
        return blobs;
    }

    private static TemplateValidationReport.Inventory inventoryOf(ValidationContext context) {
        int files = 0;
        long bytes = 0;
        int binaries = 0;
        for (TemplateTree tree : context.trees()) {
            for (GitTreeEntry entry : tree.entries()) {
                files++;
                bytes += entry.sizeBytes() == null ? 0 : entry.sizeBytes();
                if (BinaryFiles.isBinary(entry, context.blob(tree, entry.path()).orElse(null))) {
                    binaries++;
                }
            }
        }
        return new TemplateValidationReport.Inventory(files, bytes, binaries);
    }

    private static List<TemplateDiagnostic> ordered(List<TemplateDiagnostic> found) {
        return found.stream()
                .sorted(Comparator.comparing(TemplateDiagnostic::severity)
                        .thenComparing(diagnostic -> diagnostic.category() == DiagnosticCategory.INFRASTRUCTURE ? 0 : 1)
                        .thenComparing(TemplateDiagnostic::code)
                        .thenComparing(diagnostic -> diagnostic.path() == null ? "" : diagnostic.path())).toList();
    }

    // Lista a lo sumo MAX_DIAGNOSTICS, las más graves primero, y cuenta las que quedan afuera por severidad.
    private static List<TemplateDiagnostic> shown(List<TemplateDiagnostic> ordered) {
        if (ordered.size() <= MAX_DIAGNOSTICS) {
            return ordered;
        }
        List<TemplateDiagnostic> kept = new ArrayList<>(ordered.subList(0, MAX_DIAGNOSTICS));
        List<TemplateDiagnostic> left = ordered.subList(MAX_DIAGNOSTICS, ordered.size());
        kept.add(TemplateDiagnostic.info(ENGINE_CODE, DiagnosticCategory.INVALID_CONTENT, null, null,
                left.size() + " more findings were left out of the report (" + countOf(left, DiagnosticSeverity.ERROR)
                        + " errors, " + countOf(left, DiagnosticSeverity.WARN) + " warnings, "
                        + countOf(left, DiagnosticSeverity.INFO) + " notes)"));
        return kept;
    }

    private static long countOf(List<TemplateDiagnostic> findings, DiagnosticSeverity severity) {
        return findings.stream().filter(diagnostic -> diagnostic.severity() == severity).count();
    }

    private static TemplateDiagnostic engineFailure(String message) {
        return new TemplateDiagnostic(ENGINE_CODE, DiagnosticSeverity.ERROR, DiagnosticCategory.INFRASTRUCTURE, null,
                null, message, "Try the validation again; if it keeps failing, report it to the platform team.",
                false);
    }
}
