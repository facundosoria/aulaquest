package ar.edu.utn.frc.tup.p4.engine.staticanalysis;

import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionType;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackItem;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackItem.CodeLocation;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackMessages;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackSeverity;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackSource;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.js.JsProject;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.js.JsProject.JsClass;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.js.JsProject.JsFile;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.js.JsProject.JsFunction;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.js.JsProject.JsName;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.js.JsProject.Literal;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.js.JsProject.Spot;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.js.JsProject.TopLevel;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Static analyzer for JavaScript, built on the tree-sitter parser the rubric criteria already use.
 * It scores complexity from branching and nesting, and style from naming, function length, duplicated
 * literals and the optional checks the rubric selects. It never executes the source.
 *
 * <p>It is registered only in the refactoring static-analysis capability, so the dimensions of a
 * JavaScript algorithms challenge do not change.
 */
@SuppressWarnings({"PMD.GodClass", "PMD.TooManyMethods", "PMD.CommentSize", "PMD.AvoidInstantiatingObjectsInLoops"})
public final class JavaScriptStaticAnalyzer implements StaticAnalyzer {

    /** Highest possible value of a static score. */
    private static final BigDecimal MAX_SCORE = BigDecimal.valueOf(100);

    /** Decimal places kept in a static score. */
    private static final int SCORE_SCALE = 2;

    /** Points subtracted per decision point above a straight-line function. */
    private static final BigDecimal COMPLEXITY_PENALTY_PER_BRANCH = BigDecimal.valueOf(6);

    /** Points subtracted per nesting level. */
    private static final BigDecimal NESTING_PENALTY_PER_LEVEL = BigDecimal.valueOf(8);

    /** Points subtracted per naming violation. */
    private static final BigDecimal NAMING_PENALTY = BigDecimal.valueOf(10);

    /** Points subtracted per function over the line threshold. */
    private static final BigDecimal LONG_FUNCTION_PENALTY = BigDecimal.valueOf(8);

    /** Points subtracted per duplicated literal. */
    private static final BigDecimal DUPLICATE_LITERAL_PENALTY = BigDecimal.valueOf(5);

    /** Points subtracted per unused top-level declaration. */
    private static final BigDecimal UNUSED_CODE_PENALTY = BigDecimal.valueOf(5);

    /** Points subtracted per empty catch. */
    private static final BigDecimal EMPTY_CATCH_PENALTY = BigDecimal.valueOf(8);

    /** Points subtracted per console call or debugger statement. */
    private static final BigDecimal DEBUG_PENALTY = BigDecimal.valueOf(5);

    /** Points subtracted per oversized class. */
    private static final BigDecimal LARGE_CLASS_PENALTY = BigDecimal.valueOf(8);

    /** Line span above which a function is considered too long. */
    private static final int LONG_FUNCTION_LINE_THRESHOLD = 30;

    /** Minimum length of a literal that counts towards duplication. */
    private static final int MIN_DUPLICATE_LITERAL_LENGTH = 3;

    /** Occurrences a literal needs before it is considered duplicated. */
    private static final int SINGLE_OCCURRENCE = 1;

    /** Nesting depth from which a function gets a finding. */
    private static final int NESTING_REPORT_THRESHOLD = 3;

    /** Cyclomatic complexity above which a function gets a finding. */
    private static final int CYCLOMATIC_REPORT_THRESHOLD = 5;

    /** Methods a class may declare before it is considered too large. */
    private static final int LARGE_CLASS_METHOD_THRESHOLD = 15;

    /** Lines a file may hold before its classes are considered too large. */
    private static final int LARGE_CLASS_LINE_THRESHOLD = 300;

    /** Expected naming convention for classes. */
    private static final Pattern PASCAL_CASE = Pattern.compile("^[A-Z][a-zA-Z0-9]*$");

    /** Expected naming convention for functions, variables and fields. */
    private static final Pattern CAMEL_CASE = Pattern.compile("^[a-z][a-zA-Z0-9]*$");

    /** Expected naming convention for top-level constants. */
    private static final Pattern CONSTANT_CASE = Pattern.compile("^[A-Z][A-Z0-9_]*$");

    /** Texts of the findings. */
    private final FeedbackMessages messages;

    /** The grammar the files are read with: JavaScript, or TypeScript for the same rules over its own sources. */
    private final JsProject.Dialect dialect;

    /** Creates a JavaScript analyzer whose findings are written in the language of the student. */
    public JavaScriptStaticAnalyzer() {
        this(FeedbackMessages.forStudent());
    }

