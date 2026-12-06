package ar.edu.utn.frc.tup.p4.refactoring.application;

import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.RefactoringStaticAnalysis;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StaticAnalysisReport;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StaticAnalyzerRegistry;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StyleCheck;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaProjectLayout;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ProjectLayout;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.refactoring.domain.InvalidRefactoringPolicyException;
import ar.edu.utn.frc.tup.p4.refactoring.domain.RefactoringMetrics;
import ar.edu.utn.frc.tup.p4.refactoring.domain.RefactoringPolicy;
import ar.edu.utn.frc.tup.p4.refactoring.domain.RefactoringPolicyParser;
import ar.edu.utn.frc.tup.p4.refactoring.domain.RefactoringSourceSet;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Computes the deterministic metrics of a refactoring source tree and reads
 * its hidden policy manifest. It runs no tests and touches no external system.
 */
@Component
public class RefactoringAnalyzer {

    /** Hidden policy manifest names, as the tests branch may expose them. */
    private static final List<String> POLICY_PATHS = List.of("tests/refactoring.yml", "refactoring.yml");

    /** Refactoring analyzers, keyed by language. */
    private final RefactoringStaticAnalysis analyzers;

    /**
     * Creates the analyzer with the refactoring capability.
     * @param capability the refactoring analyzers
     */
    @Autowired
    public RefactoringAnalyzer(RefactoringStaticAnalysis capability) {
        this.analyzers = capability;
    }

    /**
     * Creates the analyzer over a registry, for tests and legacy wiring.
     * @param registry the analyzer registry
     */
    public RefactoringAnalyzer(StaticAnalyzerRegistry registry) {
        this(new RefactoringStaticAnalysis(registry));
    }

    /**
     * Computes the metrics of the Java sources of a project with the Java defaults.
     * @param files the project files
     * @return the metrics, or empty when no source exists or no analyzer applies
     */
    public Optional<RefactoringMetrics> metrics(List<WorkspaceFile> files) {
        return metrics(ProgrammingLanguage.JAVA, JavaProjectLayout.INSTANCE, StyleCheck.defaults(), files);
    }

    /**
     * Computes the metrics of the refactorable sources of a project.
     * @param language the challenge language
     * @param layout the challenge language layout
     * @param styleChecks the style checks the rubric evaluates
     * @param files the project files
     * @return the metrics, or empty when no source exists or no analyzer applies
     */
    public Optional<RefactoringMetrics> metrics(ProgrammingLanguage language, ProjectLayout layout,
            Set<StyleCheck> styleChecks, List<WorkspaceFile> files) {
        List<SourceFile> sources = RefactoringSourceSet.analysisFiles(layout, files).stream()
                .map(file -> SourceFile.builder().path(file.path()).content(file.content()).build())
                .toList();
        if (sources.isEmpty()) {
            return Optional.empty();
        }
        return analyzers.analyze(language, sources, styleChecks)
                .map(StaticAnalysisReport.class::cast)
                .flatMap(RefactoringMetrics::from);
    }

    /**
     * Reads the raw policy manifest of a template, from either branch.
     * @param files the template files
     * @return the manifest content, or empty when it is missing or blank
     */
    public Optional<String> policyManifest(List<WorkspaceFile> files) {
        return files.stream()
                .filter(file -> file.path() != null && isPolicyPath(file.path()))
                .map(WorkspaceFile::content)
                .filter(content -> content != null && !content.isBlank())
                .findFirst();
    }

    /**
     * Reads the policy manifest of a template, from either branch.
     * @param files the template files
     * @return the policy, or empty when the manifest is missing or invalid
     */
    public Optional<RefactoringPolicy> policy(List<WorkspaceFile> files) {
        return policyManifest(files).flatMap(RefactoringAnalyzer::parse);
    }

    private static boolean isPolicyPath(String path) {
        String normalized = normalize(path);
        return POLICY_PATHS.contains(normalized) || normalized.endsWith("/tests/refactoring.yml");
    }

    private static Optional<RefactoringPolicy> parse(String content) {
        try {
            return Optional.of(RefactoringPolicyParser.parse(content));
        } catch (InvalidRefactoringPolicyException invalid) {
            return Optional.empty();
        }
    }

    private static String normalize(String path) {
        return path.replace('\\', '/');
    }
}