    /**
     * Creates a JavaScript analyzer that reads the texts of its findings from the given bundle.
     * @param feedbackMessages the texts of the findings
     */
    public JavaScriptStaticAnalyzer(FeedbackMessages feedbackMessages) {
        this(JsProject.Dialect.JAVASCRIPT, feedbackMessages);
    }

    /**
     * Creates an analyzer of a dialect that reads the texts of its findings from the given bundle.
     * @param readDialect JavaScript or TypeScript
     * @param feedbackMessages the texts of the findings
     */
    public JavaScriptStaticAnalyzer(JsProject.Dialect readDialect, FeedbackMessages feedbackMessages) {
        this.dialect = readDialect;
        this.messages = feedbackMessages;
    }

    /**
     * Creates the TypeScript analyzer: the rules of the JavaScript one over the TypeScript grammar.
     * @return an analyzer of {@code .ts} sources whose findings are written in the language of the student
     */
    public static JavaScriptStaticAnalyzer typeScript() {
        return new JavaScriptStaticAnalyzer(JsProject.Dialect.TYPESCRIPT, FeedbackMessages.forStudent());
    }

    /** {@inheritDoc} */
    @Override
    public ProgrammingLanguage language() {
        return dialect.language();
    }

    /** {@inheritDoc} */
    @Override
    public StaticAnalysisReport analyze(List<SourceFile> files) {
        return analyze(files, StyleCheck.defaults());
    }

    /** {@inheritDoc} */
    @Override
    public Set<StyleCheck> styleCatalog() {
        return StyleCheck.all();
    }

    /** {@inheritDoc} */
    @Override
    public Set<StyleCheck> defaultStyleChecks() {
        return StyleCheck.defaults();
    }

    /** {@inheritDoc} */
    @Override
    public StaticAnalysisReport analyze(List<SourceFile> files, Set<StyleCheck> styleChecks) {
        JsProject project;
        try {
            project = JsProject.of(files, dialect);
        } catch (StaticAnalysisUnavailableException unavailable) {
            return StaticAnalysisReport.builder().parseFailure(true).build();
        }
        // Nothing of this dialect was read: an unreadable submission, never a perfect one.
        if (project.files().isEmpty() || project.files().stream().anyMatch(JsFile::hasErrors)) {
            return StaticAnalysisReport.builder().parseFailure(true).build();
        }
        List<JsFunction> functions = project.functions();
        BigDecimal averageExtraBranches = averageExtraBranches(functions);
        BigDecimal maxNesting = maxNesting(functions);
        BigDecimal complexityScore = clamp(MAX_SCORE
                .subtract(averageExtraBranches.multiply(COMPLEXITY_PENALTY_PER_BRANCH))
                .subtract(maxNesting.multiply(NESTING_PENALTY_PER_LEVEL)));
        List<FeedbackItem> complexityIssues = complexityIssues(functions);
        List<FeedbackItem> styleIssues = styleIssues(project, styleChecks);
        BigDecimal styleScore = clamp(MAX_SCORE.subtract(penalties(styleIssues)));
        return StaticAnalysisReport.builder()
                .complexityScore(complexityScore)
                .styleScore(styleScore)
                .cyclomaticComplexity(averageExtraBranches.intValue() + 1)
                .maxNestingDepth(maxNesting.intValue())
                .complexityFindings(messagesOf(complexityIssues))
                .styleFindings(messagesOf(styleIssues))
                .complexityIssues(List.copyOf(complexityIssues))
                .styleIssues(List.copyOf(styleIssues))
                .parseFailure(false)
                .build();
    }

    private BigDecimal averageExtraBranches(List<JsFunction> functions) {
        if (functions.isEmpty()) {
            return BigDecimal.ZERO;
        }
        int total = functions.stream().mapToInt(function -> function.complexity() - 1).sum();
        return BigDecimal.valueOf(total).divide(BigDecimal.valueOf(functions.size()), SCORE_SCALE,
                RoundingMode.HALF_UP);
    }

    private BigDecimal maxNesting(List<JsFunction> functions) {
        return BigDecimal.valueOf(functions.stream().mapToInt(JsFunction::nesting).max().orElse(0));
    }

    private List<FeedbackItem> complexityIssues(List<JsFunction> functions) {
        List<FeedbackItem> issues = new ArrayList<>();
        for (JsFunction function : functions) {
            if (function.nesting() >= NESTING_REPORT_THRESHOLD) {
                issues.add(item(DimensionType.COMPLEXITY, "NESTING", location(function.file(), function.name(), function.nestingLine()),
                        messages.get("static.nesting", function.nesting(), NESTING_REPORT_THRESHOLD),
                        "static.nesting", function.nesting(), NESTING_REPORT_THRESHOLD));
            }
            if (function.complexity() > CYCLOMATIC_REPORT_THRESHOLD) {
                int extra = function.complexity() - 1;
                issues.add(item(DimensionType.COMPLEXITY, "CYCLOMATIC", location(function.file(), function.name(), function.line()),
                        messages.get("static.cyclomatic", function.complexity(), extra,
                                CYCLOMATIC_REPORT_THRESHOLD),
                        "static.cyclomatic", function.complexity(), extra, CYCLOMATIC_REPORT_THRESHOLD));
            }
        }
        return issues;
    }

    private List<FeedbackItem> styleIssues(JsProject project, Set<StyleCheck> checks) {
        List<FeedbackItem> issues = new ArrayList<>();
        if (checks.contains(StyleCheck.NAMING)) {
            issues.addAll(namingIssues(project.names()));
        }
        if (checks.contains(StyleCheck.LONG_METHOD)) {
            issues.addAll(longFunctionIssues(project.functions()));
        }
        if (checks.contains(StyleCheck.DUPLICATE_LITERAL)) {
            issues.addAll(duplicateLiteralIssues(project.literals()));
        }
        if (checks.contains(StyleCheck.UNUSED_CODE)) {
            issues.addAll(unusedIssues(project.topLevel(true, true, true, true)));
        }
        if (checks.contains(StyleCheck.EMPTY_OR_BROAD_CATCH)) {
            issues.addAll(emptyCatchIssues(project.emptyCatches()));
        }
        if (checks.contains(StyleCheck.SYSTEM_OUT_OUTSIDE_MAIN)) {
            issues.addAll(debugIssues(project.debugCalls()));
        }
        if (checks.contains(StyleCheck.LARGE_CLASS)) {
            issues.addAll(largeClassIssues(project));
        }
        return issues;
    }

    private List<FeedbackItem> namingIssues(List<JsName> names) {
        List<FeedbackItem> issues = new ArrayList<>();
        for (JsName name : names) {
            if (name.loopOrCallback() || followsConvention(name)) {
                continue;
            }
            String key = name.kind() == JsProject.Kind.CLASS ? "static.naming.class" : "static.naming.variable";
            issues.add(item(DimensionType.STYLE, "NAMING", location(name.file(), name.name(), name.line()),
                    messages.get(key, name.name()), key, name.name()));
        }
        return issues;
    }

    private static boolean followsConvention(JsName name) {
        if (name.kind() == JsProject.Kind.CLASS) {
            return PASCAL_CASE.matcher(name.name()).matches();
        }
        return CAMEL_CASE.matcher(name.name()).matches()
                || name.constant() && CONSTANT_CASE.matcher(name.name()).matches();
    }

    private List<FeedbackItem> longFunctionIssues(List<JsFunction> functions) {
        List<FeedbackItem> issues = new ArrayList<>();
        for (JsFunction function : functions) {
            if (function.length() > LONG_FUNCTION_LINE_THRESHOLD) {
                issues.add(item(DimensionType.STYLE, "LONG_METHOD", location(function.file(), function.name(), function.line()),
                        messages.get("static.longMethod", function.length(), LONG_FUNCTION_LINE_THRESHOLD),
                        "static.longMethod", function.length(), LONG_FUNCTION_LINE_THRESHOLD));
            }
        }
        return issues;
    }

    private List<FeedbackItem> duplicateLiteralIssues(List<Literal> literals) {
        Map<String, List<Literal>> byText = new LinkedHashMap<>();
        for (Literal literal : literals) {
            if (literal.text() != null && literal.text().length() >= MIN_DUPLICATE_LITERAL_LENGTH) {
                byText.computeIfAbsent(literal.text(), key -> new ArrayList<>()).add(literal);
            }
        }
        List<FeedbackItem> issues = new ArrayList<>();
        for (Map.Entry<String, List<Literal>> entry : byText.entrySet()) {
            if (entry.getValue().size() > SINGLE_OCCURRENCE) {
                Literal first = entry.getValue().get(0);
                issues.add(item(DimensionType.STYLE, "DUPLICATE_LITERAL", location(first.file(), null, first.line()),
                        messages.get("static.duplicateLiteral", entry.getKey(), entry.getValue().size()),
                        "static.duplicateLiteral", entry.getKey(), entry.getValue().size()));
            }
        }
        return issues;
    }

    private List<FeedbackItem> unusedIssues(List<TopLevel> declarations) {
        List<FeedbackItem> issues = new ArrayList<>();
        for (TopLevel declaration : declarations) {
            String key = "IMPORT".equals(declaration.kind()) ? "static.unusedImport" : "static.unusedVariable";
            issues.add(item(DimensionType.STYLE, "UNUSED_CODE", location(declaration.file(), null, declaration.line()),
                    messages.get(key, declaration.name()), key, declaration.name()));
        }
        return issues;
    }

    private List<FeedbackItem> emptyCatchIssues(List<Spot> spots) {
        List<FeedbackItem> issues = new ArrayList<>();
        for (Spot spot : spots) {
            issues.add(item(DimensionType.STYLE, "EMPTY_OR_BROAD_CATCH", location(spot.file(), null, spot.line()),
                    messages.get("static.emptyCatch"), "static.emptyCatch"));
        }
        return issues;
    }

    private List<FeedbackItem> debugIssues(List<Spot> spots) {
        List<FeedbackItem> issues = new ArrayList<>();
        for (Spot spot : spots) {
            issues.add(item(DimensionType.STYLE, "SYSTEM_OUT_OUTSIDE_MAIN", location(spot.file(), null, spot.line()),
                    messages.get("static.systemOut", 1), "static.systemOut", 1));
        }
        return issues;
    }

    private List<FeedbackItem> largeClassIssues(JsProject project) {
        List<FeedbackItem> issues = new ArrayList<>();
        for (JsClass type : project.classes()) {
            int lines = project.files().stream().filter(file -> file.path().equals(type.file()))
                    .mapToInt(JsFile::lines).findFirst().orElse(0);
            if (type.methods() > LARGE_CLASS_METHOD_THRESHOLD || lines > LARGE_CLASS_LINE_THRESHOLD) {
                issues.add(item(DimensionType.STYLE, "LARGE_CLASS", location(type.file(), null, type.line()),
                        messages.get("static.largeClass", type.name(), type.methods(), lines,
                                LARGE_CLASS_METHOD_THRESHOLD, LARGE_CLASS_LINE_THRESHOLD),
                        "static.largeClass", type.name(), type.methods(), lines,
                        LARGE_CLASS_METHOD_THRESHOLD, LARGE_CLASS_LINE_THRESHOLD));
            }
        }
        return issues;
    }

    private BigDecimal penalties(List<FeedbackItem> issues) {
        BigDecimal total = BigDecimal.ZERO;
        for (FeedbackItem issue : issues) {
            total = total.add(penaltyOf(issue.category()));
        }
        return total;
    }

    private static BigDecimal penaltyOf(String category) {
        return switch (category) {
            case "NAMING" -> NAMING_PENALTY;
            case "LONG_METHOD" -> LONG_FUNCTION_PENALTY;
            case "DUPLICATE_LITERAL" -> DUPLICATE_LITERAL_PENALTY;
            case "UNUSED_CODE" -> UNUSED_CODE_PENALTY;
            case "EMPTY_OR_BROAD_CATCH" -> EMPTY_CATCH_PENALTY;
            case "SYSTEM_OUT_OUTSIDE_MAIN" -> DEBUG_PENALTY;
            case "LARGE_CLASS" -> LARGE_CLASS_PENALTY;
            default -> BigDecimal.ZERO;
        };
    }

    private static CodeLocation location(String file, String function, int line) {
        return new CodeLocation(file, function, line == 0 ? null : line, null);
    }

    private FeedbackItem item(DimensionType dimension, String category, CodeLocation location, String message,
            String messageKey, Object... arguments) {
        return FeedbackItem.at(FeedbackSource.STATIC, category, FeedbackSeverity.WARNING, dimension, location,
                        message)
                .withMessage(messageKey, arguments);
    }

    private static List<String> messagesOf(List<FeedbackItem> issues) {
        return issues.stream().map(FeedbackItem::message).toList();
    }

    private static BigDecimal clamp(BigDecimal score) {
        if (score.compareTo(MAX_SCORE) > 0) {
            return MAX_SCORE.setScale(SCORE_SCALE, RoundingMode.HALF_UP);
        }
        if (score.signum() < 0) {
            return BigDecimal.ZERO.setScale(SCORE_SCALE, RoundingMode.HALF_UP);
        }
        return score.setScale(SCORE_SCALE, RoundingMode.HALF_UP);
    }
}
